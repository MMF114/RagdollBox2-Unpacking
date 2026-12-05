#include <jni.h>
#include <zstd.h>

#include <cstdlib>
#include <cstring>
#include <cstdint>

namespace {

/**
 * 解压一段 zstd 帧。
 *
 * capacity <= 0 时向帧头询问原始长度；超过 64 MB 视为异常数据直接拒绝。
 * 返回 null 表示失败，Kotlin 侧会转成 IOException。
 */
jbyteArray inflate(JNIEnv *env, jbyteArray src, jint capacity) {
    if (src == nullptr) return nullptr;

    const jsize srcLen = env->GetArrayLength(src);
    if (srcLen <= 0) return nullptr;

    jbyte *srcBuf = env->GetByteArrayElements(src, nullptr);
    if (srcBuf == nullptr) return nullptr;

    size_t cap;
    if (capacity > 0) {
        cap = static_cast<size_t>(capacity);
    } else {
        const unsigned long long declared =
                ZSTD_getFrameContentSize(srcBuf, static_cast<size_t>(srcLen));
        if (declared == ZSTD_CONTENTSIZE_ERROR || declared == ZSTD_CONTENTSIZE_UNKNOWN) {
            env->ReleaseByteArrayElements(src, srcBuf, JNI_ABORT);
            return nullptr;
        }
        cap = static_cast<size_t>(declared);
    }

    constexpr size_t MAX_OUTPUT = 64ull * 1024 * 1024;
    if (cap == 0 || cap > MAX_OUTPUT) {
        env->ReleaseByteArrayElements(src, srcBuf, JNI_ABORT);
        return nullptr;
    }

    auto *out = static_cast<uint8_t *>(std::malloc(cap));
    if (out == nullptr) {
        env->ReleaseByteArrayElements(src, srcBuf, JNI_ABORT);
        return nullptr;
    }

    const size_t written =
            ZSTD_decompress(out, cap, srcBuf, static_cast<size_t>(srcLen));
    env->ReleaseByteArrayElements(src, srcBuf, JNI_ABORT);

    if (ZSTD_isError(written) || written == 0 || written > cap) {
        std::free(out);
        return nullptr;
    }

    jbyteArray result = env->NewByteArray(static_cast<jsize>(written));
    if (result != nullptr) {
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(written),
                                reinterpret_cast<const jbyte *>(out));
    }
    std::free(out);
    return result;
}

}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_cowcowb_rdb2unpack_script_ZstdNative_nativeDecompress(
        JNIEnv *env, jclass, jbyteArray src, jint capacity) {
    return inflate(env, src, capacity);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_cowcowb_rdb2unpack_script_ZstdNative_nativeIsFrame(
        JNIEnv *env, jclass, jbyteArray src) {
    if (src == nullptr) return JNI_FALSE;
    const jsize len = env->GetArrayLength(src);
    if (len < 4) return JNI_FALSE;
    jbyte *buf = env->GetByteArrayElements(src, nullptr);
    if (buf == nullptr) return JNI_FALSE;
    const bool ok = ZSTD_isFrame(buf, static_cast<size_t>(len)) != 0;
    env->ReleaseByteArrayElements(src, buf, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}
