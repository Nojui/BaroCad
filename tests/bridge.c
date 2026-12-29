#define main host_main
#include "../native/reader.c"
#undef main
#include <jni.h>
JNIEXPORT jint JNICALL Java_kr_field_viewer_Decoder_convert(JNIEnv *e, jclass cl, jint input, jint output) {
 return convert(input,output);
}
