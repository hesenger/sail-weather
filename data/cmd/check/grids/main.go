// Command grids compares single points read from the open files with the Open-Meteo API.
package main

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"math"
	"slices"
	"time"

	"sail-weather-data/internal/grid"
	"sail-weather-data/internal/om"
)

func main() {
	us := [][2]float64{{42.35, -70.65}, {25.77, -80.1}, {33.75, -119.0}, {47.35, -124.7}, {29.2, -94.4}, {40.6, -73.8}}
	br := [][2]float64{{-23.1, -44.5}, {-3.8, -38.5}, {-27.6, -48.4}, {-13.0, -38.5}, {-8.1, -34.8}, {-32.1, -52.0}}
	eu := [][2]float64{{38.7, -9.2}, {39.5, 2.6}, {52.3, 4.5}, {58.0, 7.0}, {37.9, 23.7}, {50.7, -2.0}}
	ctx, c := context.Background(), om.NewClient(16)
	for _, m := range []struct {
		folder, api, variable string
		grid                  grid.Grid
		points                [][2]float64
	}{
		{"ecmwf_aifs025_single", "ecmwf_aifs025_single", "temperature_2m", grid.AIFS, br},
		{"ncep_gfs013", "gfs013", "temperature_2m", grid.GFS, br},
		{"ncep_gfs025", "gfs025", "wind_gusts_10m", grid.GFSGust, br},
		{"cmc_gem_gdps_15km", "gem_global", "wind_speed_10m", grid.GEM, br},
		{"meteofrance_arpege_europe", "arpege_europe", "wind_gusts_10m", grid.ARPEGE, eu},
		{"ncep_nbm_conus", "ncep_nbm_conus", "wind_speed_10m", grid.NBM, us},
		{"ncep_hrrr_conus", "gfs_hrrr", "wind_gusts_10m", grid.HRRR, us},
	} {
		b, err := c.Get(ctx, "https://openmeteo.s3.amazonaws.com/data_spatial/"+m.folder+"/latest.json")
		if err != nil {
			log.Fatal(err)
		}
		var l struct {
			ReferenceTime time.Time `json:"reference_time"`
		}
		if err := json.Unmarshal(b, &l); err != nil {
			log.Fatal(err)
		}
		at := l.ReferenceTime.Add(12 * time.Hour)
		if at.Hour()%6 != 0 {
			at = at.Truncate(6 * time.Hour)
		}
		f, err := om.Open(ctx, c, fmt.Sprintf("https://openmeteo.s3.amazonaws.com/data_spatial/%s/%s/%s.om", m.folder, l.ReferenceTime.Format("2006/01/02/1504Z"), at.Format("2006-01-02T1504")))
		if err != nil {
			log.Fatal(err)
		}
		worst := 0.0
		for _, p := range m.points {
			i, ok := m.grid.Index(p[0], p[1])
			if !ok {
				fmt.Println(m.folder, p, "outside")
				continue
			}
			v, err := f.ReadPoints(ctx, m.variable, []uint32{i})
			if err != nil {
				log.Fatal(err)
			}
			b, err := c.Get(ctx, fmt.Sprintf("https://api.open-meteo.com/v1/forecast?latitude=%g&longitude=%g&models=%s&hourly=%s&wind_speed_unit=ms&cell_selection=nearest&elevation=nan&start_hour=%s&end_hour=%s", p[0], p[1], m.api, m.variable, at.Format("2006-01-02T15:04"), at.Format("2006-01-02T15:04")))
			if err != nil {
				log.Fatal(err)
			}
			var r struct{ Hourly map[string]any }
			_ = json.Unmarshal(b, &r)
			a, _ := slices.Clone(r.Hourly[m.variable].([]any))[0].(float64)
			worst = max(worst, math.Abs(a-float64(v[0])))
		}
		fmt.Printf("%-28s %s worst difference %.2f\n", m.folder, m.variable, worst)
	}
}
