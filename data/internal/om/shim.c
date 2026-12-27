#include "shim.h"
#include <stdlib.h>
int shim_index_location(const void* var, uint64_t* off, uint64_t* size, uint64_t* base, uint64_t* entries) {
    return om_variable_chunk_index_read(om_variable_init(var), off, size, base, entries);
}
int shim_decode_index(const void* var, const void* in, uint64_t in_size, uint64_t* out, uint64_t entries) {
    return om_variable_decode_chunk_index(om_variable_init(var), in, in_size, out, entries);
}
int shim_shape(const void* var, uint64_t* out) {
    const OmVariable_t* v = om_variable_init(var);
    uint64_t n = om_variable_get_dimensions_count(v);
    if (n < 1 || n > 2 || om_variable_get_type(v) != DATA_TYPE_FLOAT_ARRAY) return 100;
    const uint64_t *dims = om_variable_get_dimensions(v), *chunks = om_variable_get_chunks(v);
    out[0] = n == 2 ? dims[0] : 1;
    out[1] = dims[n - 1];
    out[2] = n == 2 ? chunks[0] : 1;
    out[3] = chunks[n - 1];
    return 0;
}
int shim_decode(const void* var, uint64_t chunk_index, const void* data, uint64_t size, float* out) {
    uint64_t s[4];
    int bad = shim_shape(var, s);
    if (bad) return bad;
    const OmVariable_t* v = om_variable_init(var);
    uint64_t n = om_variable_get_dimensions_count(v), across = (s[1] + s[3] - 1) / s[3];
    uint64_t offset[2] = {chunk_index / across * s[2], chunk_index % across * s[3]};
    uint64_t len[2] = {om_min(s[2], s[0] - offset[0]), om_min(s[3], s[1] - offset[1])}, zero[2] = {0, 0};
    OmDecoder_t d;
    OmError_t e = om_decoder_init(&d, v, n, offset + 2 - n, len + 2 - n, zero, len + 2 - n, 512, 65536);
    if (e != ERROR_OK) return e;
    void* tmp = malloc(om_decoder_read_buffer_size(&d));
    if (!tmp) return 102;
    OmRange_t r = {chunk_index, chunk_index + 1};
    bool ok = om_decoder_decode_chunks(&d, r, data, size, out, tmp, &e);
    free(tmp);
    return ok ? 0 : (e == ERROR_OK ? 103 : e);
}
