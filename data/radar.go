package main

import (
	"bytes"
	"compress/gzip"
	"context"
	"encoding/binary"
	"encoding/xml"
	"errors"
	"fmt"
	"image"
	"image/png"
	"io"
	"math"
	"time"
)

// Rain of the last hour in the United States, estimated by the weather radars of NOAA (MRMS, open data).
// A new grid comes every 2 minutes. It covers the sea near the coast too, where there are no gauges.

const (
	radarBucket  = "https://noaa-mrms-pds.s3.amazonaws.com/"
	radarProduct = "CONUS/RadarOnly_QPE_01H_00.00/"
	radarAge     = 30 * time.Minute
	// The grid has a point every 0.01 degree. Squares of 0.05 degree are averaged, about 3 nautical miles.
	squaresPerDegree = 20
	wet              = 0.2 // mm; the apps show less than this as dry
)

// Three files, so that a boat does not download the rain of the other ocean, and still tells little about where it is.
// They overlap, because the apps look at what is around the boat.
var radarFiles = []struct {
	name       string
	west, east int
}{
	{"rain-us-west", -126, -106},
	{"rain-us-central", -108, -81},
	{"rain-us-east", -83, -66},
}

// radarGrid holds mm in the last hour, row by row from the north-west corner. The points are at the center of their squares.
type radarGrid struct {
	at            time.Time
	north, west   float64 // center of the first point
	step          float64
	width, height int
	values        *image.Gray16
	reference     float64
	binary        float64
	decimal       float64
}

// parseRadar reads the only form of GRIB2 that MRMS uses: one field on a regular grid, packed as a gray PNG
// of 16 bits, or of 8 bits while no point has more than 22.5 mm.
func parseRadar(b []byte) (*radarGrid, error) {
	bad := func(what string) (*radarGrid, error) { return nil, fmt.Errorf("radar: unexpected %s", what) }
	if len(b) < 16 || string(b[:4]) != "GRIB" || b[7] != 2 {
		return bad("file")
	}
	g := &radarGrid{}
	u16, u32 := binary.BigEndian.Uint16, binary.BigEndian.Uint32
	// GRIB writes negative numbers as a sign bit and a size.
	signed16 := func(b []byte) float64 {
		v := u16(b)
		if v&0x8000 != 0 {
			return -float64(v & 0x7FFF)
		}
		return float64(v)
	}
	seen := 0
	for p := 16; ; {
		if len(b)-p >= 4 && string(b[p:p+4]) == "7777" {
			break
		}
		if len(b)-p < 5 {
			return bad("end")
		}
		n := int(u32(b[p:]))
		if n < 5 || n > len(b)-p {
			return bad("section size")
		}
		s := b[p : p+n]
		p += n
		switch s[4] {
		case 1:
			if n < 21 {
				return bad("time")
			}
			g.at = time.Date(int(u16(s[12:])), time.Month(s[14]), int(s[15]), int(s[16]), int(s[17]), int(s[18]), 0, time.UTC)
		case 3:
			// Regular grid, from north to south and from west to east.
			if n < 72 || u16(s[12:]) != 0 || s[71] != 0 {
				return bad("grid")
			}
			g.width, g.height = int(u32(s[30:])), int(u32(s[34:]))
			g.north, g.west = float64(u32(s[46:]))/1e6, float64(u32(s[50:]))/1e6-360
			g.step = float64(u32(s[63:])) / 1e6
			if u32(s[63:]) != u32(s[67:]) || g.step <= 0 {
				return bad("spacing")
			}
		case 5:
			if n < 21 || u16(s[9:]) != 41 || s[19] != 8 && s[19] != 16 {
				return bad("packing")
			}
			g.reference = float64(math.Float32frombits(u32(s[11:])))
			g.binary, g.decimal = math.Pow(2, signed16(s[15:])), math.Pow(10, signed16(s[17:]))
		case 6:
			if n < 6 || s[5] != 255 {
				return bad("bitmap")
			}
		case 7:
			picture, err := png.Decode(bytes.NewReader(s[5:]))
			if err != nil {
				return nil, fmt.Errorf("radar: %w", err)
			}
			switch gray := picture.(type) {
			case *image.Gray16:
				g.values = gray
			case *image.Gray:
				g.values = image.NewGray16(gray.Rect)
				for i, v := range gray.Pix {
					g.values.Pix[2*i+1] = v
				}
			default:
				return bad("picture")
			}
		default:
			continue
		}
		seen |= 1 << s[4]
	}
	if seen != 1<<1|1<<3|1<<5|1<<6|1<<7 || g.values.Rect.Dx() != g.width || g.values.Rect.Dy() != g.height {
		return bad("content")
	}
	return g, nil
}

