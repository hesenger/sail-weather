package main

import (
	"encoding/json"
	"testing"
	"time"
)

func TestGaugesThatAreSendingNow(t *testing.T) {
	now := time.Date(2026, 12, 27, 22, 23, 0, 0, time.UTC)
	places := map[int]spot{1: {-23.001, -44.224}, 2: {-23, -44.3}, 3: {-23, -44.4}, 4: {-23, -44.5}, 5: {-23, -44.6}}
	got, unknown, err := readGauges([]byte(`[
		{"idestacao":1,"datahoraUltimovalor":"27/12/26 22:10","acc1hr":31.69},
		{"idestacao":2,"datahoraUltimovalor":"27/12/26 21:20","acc1hr":"-"},
		{"idestacao":3,"datahoraUltimovalor":"27/12/26 21:00","acc1hr":"-"},
		{"idestacao":4,"datahoraUltimovalor":"27/12/26 22:30","acc1hr":"0.2"},
		{"idestacao":5,"datahoraUltimovalor":"27/12/26 22:20","acc1hr":900},
		{"idestacao":5,"datahoraUltimovalor":"27/12/26 22:20","acc1hr":null},
		{"idestacao":5,"datahoraUltimovalor":null,"acc1hr":1},
		{"idestacao":6,"datahoraUltimovalor":"27/12/26 22:20","acc1hr":1}]`), places, now)
	if err != nil || unknown != 1 {
		t.Fatal(unknown, err)
	}
	b, _ := json.Marshal(got)
	// The silent, the broken and the empty ones are out, and a clock that runs ahead is brought back.
	want := `[[-23.001,-44.224,31.7,1798409400],[-23.000,-44.300,0.0,1798406400],[-23.000,-44.500,0.2,1798410180]]`
	if string(b) != want {
		t.Fatalf("%s\nwant %s", b, want)
	}
}

func TestGaugePlaces(t *testing.T) {
	places, err := gaugePlaces()
	if err != nil || len(places) < 3000 {
		t.Fatal(len(places), err)
	}
	if p := places[3431]; p.lat > -22.9 || p.lat < -23.1 || p.lon > -44.1 || p.lon < -44.4 { // Monsuaba, Angra dos Reis
		t.Fatal(p)
	}
}
