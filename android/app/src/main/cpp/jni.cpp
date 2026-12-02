#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <jni.h>

#include <sched.h>
#include <unistd.h>

#include <algorithm>
#include <cstdio>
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

// On phones with fast and slow cores, keeps the emulation thread on the fast ones.
// Returns how many cores it may use now (0 = left alone).
JNI(jint, preferFastCores)(JNIEnv*, jobject) {
    long freq[64];
    const long cores = std::min<long>(sysconf(_SC_NPROCESSORS_CONF), 64);
    long best = 0;
    for (long i = 0; i < cores; ++i) {
        freq[i] = 0;
        char path[96];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%ld/cpufreq/cpuinfo_max_freq", i);
        if (FILE* f = fopen(path, "r")) {
            if (fscanf(f, "%ld", &freq[i]) != 1) freq[i] = 0;
            fclose(f);
        }
        best = std::max(best, freq[i]);
    }
    if (best <= 0) return 0;
    cpu_set_t set;
    CPU_ZERO(&set);
    int used = 0;
    for (long i = 0; i < cores; ++i)
        if (freq[i] >= best * 9 / 10) { CPU_SET(i, &set); ++used; }
    if (used == 0 || used == cores) return 0;  // all alike: nothing to gain
    return sched_setaffinity(0, sizeof set, &set) == 0 ? used : 0;
}

JNI(void, unload)(JNIEnv*, jobject) { host::unload(); }
JNI(void, reset)(JNIEnv*, jobject) { host::reset(); }

// Runs one frame, draws it if asked, and returns the number of audio shorts written to `out`.
JNI(jint, runFrame)(JNIEnv* env, jobject, jshortArray out, jboolean draw) {
    host::runFrame();
    if (draw) present(false);
    auto& audio = host::audio();
    const jsize count = std::min<jsize>(env->GetArrayLength(out), static_cast<jsize>(audio.size()));
    env->SetShortArrayRegion(out, 0, count, audio.data());
    return count;
}

JNI(void, setRewind)(JNIEnv*, jobject, jint megabytes, jint interval, jint maxPoints) {
    host::setRewind(static_cast<size_t>(megabytes) * 1024 * 1024, interval,
                    static_cast<size_t>(maxPoints));
}

JNI(jboolean, rewindTooBig)(JNIEnv*, jobject) { return host::rewindTooBig(); }
JNI(void, markNow)(JNIEnv*, jobject) { host::markNow(); }
JNI(jint, timelineSize)(JNIEnv*, jobject) { return static_cast<jint>(host::timelineSize()); }

// {width, height, frames before the newest point}, or null
JNI(jintArray, timelineInfo)(JNIEnv* env, jobject, jint index) {
    const host::Frame* picture = host::timelinePicture(static_cast<size_t>(index));
    if (!picture) return nullptr;
    const jint info[3] = {picture->width, picture->height,
                          host::framesBeforeEnd(static_cast<size_t>(index))};
    jintArray result = env->NewIntArray(3);
    env->SetIntArrayRegion(result, 0, 3, info);
    return result;
}

JNI(jshortArray, timelinePixels)(JNIEnv* env, jobject, jint index) {
    const host::Frame* picture = host::timelinePicture(static_cast<size_t>(index));
    if (!picture) return nullptr;
    const auto count = static_cast<jsize>(picture->pixels.size());
    jshortArray result = env->NewShortArray(count);
    env->SetShortArrayRegion(result, 0, count,
                             reinterpret_cast<const jshort*>(picture->pixels.data()));
    return result;
}

JNI(jboolean, rewindTo)(JNIEnv*, jobject, jint index) {
    const bool moved = host::rewindTo(static_cast<size_t>(index));
    if (moved) present(false);
    return moved;
}

// width and height of the current picture
JNI(jintArray, frameSize)(JNIEnv* env, jobject) {
    const jint size[2] = {host::frame().width, host::frame().height};
    jintArray result = env->NewIntArray(2);
    env->SetIntArrayRegion(result, 0, 2, size);
    return result;
}

JNI(jshortArray, framePixels)(JNIEnv* env, jobject) {
    const auto& pixels = host::frame().pixels;
    jshortArray result = env->NewShortArray(static_cast<jsize>(pixels.size()));
    env->SetShortArrayRegion(result, 0, static_cast<jsize>(pixels.size()),
                             reinterpret_cast<const jshort*>(pixels.data()));
    return result;
}

