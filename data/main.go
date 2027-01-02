// Command sail-weather-data cuts coastal tiles out of the open ECMWF forecast files.
package main

import (
	"bytes"
	"compress/gzip"
	"context"
	"encoding/binary"
	"encoding/json"
	"flag"
	"fmt"
	"log"
	"math"
	"os"
	"path/filepath"
	"runtime"
	"slices"
	"strings"
	"sync"
	"time"

	"sail-weather-data/internal/grid"
	"sail-weather-data/internal/om"
)

const (
	source   = "https://openmeteo.s3.amazonaws.com/data_spatial"
	tileSize = 2   // degrees
	perSide  = 20  // points per tile side
	step     = 0.1 // degrees
	missing  = math.MinInt16
)

type region struct {
	name                     string
	south, north, west, east int
}

// Even numbers only: tiles start at multiples of tileSize.
var regions = []region{
	{"br", -34, 6, -54, -32},
	{"us", 24, 50, -126, -66},
	{"eu", 34, 62, -12, 30},
}

type variable struct {
	model, name string
	scale       float64 // stored value = round(value * scale)
}

var variables = []variable{
	{"ecmwf_ifs", "wind_u_component_10m", 10},
	{"ecmwf_ifs", "wind_v_component_10m", 10},
	{"ecmwf_ifs", "wind_gusts_10m", 10},
	{"ecmwf_ifs", "precipitation", 10},
	{"ecmwf_wam", "wave_height", 50},
	{"ecmwf_wam", "wave_direction", 1},
	{"ecmwf_wam", "wave_period", 10},
	{"ecmwf_ifs", "temperature_2m", 10},
}

// A tile is split in files. Apps up to version 1.2 refuse a main file with more variables than they know, so
// the temperature has its own.
var files = []struct {
	suffix      string
	first, last int // variables[first:last]
}{{"", 0, 7}, {"-air", 7, 8}}

// Gust and rain describe the hour before each time, so the first time has none.
func emptyAtStart(name string) bool { return name == "wind_gusts_10m" || name == "precipitation" }

type latest struct {
	Completed     bool      `json:"completed"`
	ReferenceTime time.Time `json:"reference_time"`
	ValidTimes    []string  `json:"valid_times"`
}

type tile struct {
	South, West int
	Region      string
	points      []uint32 // row by row from the south-west corner
}

func (t tile) name() string { return fmt.Sprintf("%+03d%+04d", t.South, t.West) }

func tilesOf(rs []region) []tile {
	var out []tile
	for _, r := range rs {
		for s := r.south; s < r.north; s += tileSize {
			for w := r.west; w < r.east; w += tileSize {
				t := tile{South: s, West: w, Region: r.name}
				for y := range perSide {
					for x := range perSide {
						t.points = append(t.points, grid.Nearest(float64(s)+float64(y)*step, float64(w)+float64(x)*step))
					}
				}
				out = append(out, t)
			}
		}
	}
	return out
}

func uniquePoints(ts []tile) []uint32 {
	var p []uint32
	for _, t := range ts {
		p = append(p, t.points...)
	}
	slices.Sort(p)
	return slices.Compact(p)
}

// coastal keeps tiles with both sea and land, and their direct neighbours that have sea.
func coastal(ts []tile, points []uint32, wave []float32) []tile {
	type key struct{ s, w int }
	sea, coast := map[key]bool{}, map[key]bool{}
	for _, t := range ts {
		wet := 0
		for _, p := range t.points {
			i, _ := slices.BinarySearch(points, p)
			if !math.IsNaN(float64(wave[i])) {
				wet++
			}
		}
		k := key{t.South, t.West}
		sea[k] = wet > 0
		coast[k] = wet > 0 && wet < len(t.points)
	}
	var out []tile
	for _, t := range ts {
		near := false
		for dy := -1; dy <= 1; dy++ {
			for dx := -1; dx <= 1; dx++ {
				near = near || coast[key{t.South + dy*tileSize, t.West + dx*tileSize}]
			}
		}
		if near && sea[key{t.South, t.West}] {
			out = append(out, t)
		}
	}
	return out
}

func quantize(v float32, scale float64) int16 {
	f := math.Round(float64(v) * scale)
	if math.IsNaN(f) || math.Abs(f) > math.MaxInt16 {
		return missing
	}
	return int16(f)
}

