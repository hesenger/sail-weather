package main

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"math"
	"slices"
	"sync"
	"time"

	"sail-weather-data/internal/grid"
	"sail-weather-data/internal/om"
)

// member is a model that joins the ECMWF wind in a region.
type member struct {
	folder string
	grid   grid.Grid
	polar  bool          // the file has speed and direction instead of u and v
	cycle  time.Duration // only runs at multiples of this time reach far enough
}

// Chosen by the error against airports and buoys; see README.md.
var members = map[string][]member{
	"br": {
		{folder: "ecmwf_aifs025_single", grid: grid.AIFS},
		{folder: "cmc_gem_gdps_15km", grid: grid.GEM, polar: true},
		{folder: "ncep_gfs013", grid: grid.GFS},
	},
	"us": {
		{folder: "ecmwf_aifs025_single", grid: grid.AIFS},
		{folder: "ncep_nbm_conus", grid: grid.NBM, polar: true},
		{folder: "ncep_hrrr_conus", grid: grid.HRRR, cycle: 6 * time.Hour},
	},
	"eu": {
		{folder: "ecmwf_aifs025_single", grid: grid.AIFS},
		{folder: "meteofrance_arpege_europe", grid: grid.ARPEGE},
	},
}

// A model leaves the mean little by little before its last hour.
const fade = 6 * time.Hour

// wind is the 10 m wind of one model at the points of a region, by hour.
// Missing hours and points are NaN.
type wind struct {
	u, v, speed [][]float32
	end         time.Time
}

func parseTimes(list []string) ([]time.Time, error) {
	var out []time.Time
	for _, s := range list {
		t, err := time.Parse("2006-01-02T15:04Z07:00", s)
		if err != nil {
			return nil, err
		}
		out = append(out, t)
	}
	return out, nil
}

func nans(n int) []float32 {
	out := make([]float32, n)
	for i := range out {
		out[i] = float32(math.NaN())
	}
	return out
}

// readMember reads a model at the given positions, for every hour from start.
func readMember(ctx context.Context, c *om.Client, m member, at [][2]float64, start time.Time, hours int) (*wind, error) {
	b, err := c.Get(ctx, source+"/"+m.folder+"/latest.json")
	if err != nil {
		return nil, err
	}
	var l latest
	if err := json.Unmarshal(b, &l); err != nil {
		return nil, err
	}
	times, err := parseTimes(l.ValidTimes)
	if err != nil {
		return nil, err
	}
	run := l.ReferenceTime
	if m.cycle > 0 && !run.Truncate(m.cycle).Equal(run) {
		run = run.Truncate(m.cycle)
		times = nil
		for h := range 49 {
			times = append(times, run.Add(time.Duration(h)*time.Hour))
		}
	} else if !l.Completed {
		return nil, fmt.Errorf("%s: run is not complete", m.folder)
	}
	last := start.Add(time.Duration(hours-1) * time.Hour)

	// The points of this grid, without repetition, and the way back to the positions.
	index := make([]int, len(at))
	var points []uint32
	for i, p := range at {
		index[i] = -1
		if k, ok := m.grid.Index(p[0], p[1]); ok {
			points = append(points, k)
			index[i] = int(k)
		}
	}
	slices.Sort(points)
	points = slices.Compact(points)
	if len(points) == 0 {
		return nil, fmt.Errorf("%s: no point inside the grid", m.folder)
	}
	for i, k := range index {
		if k >= 0 {
			index[i], _ = slices.BinarySearch(points, uint32(k))
		}
	}

	// The times around and inside the wanted hours.
	from, to := 0, len(times)-1
	for from+1 < len(times) && !times[from+1].After(start) {
		from++
	}
	for to > 0 && !times[to-1].Before(last) {
		to--
	}
	times = times[from : to+1]
	u, v := make([][]float32, len(times)), make([][]float32, len(times))
	errs := make([]error, len(times))
	var wg sync.WaitGroup
	for k, t := range times {
		wg.Add(1)
		go func() {
			defer wg.Done()
			f, err := om.Open(ctx, c, fmt.Sprintf("%s/%s/%s/%s.om", source, m.folder, run.Format("2006/01/02/1504Z"), t.Format("2006-01-02T1504")))
			if err != nil {
				errs[k] = err
				return
			}
			names := [2]string{"wind_u_component_10m", "wind_v_component_10m"}
			if m.polar {
				names = [2]string{"wind_speed_10m", "wind_direction_10m"}
			}
			if !f.Has(names[0]) {
				return // some models have no wind at the first time
			}
			a, err := f.ReadPoints(ctx, names[0], points)
			if err != nil {
				errs[k] = err
				return
			}
			d, err := f.ReadPoints(ctx, names[1], points)
			if err != nil {
				errs[k] = err
				return
			}
			if m.polar {
				for i := range a {
					sin, cos := math.Sincos(float64(d[i]) * math.Pi / 180)
					a[i], d[i] = float32(-float64(a[i])*sin), float32(-float64(a[i])*cos)
				}
			}
			u[k], v[k] = a, d
		}()
	}
	wg.Wait()
	for _, e := range errs {
		if e != nil {
			return nil, e
		}
	}
	for k := len(times) - 1; k >= 0; k-- {
		if u[k] == nil {
			times, u, v = slices.Delete(times, k, k+1), slices.Delete(u, k, k+1), slices.Delete(v, k, k+1)
		}
	}
	if len(times) == 0 {
		return nil, fmt.Errorf("%s: no wind", m.folder)
	}

	out := &wind{end: times[len(times)-1]}
	for h := range hours {
		t := start.Add(time.Duration(h) * time.Hour)
		hu, hv, hs := nans(len(at)), nans(len(at)), nans(len(at))
		k := 0
		for k < len(times) && times[k].Before(t) {
			k++
		}
		// k is the first time at or after t.
		if k < len(times) && (k > 0 || times[k].Equal(t)) {
			a, w := k, 0.0
			if !times[k].Equal(t) {
				a = k - 1
				w = float64(t.Sub(times[a])) / float64(times[k].Sub(times[a]))
			}
			for i, p := range index {
				if p < 0 {
					continue
				}
				mix := func(x [][]float32) float64 { return float64(x[a][p])*(1-w) + float64(x[k][p])*w }
				speed := math.Hypot(float64(u[a][p]), float64(v[a][p]))*(1-w) + math.Hypot(float64(u[k][p]), float64(v[k][p]))*w
				hu[i], hv[i], hs[i] = float32(mix(u)), float32(mix(v)), float32(speed)
			}
		}
		out.u, out.v, out.speed = append(out.u, hu), append(out.v, hv), append(out.speed, hs)
	}
	log.Printf("%s: run %s, %d points", m.folder, run.Format(time.RFC3339), len(points))
	return out, nil
}

