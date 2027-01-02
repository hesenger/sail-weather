package main

import (
	"bytes"
	"compress/gzip"
	"encoding/binary"
	"io"
	"testing"
	"time"
)

func TestFilesOfATile(t *testing.T) {
	c := tile{South: -24, West: -46, points: []uint32{3, 5}}
	data := make([][][]float32, 2)
	for h := range data {
		for v := range variables {
			data[h] = append(data[h], []float32{float32(v + h), -float32(v)})
		}
	}
	for _, f := range files {
		b, err := encode(c, []uint32{3, 5}, time.Unix(0, 0), data, f.first, f.last)
		if err != nil {
			t.Fatal(err)
		}
		z, err := gzip.NewReader(bytes.NewReader(b))
		if err != nil {
			t.Fatal(err)
		}
		raw, err := io.ReadAll(z)
		if err != nil {
			t.Fatal(err)
		}
		n := f.last - f.first
		if got := int(binary.LittleEndian.Uint16(raw[20:])); got != n || len(raw) != 24+n*2*2*2 {
			t.Errorf("%q: %d variables in %d bytes", f.suffix, got, len(raw))
		}
		if f.suffix == "-air" {
			// 7 degrees, then one more; the other point stays at -7.
			low, high := raw[24:28], raw[28:32]
			for i, want := range []int16{70, -70, 10, 0} {
				if got := int16(uint16(low[i]) | uint16(high[i])<<8); got != want {
					t.Errorf("change %d: %d, want %d", i, got, want)
				}
			}
		}
	}
	if files[0].last != 7 {
		t.Error("apps up to version 1.2 only read a main file with 7 variables")
	}
}