// encode stores variables[first:last] as time differences, low bytes then high bytes, compressed.
func encode(t tile, points []uint32, run time.Time, data [][][]float32, first, last int) ([]byte, error) {
	hours := len(data)
	idx := make([]int, len(t.points))
	for i, p := range t.points {
		idx[i], _ = slices.BinarySearch(points, p)
	}
	var b bytes.Buffer
	z, _ := gzip.NewWriterLevel(&b, gzip.BestCompression)
	head := struct {
		Magic       [4]byte
		Run         int64
		South, West int16
		Side, Hours uint16
		Variables   uint16
		_           uint16
	}{[4]byte{'S', 'W', 'D', '1'}, run.Unix(), int16(t.South), int16(t.West), perSide, uint16(hours), uint16(last - first), 0}
	if err := binary.Write(z, binary.LittleEndian, head); err != nil {
		return nil, err
	}
	n := len(idx) * hours
	raw := make([]byte, 2*n)
	prev := make([]int16, len(idx))
	for v := first; v < last; v++ {
		clear(prev)
		for h := range hours {
			for i, k := range idx {
				q := quantize(data[h][v][k], variables[v].scale)
				d := uint16(q - prev[i])
				prev[i] = q
				raw[h*len(idx)+i], raw[n+h*len(idx)+i] = byte(d), byte(d>>8)
			}
		}
		if _, err := z.Write(raw); err != nil {
			return nil, err
		}
	}
	err := z.Close()
	return b.Bytes(), err
}

func main() {
	log.SetFlags(0)
	hours := flag.Int("hours", 73, "forecast times to read")
	only := flag.String("regions", "br,us,eu", "regions to cut")
	out := flag.String("out", "out", "output folder")
	parallel := flag.Int("parallel", 32, "simultaneous downloads")
	to := flag.String("upload", "", "upload address; needs UPLOAD_TOKEN")
	have := flag.String("published", "", "public index; it has the tiles for the radar, and the forecast is not made again when it already has the latest run")
	flag.Parse()
	// First and apart: it takes seconds, and a problem with the measured rain never stops the forecast.
	var wg sync.WaitGroup
	wg.Go(func() {
		if err := measureRain(context.Background(), *out, *to); err != nil {
			log.Printf("rain in Brazil: %v", err)
		}
	})
	wg.Go(func() {
		p, err := readIndex(context.Background(), *have)
		if err == nil {
			err = measureRadar(context.Background(), p.Tiles, *out, *to)
		}
		if err != nil {
			log.Printf("rain in the United States: %v", err)
		}
	})
	wg.Wait()
	if err := build(context.Background(), *hours, strings.Split(*only, ","), *out, *parallel, *to, *have); err != nil {
		log.Fatal(err)
	}
}