// mix returns the mean speed with the direction of the mean vector. The mean of
// the vectors alone would weaken the wind whenever the models disagree on direction.
func mix(all []*wind, h, i int, at time.Time) (u, v float64) {
	var su, sv, speed, total float64
	for _, m := range all {
		s := float64(m.speed[h][i])
		if math.IsNaN(s) {
			continue
		}
		w := 1.0
		if !m.end.IsZero() {
			w = min(1, float64(m.end.Sub(at)+time.Hour)/float64(fade))
		}
		su, sv, speed, total = su+w*float64(m.u[h][i]), sv+w*float64(m.v[h][i]), speed+w*s, total+w
	}
	if total == 0 {
		return math.NaN(), math.NaN()
	}
	length := math.Hypot(su, sv)
	if length == 0 {
		return 0, 0
	}
	speed /= total
	return su / length * speed, sv / length * speed
}

// blend replaces the ECMWF wind in data by the mean of the models of each region.
// A model that cannot be read is left out. Returns the models used.
func blend(ctx context.Context, c *om.Client, rs []region, points []uint32, run time.Time, data [][][]float32) map[string][]string {
	hours := len(data)
	used := map[string][]string{}
	for _, r := range rs {
		var mine []int
		var at [][2]float64
		for i, p := range points {
			lat, lon := grid.Position(p)
			// Points at the edge of the outer tiles may lie just outside of them.
			if lat > float64(r.south)-step && lat < float64(r.north)+step && lon > float64(r.west)-step && lon < float64(r.east)+step {
				mine, at = append(mine, i), append(at, [2]float64{lat, lon})
			}
		}
		if len(mine) == 0 {
			continue
		}
		base := &wind{}
		for h := range hours {
			u, v, s := make([]float32, len(mine)), make([]float32, len(mine)), make([]float32, len(mine))
			for k, i := range mine {
				u[k], v[k] = data[h][0][i], data[h][1][i]
				s[k] = float32(math.Hypot(float64(u[k]), float64(v[k])))
			}
			base.u, base.v, base.speed = append(base.u, u), append(base.v, v), append(base.speed, s)
		}
		list := members[r.name]
		found := make([]*wind, len(list))
		var wg sync.WaitGroup
		for k, m := range list {
			wg.Add(1)
			go func() {
				defer wg.Done()
				w, err := readMember(ctx, c, m, at, run, hours)
				if err != nil {
					log.Printf("left out: %v", err)
					return
				}
				found[k] = w
			}()
		}
		wg.Wait()
		all := []*wind{base}
		for k, w := range found {
			if w != nil {
				all = append(all, w)
				used[r.name] = append(used[r.name], list[k].folder)
			}
		}
		for h := range hours {
			for k, i := range mine {
				u, v := mix(all, h, k, run.Add(time.Duration(h)*time.Hour))
				data[h][0][i], data[h][1][i] = float32(u), float32(v)
			}
		}
	}
	return used
}
