package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"math"
	"os"
	"path/filepath"
	"time"

	"sail-weather-data/internal/grid"
	"sail-weather-data/internal/om"
)

// place is a point with an official weather station. Its forecasts are kept, to
// be compared with the measurements later.
type place struct {
	Name     string  `json:"name"`
	Station  string  `json:"station"` // INMET code
	Lat, Lon float64 `json:"-"`
	region   string
}

var places = []place{
	{"angra", "A628", -22.9756, -44.3033, "br"},
	{"paraty", "A619", -23.2236, -44.7269, "br"},
	{"marambaia", "A602", -23.0503, -43.5956, "br"},
}

// number is written as null when it is missing, never as zero.
type number float64

func (n number) MarshalJSON() ([]byte, error) {
	if math.IsNaN(float64(n)) {
		return []byte("null"), nil
	}
	return fmt.Appendf(nil, "%.2f", float64(n)), nil
}

type modelWind struct {
	Run time.Time `json:"run"`
	U   []number  `json:"u"`
	V   []number  `json:"v"`
}

type placeRecord struct {
	place
	// The point of the forecast shown by the app that is closest to the station.
	Point [2]number `json:"point"`
	// Published has one list of hours for each variable, as sent to the apps.
	Published map[string][]number `json:"published"`
	// Models has the wind of the other models, in m/s.
	Models map[string]modelWind `json:"models"`
}

type runRecord struct {
	Run    time.Time     `json:"run"`
	Saved  time.Time     `json:"saved"`
	Places []placeRecord `json:"places"`
}

func nearestPoint(points []uint32, lat, lon float64) int {
	best, at := math.Inf(1), 0
	for i, p := range points {
		a, b := grid.Position(p)
		if d := math.Hypot(a-lat, (b-lon)*math.Cos(lat*math.Pi/180)); d < best {
			best, at = d, i
		}
	}
	return at
}

// record keeps what each model said at the places. The apps never read it.
func record(ctx context.Context, c *om.Client, run time.Time, points []uint32, data [][][]float32, out, to string) error {
	r := runRecord{Run: run, Saved: time.Now().UTC().Truncate(time.Second)}
	byRegion := map[string][]int{}
	for i, p := range places {
		k := nearestPoint(points, p.Lat, p.Lon)
		lat, lon := grid.Position(points[k])
		q := placeRecord{place: p, Point: [2]number{number(lat), number(lon)}, Published: map[string][]number{}, Models: map[string]modelWind{}}
		for v, vr := range variables {
			for h := range data {
				q.Published[vr.name] = append(q.Published[vr.name], number(data[h][v][k]))
			}
		}
		r.Places = append(r.Places, q)
		byRegion[p.region] = append(byRegion[p.region], i)
	}
	var failed []error
	for region, list := range byRegion {
		var at [][2]float64
		for _, i := range list {
			at = append(at, [2]float64{places[i].Lat, places[i].Lon})
		}
		for _, m := range members[region] {
			w, err := readMember(ctx, c, m, at, run, len(data))
			if err != nil {
				failed = append(failed, err) // the others are still worth keeping
				continue
			}
			for k, i := range list {
				x := modelWind{Run: w.run}
				for h := range data {
					x.U, x.V = append(x.U, number(w.u[h][k])), append(x.V, number(w.v[h][k]))
				}
				r.Places[i].Models[m.folder] = x
			}
		}
	}
	b, err := json.Marshal(r)
	if err != nil {
		return err
	}
	name := run.Format("20060102T1504Z") + ".json"
	dir := filepath.Join(out, "history")
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}
	file := filepath.Join(dir, name)
	if err := os.WriteFile(file, b, 0o644); err != nil {
		return err
	}
	if to != "" {
		if err := put(ctx, to+"/history/"+name, os.Getenv("UPLOAD_TOKEN"), file); err != nil {
			return err
		}
	}
	log.Printf("history: %d places, %d bytes", len(r.Places), len(b))
	return errors.Join(failed...)
}
