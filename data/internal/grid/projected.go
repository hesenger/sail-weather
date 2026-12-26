package grid

import "math"

// Grid finds the closest point of a model grid. It returns false outside the grid.
type Grid interface {
	Index(lat, lon float64) (uint32, bool)
}

// Gaussian is the ECMWF O1280 grid.
type Gaussian struct{}

func (Gaussian) Index(lat, lon float64) (uint32, bool) { return Nearest(lat, lon), true }

// Regular has rows from south to north and columns from west to east.
type Regular struct {
	South, West, StepLat, StepLon float64
	Rows, Columns                 int
}

func (g Regular) Index(lat, lon float64) (uint32, bool) {
	row := int(math.Round((lat - g.South) / g.StepLat))
	column := int(math.Round((lon - g.West) / g.StepLon))
	if float64(g.Columns)*g.StepLon > 359.9 {
		column = (column%g.Columns + g.Columns) % g.Columns
	}
	return index(row, column, g.Rows, g.Columns)
}

// Lambert is a conic projection with one standard parallel, on a sphere.
// South and West are the position of the first point; Step is in metres.
type Lambert struct {
	Radius, Parallel, Meridian, South, West, Step float64
	Rows, Columns                                 int
}

func (g Lambert) project(lat, lon float64) (x, y float64) {
	rad := math.Pi / 180
	n := math.Sin(g.Parallel * rad)
	f := math.Cos(g.Parallel*rad) * math.Pow(math.Tan(math.Pi/4+g.Parallel*rad/2), n) / n
	rho := g.Radius * f / math.Pow(math.Tan(math.Pi/4+lat*rad/2), n)
	a := n * (lon - g.Meridian) * rad
	return rho * math.Sin(a), -rho * math.Cos(a)
}

func (g Lambert) Index(lat, lon float64) (uint32, bool) {
	x0, y0 := g.project(g.South, g.West)
	x, y := g.project(lat, lon)
	return index(int(math.Round((y-y0)/g.Step)), int(math.Round((x-x0)/g.Step)), g.Rows, g.Columns)
}

func index(row, column, rows, columns int) (uint32, bool) {
	if row < 0 || column < 0 || row >= rows || column >= columns {
		return 0, false
	}
	return uint32(row*columns + column), true
}

// The grids of the models in use.
var (
	AIFS    = Regular{-90, -180, 0.25, 0.25, 721, 1440}
	GFS     = Regular{-0.11714935 * 1535 / 2, -180, 0.11714935, 360.0 / 3072, 1536, 3072}
	GFSGust = Regular{-90, -180, 0.25, 0.25, 721, 1440}
	GEM     = Regular{-90, -180, 0.15, 0.15, 1201, 2400}
	ARPEGE  = Regular{20, -32, 0.1, 0.1, 521, 741}
	NBM     = Lambert{6371200, 25, 265 - 360, 19.229, 233.723 - 360, 2539.7, 1597, 2345}
	HRRR    = Lambert{6371229, 38.5, -97.5, 21.138, -122.72, 3000, 1059, 1799}
)
