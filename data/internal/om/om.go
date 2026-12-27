// Package om reads parts of remote Open-Meteo .om files over HTTP.
package om

/*
#cgo CFLAGS: -O3 -w
#cgo amd64 CFLAGS: -march=x86-64-v3
#cgo LDFLAGS: -lm
#include "shim.h"
*/
import "C"

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"slices"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
	"unsafe"
)

const (
	tailSize = 128 << 10
	// Gaps up to this size are downloaded instead of opening another request.
	mergeGap = 48 << 10
)

// Client limits and counts requests.
type Client struct {
	HTTP     *http.Client
	Slots    chan struct{}
	Requests atomic.Int64
	Bytes    atomic.Int64
}

func NewClient(parallel int) *Client {
	t := http.DefaultTransport.(*http.Transport).Clone()
	t.MaxIdleConnsPerHost, t.MaxConnsPerHost = parallel, parallel
	return &Client{HTTP: &http.Client{Transport: t, Timeout: 60 * time.Second}, Slots: make(chan struct{}, parallel)}
}

func (c *Client) get(ctx context.Context, url, rng string) (data []byte, total int64, err error) {
	c.Slots <- struct{}{}
	defer func() { <-c.Slots }()
	for try := 0; try < 4; try++ {
		if try > 0 {
			select {
			case <-ctx.Done():
				return nil, 0, ctx.Err()
			case <-time.After(time.Duration(try*try) * 500 * time.Millisecond):
			}
		}
		if data, total, err = c.once(ctx, url, rng); err == nil {
			return data, total, nil
		}
	}
	return nil, 0, fmt.Errorf("%s %s: %w", url, rng, err)
}

func (c *Client) once(ctx context.Context, url, rng string) ([]byte, int64, error) {
	req, err := http.NewRequestWithContext(ctx, "GET", url, nil)
	if err != nil {
		return nil, 0, err
	}
	want := http.StatusOK
	if rng != "" {
		req.Header.Set("Range", "bytes="+rng)
		want = http.StatusPartialContent
	}
	res, err := c.HTTP.Do(req)
	if err != nil {
		return nil, 0, err
	}
	defer res.Body.Close()
	if res.StatusCode != want {
		return nil, 0, fmt.Errorf("status %d", res.StatusCode)
	}
	data, err := io.ReadAll(res.Body)
	if err != nil {
		return nil, 0, err
	}
	if res.ContentLength >= 0 && int64(len(data)) != res.ContentLength {
		return nil, 0, io.ErrUnexpectedEOF
	}
	c.Requests.Add(1)
	c.Bytes.Add(int64(len(data)))
	total := int64(len(data))
	if cr := res.Header.Get("Content-Range"); cr != "" {
		total, _ = strconv.ParseInt(cr[strings.LastIndexByte(cr, '/')+1:], 10, 64)
	}
	return data, total, nil
}

// Get downloads a whole small object.
func (c *Client) Get(ctx context.Context, url string) ([]byte, error) {
	d, _, err := c.get(ctx, url, "")
	return d, err
}

type File struct {
	c        *Client
	url      string
	tail     []byte
	tailFrom uint64
	vars     map[string][]byte
}

func (f *File) read(ctx context.Context, off, size uint64) ([]byte, error) {
	if size == 0 {
		return nil, nil
	}
	if off >= f.tailFrom && off+size <= f.tailFrom+uint64(len(f.tail)) {
		return f.tail[off-f.tailFrom : off-f.tailFrom+size], nil
	}
	d, _, err := f.c.get(ctx, f.url, fmt.Sprintf("%d-%d", off, off+size-1))
	if err == nil && uint64(len(d)) != size {
		err = io.ErrUnexpectedEOF
	}
	return d, err
}

// Open reads the metadata of every variable.
func Open(ctx context.Context, c *Client, url string) (*File, error) {
	tail, total, err := c.get(ctx, url, fmt.Sprintf("-%d", tailSize))
	if err != nil {
		return nil, err
	}
	f := &File{c: c, url: url, tail: tail, tailFrom: uint64(total) - uint64(len(tail)), vars: map[string][]byte{}}
	n := int(C.om_trailer_size())
	if len(tail) < n {
		return nil, fmt.Errorf("%s: too short", url)
	}
	var off, size C.uint64_t
	if !C.om_trailer_read(unsafe.Pointer(&tail[len(tail)-n]), &off, &size) {
		return nil, fmt.Errorf("%s: not an om file", url)
	}
	root, err := f.meta(ctx, uint64(off), uint64(size))
	if err != nil {
		return nil, err
	}
	rv := C.om_variable_init(unsafe.Pointer(&root[0]))
	count := int(C.om_variable_get_children_count(rv))
	if count == 0 {
		return nil, fmt.Errorf("%s: no variables", url)
	}
	offs, sizes := make([]C.uint64_t, count), make([]C.uint64_t, count)
	if !C.om_variable_get_children(rv, 0, C.uint32_t(count), &offs[0], &sizes[0]) {
		return nil, fmt.Errorf("%s: bad children", url)
	}
	for i := range offs {
		m, err := f.meta(ctx, uint64(offs[i]), uint64(sizes[i]))
		if err != nil {
			return nil, err
		}
		var l C.uint16_t
		p := C.om_variable_get_name(C.om_variable_init(unsafe.Pointer(&m[0])), &l)
		f.vars[C.GoStringN(p, C.int(l))] = m
	}
	return f, nil
}

