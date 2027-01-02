package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"sync"
	"time"
)

type published struct {
	Run   time.Time `json:"run"`
	Hours int       `json:"hours"`
	Tiles []string  `json:"tiles"`
}

var errNoIndex = errors.New("there is no public index")

func readIndex(ctx context.Context, url string) (p published, err error) {
	if url == "" {
		return p, errNoIndex
	}
	// The query string skips the shared cache.
	req, err := http.NewRequestWithContext(ctx, "GET", fmt.Sprintf("%s?t=%d", url, time.Now().Unix()), nil)
	if err != nil {
		return p, err
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return p, err
	}
	defer res.Body.Close()
	if res.StatusCode == http.StatusNotFound {
		return p, errNoIndex
	}
	if res.StatusCode != http.StatusOK {
		return p, fmt.Errorf("published index: status %d", res.StatusCode)
	}
	err = json.NewDecoder(res.Body).Decode(&p)
	return p, err
}

// alreadyPublished tells whether the public index has this run or a newer one.
// Only a missing index counts as "no": other errors stop the job.
func alreadyPublished(ctx context.Context, url string, run time.Time) (bool, error) {
	p, err := readIndex(ctx, url)
	if errors.Is(err, errNoIndex) {
		return false, nil
	}
	return err == nil && !p.Run.Before(run), err
}

// upload sends every file of every tile, and the index only after all of them arrived.
func upload(ctx context.Context, base, token, out, run string, tiles []string) error {
	if token == "" {
		return errors.New("UPLOAD_TOKEN is empty")
	}
	var wg sync.WaitGroup
	var names []string
	for _, t := range tiles {
		for _, f := range files {
			names = append(names, t+f.suffix+".bin")
		}
	}
	errs := make([]error, len(names))
	slots := make(chan struct{}, 16)
	for i, name := range names {
		wg.Add(1)
		go func() {
			defer wg.Done()
			slots <- struct{}{}
			defer func() { <-slots }()
			errs[i] = put(ctx, base+"/v1/runs/"+run+"/"+name, token, filepath.Join(out, run, name))
		}()
	}
	wg.Wait()
	if err := errors.Join(errs...); err != nil {
		return err
	}
	return put(ctx, base+"/v1/index.json", token, filepath.Join(out, "index.json"))
}

func put(ctx context.Context, url, token, file string) (err error) {
	b, err := os.ReadFile(file)
	if err != nil {
		return err
	}
	for try := range 4 {
		time.Sleep(time.Duration(try*try) * time.Second)
		if err = putOnce(ctx, url, token, b); err == nil {
			return nil
		}
	}
	return err
}

func putOnce(ctx context.Context, url, token string, b []byte) error {
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, "PUT", url, bytes.NewReader(b))
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "Bearer "+token)
	req.Header.Set("User-Agent", "sail-weather-data/1")
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	_, _ = io.Copy(io.Discard, res.Body)
	if res.StatusCode != http.StatusOK {
		return fmt.Errorf("upload %s: status %d", filepath.Base(url), res.StatusCode)
	}
	return nil
}
