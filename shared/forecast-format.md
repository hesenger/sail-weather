# Forecast files

Anyone may read the files. Runs are deleted after 4 days, so start from
`index.json`: `run` is the time the model started, `tiles` the names available.
A tile is named by its south and west corner, for example
`v1/runs/20261225T1800Z/-24-046.bin`.

A tile is a gzip file, little endian:

| Bytes | Content |
|---|---|
| 0-3 | `SWD1` |
| 4-11 | run, Unix seconds (int64) |
| 12-15 | south, west in degrees (2 x int16) |
| 16-21 | points per side, hours, variables (3 x uint16) |
| 22-23 | zero |
| 24- | the variables, one after the other |

Each variable has `hours x side x side` int16 values, ordered by hour, then row
from south to north, then column from west to east. Each value is stored as the
difference from the same point one hour before (modulo 65536; the first hour
from zero). All low bytes come first, then all high bytes. After adding up,
-32768 means missing.

| Variable | Divide by | Unit |
|---|---|---|
| wind u, wind v (10 m) | 10 | m/s |
| gust | 10 | m/s |
| rain | 10 | mm |
| wave height | 50 | m |
| wave direction | 1 | degrees |
| wave period | 10 | s |

The data is by Open-Meteo.com and ECMWF, CC BY 4.0. If you use it, credit them.

## Measured rain

`v1/rain.json` is replaced every 10 minutes and covers the coast of Brazil. Each item of `gauges` is
`[latitude, longitude, millimetres in the last hour, Unix time of the last value sent]`. The values are
raw, as the gauges send them. A gauge that stopped sending is not in the list. A zero is only true at the
gauge: showers are often smaller than the distance between two of them.

The data is from the monitoring network of CEMADEN/MCTI. If you use it, credit them.
