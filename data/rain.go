package main

import (
	"context"
	_ "embed"
	"encoding/csv"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"
)

// Rain measured now by the gauges of CEMADEN, in Brazil. Their data must be shown with the name of the source.

const gaugeSource = "https://resources.cemaden.gov.br/graficos/interativo/getJson2.php?uf="

// The states with a coast.
var states = strings.Fields("AP PA MA PI CE RN PB PE AL SE BA ES RJ SP PR SC RS")

const (
	// A gauge sends a value every 10 minutes when it rains and every hour when it does not.
	gaugeSilence = 70 * time.Minute
	gaugeClock   = 15 * time.Minute // some clocks run ahead
	maximumRain  = 200              // mm in an hour; more than that is a broken gauge
)

//go:embed gauges.csv
var gaugeList string

type spot struct{ lat, lon float64 }

// reading is written as [latitude, longitude, mm in the last hour, Unix time of the last value].
type reading struct {
	spot
	rain float64
	at   time.Time
}

func (r reading) MarshalJSON() ([]byte, error) {
	return fmt.Appendf(nil, "[%.3f,%.3f,%.1f,%d]", r.lat, r.lon, r.rain, r.at.Unix()), nil
}

type rainFile struct {
	Source string    `json:"source"`
	Gauges []reading `json:"gauges"`
}

func gaugePlaces() (map[int]spot, error) {
	rows, err := csv.NewReader(strings.NewReader(gaugeList)).ReadAll()
	if err != nil {
		return nil, err
	}
	out := make(map[int]spot, len(rows))
	for _, r := range rows {
		id, e1 := strconv.Atoi(r[0])
		lat, e2 := strconv.ParseFloat(r[1], 64)
		lon, e3 := strconv.ParseFloat(r[2], 64)
		if err := errors.Join(e1, e2, e3); err != nil {
			return nil, err
		}
		out[id] = spot{lat, lon}
	}
	return out, nil
}

// readGauges keeps the gauges that are sending now. unknown counts those without a place.
func readGauges(b []byte, places map[int]spot, now time.Time) (out []reading, unknown int, err error) {
	var rows []struct {
		ID   int    `json:"idestacao"`
		Last string `json:"datahoraUltimovalor"`
		Hour any    `json:"acc1hr"` // "-" when there was no rain
	}
	if err := json.Unmarshal(b, &rows); err != nil {
		return nil, 0, err
	}
	for _, r := range rows {
		at, err := time.Parse("02/01/06 15:04", r.Last) // UTC
		if err != nil || now.Sub(at) > gaugeSilence || at.Sub(now) > gaugeClock {
			continue
		}
		var rain float64
		switch v := r.Hour.(type) {
		case float64:
			rain = v
		case string:
			if v != "-" {
				if rain, err = strconv.ParseFloat(v, 64); err != nil {
					continue
				}
			}
		default:
			continue
		}
		if !(rain >= 0 && rain <= maximumRain) {
			continue
		}
		p, ok := places[r.ID]
		if !ok {
			unknown++
			continue
		}
		if at.After(now) {
			at = now
		}
		out = append(out, reading{p, rain, at})
	}
	return out, unknown, nil
}

// measureRain publishes one file for the whole coast, so nobody has to say where they are to read it.
func measureRain(ctx context.Context, out, to string) error {
	places, err := gaugePlaces()
	if err != nil {
		return err
	}
	now := time.Now().UTC()
	lists := make([][]reading, len(states))
	unknown := make([]int, len(states))
	errs := make([]error, len(states))
	slots := make(chan struct{}, 4)
	var wg sync.WaitGroup
	for i, s := range states {
		wg.Add(1)
		go func() {
			defer wg.Done()
			slots <- struct{}{}
			defer func() { <-slots }()
			b, err := fetch(ctx, gaugeSource+s)
			if err == nil {
				lists[i], unknown[i], err = readGauges(b, places, now)
			}
			if err != nil {
				errs[i] = fmt.Errorf("%s: %w", s, err)
			}
		}()
	}
	wg.Wait()
	all := slices.Concat(lists...)
	// Without a state its boats see the forecast. Without any, the last file stays and its values grow old by themselves.
	if len(all) == 0 {
		return errors.Join(append(errs, errors.New("no gauge is sending"))...)
	}
	if err := errors.Join(errs...); err != nil {
		log.Printf("rain: incomplete: %v", err)
	}
	missing := 0
	for _, n := range unknown {
		missing += n
	}
	if missing > 0 {
		log.Printf("rain: %d gauges without a place", missing)
	}
	return publishRain(ctx, out, to, "rain", "CEMADEN/MCTI", all)
}

func publishRain(ctx context.Context, out, to, name, source string, all []reading) error {
	wet := 0
	for _, r := range all {
		if r.rain > 0 {
			wet++
		}
	}
	b, err := json.Marshal(rainFile{source, all})
	if err != nil {
		return err
	}
	if err := os.MkdirAll(out, 0o755); err != nil {
		return err
	}
	file := filepath.Join(out, name+".json")
	if err := os.WriteFile(file, b, 0o644); err != nil {
		return err
	}
	log.Printf("%s: %d places, %d with rain, %d kB", name, len(all), wet, len(b)/1000)
	if to == "" {
		return nil
	}
	return put(ctx, to+"/v1/"+name+".json", os.Getenv("UPLOAD_TOKEN"), file)
}

func fetch(ctx context.Context, url string) ([]byte, error) {
	ctx, cancel := context.WithTimeout(ctx, 20*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, "GET", url, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "sail-weather-data/1")
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("status %d", res.StatusCode)
	}
	return io.ReadAll(io.LimitReader(res.Body, 5_000_000))
}
