// SPDX-License-Identifier: GPL-3.0-or-later
#include "config.h"
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <errno.h>
#include "dwg.h"
#include "common.h"
#include "bits.h"
#include "decode.h"
#include "out_dxf.h"

// Only descriptors for private, seekable, disposable files cross into this process.
static int convert(int input, int output) {
    struct stat st;
    if (fstat(input, &st) || st.st_size < 6 || st.st_size > 80LL*1024*1024) return -1;
    Bit_Chain in = {0}, dxf = {0};
    Dwg_Data doc = {0};
    in.size = (size_t)st.st_size;
    unsigned char *bytes = calloc(in.size + 32, 1);
    if (!bytes) return -2;
    in.chain = bytes;
    for (size_t pos = 0; pos < in.size;) {
        ssize_t got = pread(input, bytes + pos, in.size - pos, pos);
        if (got < 0 && errno == EINTR) continue;
        if (got <= 0) {free(bytes); return -3;}
        pos += got;
    }
    int err = dwg_decode(&in, &doc);
    if (err >= DWG_ERR_CRITICAL) {free(bytes); return -4;}
    dxf.version = doc.header.version;
    dxf.from_version = doc.header.from_version;
    dxf.fh = fdopen(dup(output), "wb");
    if (!dxf.fh) {dwg_free(&doc); free(bytes); return -5;}
    int ret = dwg_write_dxf(&dxf, &doc);
    int failed = ferror(dxf.fh);
    failed |= fclose(dxf.fh);
    dwg_free(&doc);
    free(bytes);
    if (failed || ret >= DWG_ERR_CRITICAL) return -6;
    return (err | ret);
}
#ifdef __ANDROID__
#include <jni.h>
#include <sys/resource.h>
JNIEXPORT jint JNICALL Java_kr_field_viewer_Decoder_convert(JNIEnv *e, jclass cl, jint input, jint output) {
    // Cap output even if a corrupt input expands indefinitely.
    struct rlimit lim = {384LL*1024*1024,384LL*1024*1024};
    setrlimit(RLIMIT_FSIZE,&lim);
    return convert(input,output);
}
#else
int main(int n, char **v) {
    if(n!=3) return 2;
    int i=open(v[1],O_RDONLY), o=open(v[2],O_CREAT|O_TRUNC|O_WRONLY,0600);
    int result=convert(i,o);
    fprintf(stderr,"reader=%d\n",result);
    close(i);close(o);
    return result<0;
}
#endif