func build(ctx context.Context, hours int, names []string, out string, parallel int, to, have string) error {
	start := time.Now()
	c := om.NewClient(parallel)
	runs := map[string]latest{}
	for _, m := range []string{"ecmwf_ifs", "ecmwf_wam"} {
		b, err := c.Get(ctx, source+"/"+m+"/latest.json")
		if err != nil {
			return err
		}
		var l latest
		if err := json.Unmarshal(b, &l); err != nil {
			return err
		}
		if !l.Completed {
			log.Printf("%s: run is not complete, waiting for the next check", m)
			return nil
		}
		if len(l.ValidTimes) < hours {
			return fmt.Errorf("%s: only %d forecast times", m, len(l.ValidTimes))
		}
		runs[m] = l
	}
	run := runs["ecmwf_ifs"].ReferenceTime
	if !run.Equal(runs["ecmwf_wam"].ReferenceTime) {
		log.Print("wind and wave runs differ, waiting for the next check")
		return nil
	}
	if have != "" {
		done, err := alreadyPublished(ctx, have, run)
		if err != nil {
			return err
		}
		if done {
			log.Printf("run %s is already published", run.Format(time.RFC3339))
			return nil
		}
	}
	url := func(model string, h int) string {
		return fmt.Sprintf("%s/%s/%s/%s.om", source, model, run.Format("2006/01/02/1504Z"), run.Add(time.Duration(h)*time.Hour).Format("2006-01-02T1504"))
	}

	var rs []region
	for _, r := range regions {
		if slices.Contains(names, r.name) {
			rs = append(rs, r)
		}
	}
	all := tilesOf(rs)
	points := uniquePoints(all)
	f, err := om.Open(ctx, c, url("ecmwf_wam", 0))
	if err != nil {
		return err
	}
	wave, err := f.ReadPoints(ctx, "wave_height", points)
	if err != nil {
		return err
	}
	tiles := coastal(all, points, wave)
	points = uniquePoints(tiles)
	log.Printf("run %s, %d tiles, %d points", run.Format(time.RFC3339), len(tiles), len(points))

	data := make([][][]float32, hours)
	for h := range data {
		data[h] = make([][]float32, len(variables))
	}
	var wg sync.WaitGroup
	var once sync.Once
	var failed error
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	fail := func(e error) { once.Do(func() { failed = e; cancel() }) }
	for h := range hours {
		for _, m := range []string{"ecmwf_ifs", "ecmwf_wam"} {
			wg.Add(1)
			go func() {
				defer wg.Done()
				f, err := om.Open(ctx, c, url(m, h))
				if err != nil {
					fail(err)
					return
				}
				for v, vr := range variables {
					if vr.model != m {
						continue
					}
					if h == 0 && emptyAtStart(vr.name) && !f.Has(vr.name) {
						none := make([]float32, len(points))
						for i := range none {
							none[i] = float32(math.NaN())
						}
						data[h][v] = none
						continue
					}
					wg.Add(1)
					go func() {
						defer wg.Done()
						d, err := f.ReadPoints(ctx, vr.name, points)
						if err != nil {
							fail(err)
						}
						data[h][v] = d
					}()
				}
			}()
		}
	}
	wg.Wait()
	if failed != nil {
		return failed
	}
	read := time.Since(start)
	for h := range hours {
		for v, vr := range variables {
			if h == 0 && emptyAtStart(vr.name) || vr.model == "ecmwf_wam" {
				continue
			}
			for _, x := range data[h][v] {
				if math.IsNaN(float64(x)) {
					return fmt.Errorf("%s hour %d has missing values", vr.name, h)
				}
			}
		}
	}

	dir := filepath.Join(out, run.Format("20060102T1504Z"))
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}
	size := map[string]int{}
	count := map[string]int{}
	var mu sync.Mutex
	sem := make(chan struct{}, runtime.NumCPU())
	var werr error
	list := []string{}
	for _, t := range tiles {
		wg.Add(1)
		go func() {
			defer wg.Done()
			sem <- struct{}{}
			defer func() { <-sem }()
			bytes := 0
			var err error
			for _, f := range files {
				var b []byte
				if b, err = encode(t, points, run, data, f.first, f.last); err == nil {
					err = os.WriteFile(filepath.Join(dir, t.name()+f.suffix+".bin"), b, 0o644)
				}
				if err != nil {
					break
				}
				bytes += len(b)
			}
			mu.Lock()
			defer mu.Unlock()
			if err != nil {
				werr = err
			}
			size[t.Region] += bytes
			count[t.Region]++
			list = append(list, t.name())
		}()
	}
	wg.Wait()
	if werr != nil {
		return werr
	}
	slices.Sort(list)
	index, err := json.Marshal(published{run, hours, list})
	if err != nil {
		return err
	}
	// The index is replaced last, so readers never see half a run.
	tmp := filepath.Join(out, "index.json.tmp")
	if err := os.WriteFile(tmp, index, 0o644); err != nil {
		return err
	}
	if err := os.Rename(tmp, filepath.Join(out, "index.json")); err != nil {
		return err
	}
	total := 0
	for _, r := range rs {
		total += size[r.name]
		log.Printf("%s: %d tiles, %.1f MB", r.name, count[r.name], float64(size[r.name])/1e6)
	}
	log.Printf("total %.1f MB, downloaded %.0f MB in %d requests, read %s, all %s", float64(total)/1e6,
		float64(c.Bytes.Load())/1e6, c.Requests.Load(), read.Round(time.Second/10), time.Since(start).Round(time.Second/10))
	if to != "" {
		if err := upload(ctx, to, os.Getenv("UPLOAD_TOKEN"), out, filepath.Base(dir), list); err != nil {
			return err
		}
		log.Printf("published, %s in all", time.Since(start).Round(time.Second/10))
	}
	// Last, so a problem here never delays the forecast of the apps.
	if err := record(ctx, c, run, points, data, out, to); err != nil {
		return fmt.Errorf("the forecast is ready, but the history is not complete: %w", err)
	}
	return nil
}
