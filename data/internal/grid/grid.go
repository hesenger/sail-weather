// Package grid locates points of the ECMWF O1280 reduced Gaussian grid.
package grid

import "math"

const (
	lines = 1280
	Count = 4 * lines * (lines + 9)
	dy    = 180.0 / (2*lines + 0.5)
)

func rowLen(y int) int {
	if y < lines {
		return 20 + 4*y
	}
	return 20 + 4*(2*lines-y-1)
}

func rowStart(y int) int {
	if y <= lines {
		return 2*y*y + 18*y
	}
	n := 2*lines - y
	return Count - (2*n*n + 18*n)
}

// Nearest returns the index of the grid point closest to a position.
// Neighbouring lines have shifted points, so the two lines around it compete.
func Nearest(lat, lon float64) uint32 {
	y := int(lines - 1 - (lat-dy/2)/dy)
	y = max(0, min(2*lines-2, y))
	best, bestDistance := uint32(0), math.Inf(1)
	for _, l := range []int{y, y + 1} {
		nx := rowLen(l)
		x := int(math.Round(lon / 360 * float64(nx)))
		dLat := float64(lines-l-1)*dy + dy/2 - lat
		dLon := float64(x)*360/float64(nx) - lon
		if d := dLat*dLat + dLon*dLon; d < bestDistance {
			best, bestDistance = uint32(rowStart(l)+((x%nx)+nx)%nx), d
		}
	}
	return best
}

// Position returns the coordinates of a grid point.
func Position(i uint32) (lat, lon float64) {
	lo, hi := 0, 2*lines
	for hi-lo > 1 {
		if m := (lo + hi) / 2; rowStart(m) <= int(i) {
			lo = m
		} else {
			hi = m
		}
	}
	lat = float64(lines-lo-1)*dy + dy/2
	lon = float64(int(i)-rowStart(lo)) * 360 / float64(rowLen(lo))
	if lon >= 180 {
		lon -= 360
	}
	return
}
