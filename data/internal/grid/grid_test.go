package grid

import (
	"math"
	"testing"
)

func TestEveryPointFindsItself(t *testing.T) {
	if rowStart(2*lines) != Count || Count != 6599680 {
		t.Fatal(rowStart(2*lines), Count)
	}
	for i := uint32(0); i < Count; i += 7 {
		if lat, lon := Position(i); Nearest(lat, lon) != i {
			t.Fatal(i, lat, lon, Nearest(lat, lon))
		}
	}
}

func TestNearestIsClose(t *testing.T) {
	for _, p := range [][2]float64{{-23.05, -44.32}, {25.7, -80.1}, {39.5, 2.6}, {0, 179.99}, {0, -180}} {
		lat, lon := Position(Nearest(p[0], p[1]))
		d := math.Abs(math.Mod(lon-p[1]+540, 360) - 180)
		if math.Abs(lat-p[0]) > 0.04 || d > 0.05 {
			t.Fatal(p, lat, lon)
		}
	}
}