JNI(void, redraw)(JNIEnv*, jobject) { present(true); }
JNI(jdouble, fps)(JNIEnv*, jobject) { return host::fps(); }
JNI(jdouble, sampleRate)(JNIEnv*, jobject) { return host::sampleRate(); }
JNI(jfloat, aspectRatio)(JNIEnv*, jobject) { return host::aspectRatio(); }
JNI(void, setInput)(JNIEnv*, jobject, jint mask) { host::setInput(static_cast<uint16_t>(mask)); }

JNI(jobjectArray, options)(JNIEnv* env, jobject) {
    const auto flat = host::optionList();
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(flat.size()),
                                           env->FindClass("java/lang/String"), nullptr);
    for (size_t i = 0; i < flat.size(); ++i) {
        jstring s = env->NewStringUTF(flat[i].c_str());
        env->SetObjectArrayElement(out, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return out;
}

JNI(void, setOption)(JNIEnv* env, jobject, jstring key, jstring value) {
    host::setOption(text(env, key), text(env, value));
}

JNI(jboolean, saveState)(JNIEnv* env, jobject, jstring path) {
    return host::saveState(text(env, path));
}

JNI(jboolean, loadState)(JNIEnv* env, jobject, jstring path) {
    return host::loadState(text(env, path));
}

JNI(jstring, coreLog)(JNIEnv* env, jobject) {
    // the log can contain bytes that are not valid UTF-8, which NewStringUTF rejects
    std::string text = host::log();
    for (char& c : text)
        if (static_cast<unsigned char>(c) >= 0x80) c = '?';
    return env->NewStringUTF(text.c_str());
}

JNI(jint, memorySize)(JNIEnv*, jobject) {
    return static_cast<jint>(memsearch::totalSize(host::memory()));
}

JNI(jint, searchStart)(JNIEnv*, jobject, jint type, jboolean bcd, jboolean known, jlong value) {
    const int64_t wanted = value;
    const memsearch::Format format{static_cast<memsearch::Type>(type), bcd == JNI_TRUE};
    return static_cast<jint>(host::search().start(host::memory(), format, known ? &wanted : nullptr));
}

JNI(jint, searchFilter)(JNIEnv*, jobject, jint compare, jlong value) {
    return static_cast<jint>(
        host::search().filter(host::memory(), static_cast<memsearch::Compare>(compare), value));
}

// -1 when no search is running
JNI(jint, searchCount)(JNIEnv*, jobject) {
    return host::search().active() ? static_cast<jint>(host::search().count()) : -1;
}

// address, value, previous value for each hit
JNI(jlongArray, searchResults)(JNIEnv* env, jobject, jint limit) {
    const auto hits = host::search().results(host::memory(), limit);
    std::vector<jlong> flat;
    for (const auto& hit : hits) {
        flat.push_back(hit.address);
        flat.push_back(hit.value);
        flat.push_back(hit.previous);
    }
    jlongArray result = env->NewLongArray(static_cast<jsize>(flat.size()));
    env->SetLongArrayRegion(result, 0, static_cast<jsize>(flat.size()), flat.data());
    return result;
}

JNI(void, searchClear)(JNIEnv*, jobject) { host::search().clear(); }

JNI(jboolean, poke)(JNIEnv*, jobject, jint address, jint type, jboolean bcd, jlong value) {
    const memsearch::Format format{static_cast<memsearch::Type>(type), bcd == JNI_TRUE};
    return memsearch::write(host::memory(), static_cast<uint32_t>(address), format, value);
}

// address, type, bcd, value for each frozen number
JNI(void, setFreezes)(JNIEnv* env, jobject, jlongArray flat) {
    std::vector<jlong> values(env->GetArrayLength(flat));
    env->GetLongArrayRegion(flat, 0, static_cast<jsize>(values.size()), values.data());
    std::vector<memsearch::Freeze> freezes;
    for (size_t i = 0; i + 3 < values.size(); i += 4)
        freezes.push_back({static_cast<uint32_t>(values[i]),
                           {static_cast<memsearch::Type>(values[i + 1]), values[i + 2] != 0},
                           values[i + 3]});
    host::setFreezes(freezes);
}

JNI(void, setSurface)(JNIEnv* env, jobject, jobject surface) {
    std::lock_guard<std::mutex> guard(windowLock);
    if (window) ANativeWindow_release(window);
    window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    bufferWidth = bufferHeight = 0;
}