// square averages the points of a square of 0.05 degree, given by its south-west corner counted in squares.
// ok is false where the radars do not see at least half of it. MRMS writes that as a negative number.
func (g *radarGrid) square(south, west int) (rain float64, ok bool) {
	size := 1.0 / squaresPerDegree
	top := int(math.Round((g.north-float64(south+1)*size)/g.step + 0.5))
	left := int(math.Round((float64(west)*size-g.west)/g.step + 0.5))
	side := int(math.Round(size / g.step))
	if top < 0 || left < 0 || top+side > g.height || left+side > g.width {
		return 0, false
	}
	sum, n := 0.0, 0
	for y := top; y < top+side; y++ {
		for x := left; x < left+side; x++ {
			v := (g.reference + float64(g.values.Gray16At(x, y).Y)*g.binary) / g.decimal
			if v >= 0 {
				sum += v
				n++
			}
		}
	}
	if 2*n < side*side {
		return 0, false
	}
	return math.Round(sum/float64(n)*10) / 10, true
}

// radarReadings lists the squares with rain and the dry ones beside them. The apps take the closest item within
// 5 nautical miles, so a dry square is only needed where a wet one could be taken in its place.
func radarReadings(g *radarGrid, tiles []string, west, east int) []reading {
	type square struct{ south, west int }
	rain := map[square]float64{}
	var order []square
	for _, name := range tiles {
		var s, w int
		if _, err := fmt.Sscanf(name, "%3d%4d", &s, &w); err != nil || w < west || w >= east {
			continue
		}
		for y := range tileSize * squaresPerDegree {
			for x := range tileSize * squaresPerDegree {
				k := square{s*squaresPerDegree + y, w*squaresPerDegree + x}
				if v, ok := g.square(k.south, k.west); ok {
					rain[k] = v
					order = append(order, k)
				}
			}
		}
	}
	near := func(k square) bool {
		for dy := -2; dy <= 2; dy++ {
			for dx := -3; dx <= 3; dx++ {
				if rain[square{k.south + dy, k.west + dx}] >= wet {
					return true
				}
			}
		}
		return false
	}
	out := []reading{}
	for _, k := range order {
		if near(k) {
			center := spot{(float64(k.south) + 0.5) / squaresPerDegree, (float64(k.west) + 0.5) / squaresPerDegree}
			out = append(out, reading{center, rain[k], g.at})
		}
	}
	return out
}

// newestRadar finds the last grid. The names have the day and the time, so they are in order, also across midnight.
func newestRadar(ctx context.Context, now time.Time) (string, error) {
	from := now.Add(-radarAge)
	after := radarProduct + from.Format("20060102") + "/MRMS_RadarOnly_QPE_01H_00.00_" + from.Format("20060102-150405")
	b, err := fetch(ctx, radarBucket+"?list-type=2&prefix="+radarProduct+"&start-after="+after)
	if err != nil {
		return "", err
	}
	var list struct {
		Keys []string `xml:"Contents>Key"`
	}
	if err := xml.Unmarshal(b, &list); err != nil {
		return "", err
	}
	if len(list.Keys) == 0 {
		return "", errors.New("no recent grid")
	}
	return list.Keys[len(list.Keys)-1], nil
}

// measureRadar publishes the rain in the tiles that have a forecast.
func measureRadar(ctx context.Context, tiles []string, out, to string) error {
	key, err := newestRadar(ctx, time.Now().UTC())
	if err != nil {
		return err
	}
	b, err := fetch(ctx, radarBucket+key)
	if err != nil {
		return err
	}
	z, err := gzip.NewReader(bytes.NewReader(b))
	if err != nil {
		return err
	}
	if b, err = io.ReadAll(io.LimitReader(z, 100_000_000)); err != nil {
		return err
	}
	g, err := parseRadar(b)
	if err != nil {
		return err
	}
	var errs []error
	for _, f := range radarFiles {
		errs = append(errs, publishRain(ctx, out, to, f.name, "NOAA MRMS", radarReadings(g, tiles, f.west, f.east)))
	}
	return errors.Join(errs...)
}
