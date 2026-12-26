#include "shim.h"
#include <stdlib.h>
int shim_index_location(const void* var, uint64_t* off, uint64_t* size, uint64_t* base, uint64_t* entries) {
    return om_variable_chunk_index_read(om_variable_init(var), off, size, base, entries);
}
int shim_decode_index(const void* var, const void* in, uint64_t in_size, uint64_t* out, uint64_t entries) {
    return om_variable_decode_chunk_index(om_variable_init(var), in, in_size, out, entries);
}
uint64_t shim_points(const void* var) {
    const OmVariable_t* v = om_variable_init(var);
    return om_variable_get_dimensions(v)[om_variable_get_dimensions_count(v) - 1];
}
uint64_t shim_chunk(const void* var) {
    const OmVariable_t* v = om_variable_init(var);
    return om_variable_get_chunks(v)[om_variable_get_dimensions_count(v) - 1];
}
int shim_decode(const void* var, uint64_t first_chunk, uint64_t chunk_count, const void* data, uint64_t size, float* out) {
    const OmVariable_t* v = om_variable_init(var);
    uint64_t n = om_variable_get_dimensions_count(v);
    if (n < 1 || n > 2 || om_variable_get_type(v) != DATA_TYPE_FLOAT_ARRAY) return 100;
    const uint64_t* dims = om_variable_get_dimensions(v);
    if (n == 2 && dims[0] != 1) return 101;
    uint64_t chunk = om_variable_get_chunks(v)[n - 1], start = first_chunk * chunk;
    uint64_t count = om_min(chunk_count * chunk, dims[n - 1] - start);
    uint64_t offset[2] = {0, 0}, len[2] = {1, 1}, zero[2] = {0, 0};
    offset[n - 1] = start;
    len[n - 1] = count;
    OmDecoder_t d;
    OmError_t e = om_decoder_init(&d, v, n, offset, len, zero, len, 512, 65536);
    if (e != ERROR_OK) return e;
    void* tmp = malloc(om_decoder_read_buffer_size(&d));
    if (!tmp) return 102;
    OmRange_t r = {first_chunk, first_chunk + chunk_count};
    bool ok = om_decoder_decode_chunks(&d, r, data, size, out, tmp, &e);
    free(tmp);
    return ok ? 0 : (e == ERROR_OK ? 103 : e);
}
