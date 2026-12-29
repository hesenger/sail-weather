package main

import (
	"bytes"
	"encoding/binary"
	"image"
	"image/color"
	"image/png"
	"math"
	"testing"
	"time"
)

// radarFile writes a grid of 4 by 4 degrees, every 0.01, with its south-west corner at 38, -78.
func radarFile(t *testing.T, bits byte, value func(lat, lon float64) float64) []byte {
	t.Helper()
	const n = 400
	picture, small := image.NewGray16(image.Rect(0, 0, n, n)), image.NewGray(image.Rect(0, 0, n, n))
	for y := range n {
		for x := range n {
			v := value(42-(float64(y)+0.5)/100, -78+(float64(x)+0.5)/100)
			picture.SetGray16(x, y, color.Gray16{Y: uint16(math.Round(v*10 + 30))})
			small.SetGray(x, y, color.Gray{Y: uint8(math.Round(v*10 + 30))})
		}
	}
	var packed bytes.Buffer
	var encoded image.Image = picture
	if bits == 8 {
		encoded = small
	}
	if err := png.Encode(&packed, encoded); err != nil {
		t.Fatal(err)
	}
	out := append([]byte("GRIB\x00\x00\xd1\x02"), make([]byte, 8)...)
	add := func(number byte, size int, fill func(s []byte)) {
		s := make([]byte, size)
		binary.BigEndian.PutUint32(s, uint32(size))
		s[4] = number
		fill(s)
		out = append(out, s...)
	}
	add(1, 21, func(s []byte) { copy(s[12:], []byte{0x07, 0xEA, 12, 27, 22, 36, 0}) })
	add(3, 72, func(s []byte) {
		for at, v := range map[int]uint32{30: n, 34: n, 46: 41_995_000, 50: 282_005_000, 63: 10_000, 67: 10_000} {
			binary.BigEndian.PutUint32(s[at:], v)
		}
	})
	add(5, 21, func(s []byte) {
		binary.BigEndian.PutUint16(s[9:], 41)
		binary.BigEndian.PutUint32(s[11:], math.Float32bits(-30))
		binary.BigEndian.PutUint16(s[17:], 1)
		s[19] = bits
	})
	add(6, 6, func(s []byte) { s[5] = 255 })
	add(7, 5+packed.Len(), func(s []byte) { copy(s[5:], packed.Bytes()) })
	return append(out, "7777"...)
}

func TestRadarSquares(t *testing.T) {
	for _, bits := range []byte{8, 16} {
		testRadarSquares(t, bits)
	}
}

func testRadarSquares(t *testing.T, bits byte) {
	t.Helper()
	// One wet square, with a dry coast around it, and no radar east of -76.
	g, err := parseRadar(radarFile(t, bits, func(lat, lon float64) float64 {
		switch {
		case lon > -76:
			return -3
		case lat > 39 && lat < 39.05 && lon > -77 && lon < -76.95:
			return 7.5
		}
		return 0
	}))
	if err != nil {
		t.Fatal(err)
	}
	if want := time.Date(2026, 12, 27, 22, 36, 0, 0, time.UTC); !g.at.Equal(want) {
		t.Fatal(g.at)
	}
	got := radarReadings(g, []string{"+38-078", "+38-076", "+40-078"}, -83, -66)
	if len(got) != 5*7 {
		t.Fatal(len(got))
	}
	for _, r := range got {
		rain := 0.0
		if math.Abs(r.lat-39.025) < 1e-6 && math.Abs(r.lon+76.975) < 1e-6 {
			rain = 7.5
		}
		if r.rain != rain || !r.at.Equal(g.at) {
			t.Fatal(r)
		}
	}
	if len(radarReadings(g, []string{"+38-078"}, -126, -106)) != 0 {
		t.Fatal("a tile of another file")
	}
	if _, ok := g.square(39*20, -75*20); ok {
		t.Fatal("no radar is not dry")
	}
}

func TestBrokenRadarFile(t *testing.T) {
	whole := radarFile(t, 16, func(_, _ float64) float64 { return 0 })
	for _, n := range []int{0, 10, 16, 40, 200, len(whole) - 4} {
		if _, err := parseRadar(whole[:n]); err == nil {
			t.Fatal(n)
		}
	}
}
