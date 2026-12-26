#include "om_file_format.h"
// Reads the metadata of one array variable.
int shim_index_location(const void* var, uint64_t* off, uint64_t* size, uint64_t* base, uint64_t* entries);
int shim_decode_index(const void* var, const void* in, uint64_t in_size, uint64_t* out, uint64_t entries);
// Decodes consecutive chunks of a [1, points] or [points] float variable.
int shim_decode(const void* var, uint64_t first_chunk, uint64_t chunk_count, const void* data, uint64_t size, float* out);
uint64_t shim_points(const void* var);
uint64_t shim_chunk(const void* var);
