package main

import (
	"math"
	"testing"
	"time"
)

func one(u, v float64, end time.Time) *wind {
	f := func(x float64) [][]float32 { return [][]float32{{float32(x)}} }
	return &wind{u: f(u), v: f(v), speed: f(math.Hypot(u, v)), end: end}
}

func TestMixKeepsTheSpeed(t *testing.T) {
	now := time.Unix(0, 0)
	// 10 from the west and 10 from the south: the mean vector alone would say 7.
	u, v := mix([]*wind{one(10, 0, time.Time{}), one(0, 10, now.Add(48*time.Hour))}, 0, 0, now)
	if math.Abs(math.Hypot(u, v)-10) > 1e-4 || math.Abs(u-v) > 1e-4 {
		t.Fatal(u, v)
	}
}

func TestMixSkipsMissingModels(t *testing.T) {
	u, v := mix([]*wind{one(4, 0, time.Time{}), one(math.NaN(), 0, time.Unix(1e6, 0))}, 0, 0, time.Unix(0, 0))
	if u != 4 || v != 0 {
		t.Fatal(u, v)
	}
	if u, _ := mix([]*wind{one(math.NaN(), 0, time.Time{})}, 0, 0, time.Unix(0, 0)); !math.IsNaN(u) {
		t.Fatal("missing became a number:", u)
	}
}

func TestMixFadesBeforeTheEnd(t *testing.T) {
	now := time.Unix(0, 0)
	last := 10.0
	for left := 8; left >= 0; left-- {
		u, _ := mix([]*wind{one(4, 0, time.Time{}), one(8, 0, now.Add(time.Duration(left)*time.Hour))}, 0, 0, now)
		if u > last || last < 10 && last-u > 0.6 {
			t.Fatal("jump", left, last, u)
		}
		last = u
	}
}
