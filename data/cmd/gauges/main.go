// Command gauges refreshes gauges.csv, the places of the rain gauges of CEMADEN. Run it from the data folder
// when the capture says that it does not know many of them: go run ./cmd/gauges
package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"slices"
	"strings"
)

const source = "https://resources.cemaden.gov.br/dados/311_24.json"

func main() {
	res, err := http.Get(source)
	if err != nil {
		log.Fatal(err)
	}
	defer res.Body.Close()
	b, err := io.ReadAll(res.Body)
	if err != nil {
		log.Fatal(err)
	}
	// The file calls a function of their page with the data inside.
	b = b[bytes.IndexByte(b, '(')+1 : bytes.LastIndexByte(b, ')')]
	var groups []struct {
		Gauges []struct {
			ID        int     `json:"idestacao"`
			Latitude  float64 `json:"latitude"`
			Longitude float64 `json:"longitude"`
		} `json:"estacao"`
	}
	if err := json.Unmarshal(b, &groups); err != nil {
		log.Fatal(err)
	}
	var lines []string
	for _, g := range groups {
		for _, s := range g.Gauges {
			if s.Latitude != 0 && s.Longitude != 0 {
				lines = append(lines, fmt.Sprintf("%d,%.3f,%.3f", s.ID, s.Latitude, s.Longitude))
			}
		}
	}
	slices.Sort(lines)
	lines = slices.Compact(lines)
	if err := os.WriteFile("gauges.csv", []byte(strings.Join(lines, "\n")+"\n"), 0o644); err != nil {
		log.Fatal(err)
	}
	log.Printf("%d gauges", len(lines))
}
