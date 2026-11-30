#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <jni.h>

#include <algorithm>
#include <cstring>
#include <mutex>

#include "host.h"

namespace {

std::mutex windowLock;
ANativeWindow* window = nullptr;
int bufferWidth = 0, bufferHeight = 0;

std::string text(JNIEnv* env, jstring value) {
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

// The surface buffer has the game's own size; Android's compositor scales it
// to the screen, which costs the CPU nothing.
void present(bool force) {
    const bool fresh = host::takeNewFrame();
    const host::Frame& frame = host::frame();
    std::lock_guard<std::mutex> guard(windowLock);
    if (!window || !frame.width || (!fresh && !force)) return;
    if (frame.width != bufferWidth || frame.height != bufferHeight) {
        ANativeWindow_setBuffersGeometry(window, frame.width, frame.height, WINDOW_FORMAT_RGB_565);
        bufferWidth = frame.width;
        bufferHeight = frame.height;
    }
    ANativeWindow_Buffer buffer;
    if (ANativeWindow_lock(window, &buffer, nullptr) != 0) return;
    const int rows = std::min(frame.height, buffer.height);
    const int columns = std::min(frame.width, buffer.width);
    auto* out = static_cast<uint16_t*>(buffer.bits);
    for (int y = 0; y < rows; ++y)
        memcpy(out + y * buffer.stride, frame.pixels.data() + y * frame.width, columns * 2);
    ANativeWindow_unlockAndPost(window);
}

}  // namespace

#define JNI(type, name) extern "C" JNIEXPORT type JNICALL Java_id_atla5s_fbneo_Native_##name

JNI(jstring, load)(JNIEnv* env, jobject, jstring corePath, jstring rom, jstring systemDir,
                   jstring saveDir, jobjectArray keys, jobjectArray values) {
    std::map<std::string, std::string> options;
    const jsize count = env->GetArrayLength(keys);
    for (jsize i = 0; i < count; ++i) {
        auto key = static_cast<jstring>(env->GetObjectArrayElement(keys, i));
        auto value = static_cast<jstring>(env->GetObjectArrayElement(values, i));
        options[text(env, key)] = text(env, value);
        env->DeleteLocalRef(key);
        env->DeleteLocalRef(value);
    }
    std::string error;
    if (host::load(text(env, corePath), text(env, rom), text(env, systemDir),
                   text(env, saveDir), options, error))
        return nullptr;
    return env->NewStringUTF(error.c_str());
}

JNI(void, unload)(JNIEnv*, jobject) { host::unload(); }
JNI(void, reset)(JNIEnv*, jobject) { host::reset(); }

// Runs one frame, draws it, and returns the number of audio shorts written to `out`.
JNI(jint, runFrame)(JNIEnv* env, jobject, jshortArray out) {
    host::runFrame();
    present(false);
    auto& audio = host::audio();
    const jsize count = std::min<jsize>(env->GetArrayLength(out), static_cast<jsize>(audio.size()));
    env->SetShortArrayRegion(out, 0, count, audio.data());
    return count;
}

JNI(void, redraw)(JNIEnv*, jobject) { present(true); }
JNI(jdouble, fps)(JNIEnv*, jobject) { return host::fps(); }
JNI(jdouble, sampleRate)(JNIEnv*, jobject) { return host::sampleRate(); }
JNI(jfloat, aspectRatio)(JNIEnv*, jobject) { return host::aspectRatio(); }
JNI(void, setInput)(JNIEnv*, jobject, jint mask) { host::setInput(static_cast<uint16_t>(mask)); }

JNI(void, setOption)(JNIEnv* env, jobject, jstring key, jstring value) {
    host::setOption(text(env, key), text(env, value));
}

JNI(jboolean, saveState)(JNIEnv* env, jobject, jstring path) {
    return host::saveState(text(env, path));
}

JNI(jboolean, loadState)(JNIEnv* env, jobject, jstring path) {
    return host::loadState(text(env, path));
}

JNI(void, setSurface)(JNIEnv* env, jobject, jobject surface) {
    std::lock_guard<std::mutex> guard(windowLock);
    if (window) ANativeWindow_release(window);
    window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    bufferWidth = bufferHeight = 0;
}
