package main

import (
	"encoding/json"
	"math"
	"testing"

	"sail-weather-data/internal/grid"
)

func TestMissingNumberIsNull(t *testing.T) {
	b, err := json.Marshal([]number{1.234, number(math.NaN()), 0})
	if err != nil || string(b) != "[1.23,null,0.00]" {
		t.Fatal(string(b), err)
	}
}

// The station must be compared with the forecast of its own place.
func TestPlacesHaveAForecastNearby(t *testing.T) {
	points := uniquePoints(tilesOf(regions[:1]))
	for _, p := range places {
		lat, lon := grid.Position(points[nearestPoint(points, p.Lat, p.Lon)])
		if math.Abs(lat-p.Lat) > 0.08 || math.Abs(lon-p.Lon) > 0.08 {
			t.Error(p.Name, lat, lon)
		}
	}
}
