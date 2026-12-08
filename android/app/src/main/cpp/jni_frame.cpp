#include "frame.h"

#include <jni.h>

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_truthlens_app_capture_NativeFrame_copyVisibleRgba(
    JNIEnv* env, jobject, jobject buffer, jint width, jint height,
    jint row_stride, jint pixel_stride, jint left, jint top, jint right, jint bottom) {
    const auto bytes = truthlens::rgba_size(width, height);
    const auto available = env->GetDirectBufferCapacity(buffer);
    const auto* source = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(buffer));
    if (!bytes || available < 0 || !source) {
        return nullptr;
    }

    auto destination = env->NewByteArray(static_cast<jsize>(bytes));
    if (!destination) {
        return nullptr;
    }

    auto* pixels = env->GetByteArrayElements(destination, nullptr);
    if (!pixels) {
        return nullptr;
    }

    const bool visible = truthlens::copy_visible_rgba(
        source, static_cast<std::size_t>(available), width, height, row_stride,
        pixel_stride, {left, top, right, bottom}, reinterpret_cast<std::uint8_t*>(pixels));
    env->ReleaseByteArrayElements(destination, pixels, visible ? 0 : JNI_ABORT);
    return visible ? destination : nullptr;
}
