#include "om_file_format.h"
// Reads the metadata of one array variable.
int shim_index_location(const void* var, uint64_t* off, uint64_t* size, uint64_t* base, uint64_t* entries);
int shim_decode_index(const void* var, const void* in, uint64_t in_size, uint64_t* out, uint64_t entries);
// Decodes one chunk of a float variable with one or two dimensions.
int shim_decode(const void* var, uint64_t chunk_index, const void* data, uint64_t size, float* out);
// Rows, columns, and the rows and columns of one chunk.
int shim_shape(const void* var, uint64_t* out);