func (f *File) meta(ctx context.Context, off, size uint64) ([]byte, error) {
	b, err := f.read(ctx, off, size)
	if err != nil {
		return nil, err
	}
	// Copy into 8-byte aligned memory: the C structs hold 64-bit fields.
	words := make([]uint64, (len(b)+7)/8+1)
	m := unsafe.Slice((*byte)(unsafe.Pointer(&words[0])), len(b))
	copy(m, b)
	if e := C.om_variable_validate(unsafe.Pointer(&m[0]), C.uint64_t(len(m))); e != 0 {
		return nil, fmt.Errorf("%s: bad variable metadata: %s", f.url, C.GoString(C.om_error_string(e)))
	}
	return m, nil
}

func (f *File) Has(name string) bool { _, ok := f.vars[name]; return ok }

// ReadPoints returns the values at the given sorted, unique point indexes.
// In a grid with rows and columns, the index is row * columns + column.
func (f *File) ReadPoints(ctx context.Context, name string, points []uint32) ([]float32, error) {
	m, ok := f.vars[name]
	if !ok {
		return nil, fmt.Errorf("%s: no variable %s", f.url, name)
	}
	v := unsafe.Pointer(&m[0])
	var shape [4]uint64
	if e := C.shim_shape(v, (*C.uint64_t)(&shape[0])); e != 0 {
		return nil, fmt.Errorf("%s %s: shape error %d", f.url, name, int(e))
	}
	rows, columns, chunkRows, chunkColumns := shape[0], shape[1], shape[2], shape[3]
	if len(points) == 0 || uint64(points[len(points)-1]) >= rows*columns {
		return nil, fmt.Errorf("%s %s: point outside the grid", f.url, name)
	}
	var off, size, base, entries C.uint64_t
	if e := C.shim_index_location(v, &off, &size, &base, &entries); e != 0 {
		return nil, fmt.Errorf("%s %s: index error %d", f.url, name, int(e))
	}
	raw, err := f.read(ctx, uint64(off), uint64(size))
	if err != nil {
		return nil, err
	}
	index := make([]uint64, uint64(entries))
	if e := C.shim_decode_index(v, unsafe.Pointer(&raw[0]), C.uint64_t(len(raw)), (*C.uint64_t)(&index[0]), entries); e != 0 {
		return nil, fmt.Errorf("%s %s: index decode error %d", f.url, name, int(e))
	}

	across := (columns + chunkColumns - 1) / chunkColumns
	wanted := map[uint64][]int{} // chunk -> positions in points
	var chunks []uint64
	for i, p := range points {
		row, column := uint64(p)/columns, uint64(p)%columns
		c := row/chunkRows*across + column/chunkColumns
		if _, ok := wanted[c]; !ok {
			chunks = append(chunks, c)
		}
		wanted[c] = append(wanted[c], i)
	}
	slices.Sort(chunks)

	// Group the needed chunks into byte ranges.
	var spans [][]uint64
	for i, c := range chunks {
		if i > 0 && index[c]-index[chunks[i-1]+1] <= mergeGap {
			spans[len(spans)-1] = append(spans[len(spans)-1], c)
		} else {
			spans = append(spans, []uint64{c})
		}
	}
	out := make([]float32, len(points))
	errs := make([]error, len(spans))
	var wg sync.WaitGroup
	for k, span := range spans {
		wg.Add(1)
		go func() {
			defer wg.Done()
			first, last := span[0], span[len(span)-1]
			data, err := f.read(ctx, uint64(base)+index[first], index[last+1]-index[first])
			if err != nil {
				errs[k] = err
				return
			}
			buf := make([]float32, chunkRows*chunkColumns)
			for _, c := range span {
				part := data[index[c]-index[first] : index[c+1]-index[first]]
				var p unsafe.Pointer
				if len(part) > 0 {
					// The decoder may read a few bytes past the end.
					padded := make([]byte, len(part)+64)
					copy(padded, part)
					p = unsafe.Pointer(&padded[0])
				}
				if e := C.shim_decode(v, C.uint64_t(c), p, C.uint64_t(len(part)), (*C.float)(&buf[0])); e != 0 {
					errs[k] = fmt.Errorf("%s %s: chunk %d decode error %d", f.url, name, c, int(e))
					return
				}
				left := c % across * chunkColumns
				width := min(chunkColumns, columns-left)
				for _, i := range wanted[c] {
					row, column := uint64(points[i])/columns, uint64(points[i])%columns
					out[i] = buf[row%chunkRows*width+column-left]
				}
			}
		}()
	}
	wg.Wait()
	for _, e := range errs {
		if e != nil {
			return nil, e
		}
	}
	return out, nil
}
