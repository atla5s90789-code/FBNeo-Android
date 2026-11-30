#include "host.h"

#include <dlfcn.h>

#include <cstdarg>
#include <cstdio>
#include <cstring>

#include "libretro.h"

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace host {
namespace {

struct Core {
    void* handle = nullptr;
#define SYM(name) decltype(&::name) name = nullptr
    SYM(retro_set_environment);
    SYM(retro_set_video_refresh);
    SYM(retro_set_audio_sample);
    SYM(retro_set_audio_sample_batch);
    SYM(retro_set_input_poll);
    SYM(retro_set_input_state);
    SYM(retro_init);
    SYM(retro_deinit);
    SYM(retro_api_version);
    SYM(retro_get_system_av_info);
    SYM(retro_set_controller_port_device);
    SYM(retro_reset);
    SYM(retro_run);
    SYM(retro_serialize_size);
    SYM(retro_serialize);
    SYM(retro_unserialize);
    SYM(retro_load_game);
    SYM(retro_unload_game);
#undef SYM
} core;

std::string systemDirectory, saveDirectory, message;
std::map<std::string, std::string> overrides;  // chosen by the app
std::map<std::string, std::string> variables;  // declared by the core, current value
bool variablesChanged = false;
bool gameLoaded = false;
bool freshFrame = false;
retro_pixel_format pixelFormat = RETRO_PIXEL_FORMAT_0RGB1555;
unsigned rotation = 0;  // quarter turns, counter-clockwise
retro_system_av_info avInfo{};
Frame current;
std::vector<int16_t> samples;
std::atomic<uint16_t> input{0};

void logPrint(retro_log_level level, const char* fmt, ...) {
    va_list args;
    va_start(args, fmt);
#ifdef __ANDROID__
    __android_log_vprint(level >= RETRO_LOG_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO,
                         "FbneoCore", fmt, args);
#else
    (void)level;
    vfprintf(stderr, fmt, args);
#endif
    va_end(args);
}

// Format: "Description; default|second|third"
void declareVariable(const char* key, const char* spec) {
    auto chosen = overrides.find(key);
    if (chosen != overrides.end()) {
        variables[key] = chosen->second;
        return;
    }
    if (variables.count(key)) return;
    const char* values = strstr(spec, "; ");
    if (!values) return;
    values += 2;
    const char* end = strchr(values, '|');
    variables[key] = end ? std::string(values, end) : std::string(values);
}

bool environment(unsigned cmd, void* data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            *static_cast<const char**>(data) = systemDirectory.c_str();
            return true;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            *static_cast<const char**>(data) = saveDirectory.c_str();
            return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
            pixelFormat = *static_cast<const retro_pixel_format*>(data);
            return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *static_cast<bool*>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
            *static_cast<unsigned*>(data) = 0;  // ask for the simple SET_VARIABLES form
            return true;
        case RETRO_ENVIRONMENT_SET_VARIABLES:
            for (auto* v = static_cast<const retro_variable*>(data); v && v->key; ++v)
                declareVariable(v->key, v->value);
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            auto* v = static_cast<retro_variable*>(data);
            auto chosen = overrides.find(v->key);
            if (chosen != overrides.end()) {
                v->value = chosen->second.c_str();
                return true;
            }
            auto found = variables.find(v->key);
            v->value = found == variables.end() ? nullptr : found->second.c_str();
            return v->value != nullptr;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            *static_cast<bool*>(data) = variablesChanged;
            variablesChanged = false;
            return true;
        case RETRO_ENVIRONMENT_SET_ROTATION:
            rotation = *static_cast<const unsigned*>(data) & 3;
            return true;
        case RETRO_ENVIRONMENT_SET_GEOMETRY:
            avInfo.geometry = *static_cast<const retro_game_geometry*>(data);
            return true;
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
            avInfo = *static_cast<const retro_system_av_info*>(data);
            return true;
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            static_cast<retro_log_callback*>(data)->log = logPrint;
            return true;
        case RETRO_ENVIRONMENT_SET_MESSAGE:
            message = static_cast<const retro_message*>(data)->msg;
            return true;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true;
        default:
            return false;
    }
}

inline uint16_t from1555(uint16_t p) {
    return static_cast<uint16_t>(((p & 0x7FE0) << 1) | (p & 0x001F));
}
inline uint16_t from8888(uint32_t p) {
    return static_cast<uint16_t>(((p >> 8) & 0xF800) | ((p >> 5) & 0x07E0) | ((p >> 3) & 0x001F));
}

template <typename Pixel, typename Convert>
void blit(const void* data, int width, int height, size_t pitch, Convert convert) {
    const bool sideways = rotation & 1;
    current.width = sideways ? height : width;
    current.height = sideways ? width : height;
    current.pixels.resize(static_cast<size_t>(width) * height);
    uint16_t* out = current.pixels.data();
    for (int y = 0; y < height; ++y) {
        auto* row = reinterpret_cast<const Pixel*>(static_cast<const uint8_t*>(data) + y * pitch);
        for (int x = 0; x < width; ++x) {
            int dx = x, dy = y;
            switch (rotation) {
                case 1: dx = y;             dy = width - 1 - x;  break;  // 90 ccw
                case 2: dx = width - 1 - x; dy = height - 1 - y; break;  // 180
                case 3: dx = height - 1 - y; dy = x;             break;  // 270 ccw
                default: break;
            }
            out[dy * current.width + dx] = convert(row[x]);
        }
    }
}

void videoRefresh(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (!data || !width || !height) return;  // duplicated or skipped frame
    if (pixelFormat == RETRO_PIXEL_FORMAT_XRGB8888)
        blit<uint32_t>(data, width, height, pitch, from8888);
    else if (pixelFormat == RETRO_PIXEL_FORMAT_0RGB1555)
        blit<uint16_t>(data, width, height, pitch, from1555);
    else
        blit<uint16_t>(data, width, height, pitch, [](uint16_t p) { return p; });
    freshFrame = true;
}

void audioSample(int16_t left, int16_t right) {
    samples.push_back(left);
    samples.push_back(right);
}

size_t audioBatch(const int16_t* data, size_t frames) {
    samples.insert(samples.end(), data, data + frames * 2);
    return frames;
}

void inputPoll() {}

int16_t inputState(unsigned port, unsigned device, unsigned, unsigned id) {
    if (port != 0 || (device & RETRO_DEVICE_MASK) != RETRO_DEVICE_JOYPAD) return 0;
    const uint16_t mask = input.load(std::memory_order_relaxed);
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return static_cast<int16_t>(mask);
    return id < 16 ? (mask >> id) & 1 : 0;
}

bool openCore(const std::string& path, std::string& error) {
    core.handle = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!core.handle) {
        const char* why = dlerror();
        error = std::string("Core gagal dimuat: ") + (why ? why : "?");
        return false;
    }
#define LOAD(name)                                                          \
    core.name = reinterpret_cast<decltype(core.name)>(dlsym(core.handle, #name)); \
    if (!core.name) { error = "Core tidak lengkap: " #name; return false; }
    LOAD(retro_set_environment)
    LOAD(retro_set_video_refresh)
    LOAD(retro_set_audio_sample)
    LOAD(retro_set_audio_sample_batch)
    LOAD(retro_set_input_poll)
    LOAD(retro_set_input_state)
    LOAD(retro_init)
    LOAD(retro_deinit)
    LOAD(retro_api_version)
    LOAD(retro_get_system_av_info)
    LOAD(retro_set_controller_port_device)
    LOAD(retro_reset)
    LOAD(retro_run)
    LOAD(retro_serialize_size)
    LOAD(retro_serialize)
    LOAD(retro_unserialize)
    LOAD(retro_load_game)
    LOAD(retro_unload_game)
#undef LOAD
    if (core.retro_api_version() != RETRO_API_VERSION) {
        error = "Versi API core tidak cocok";
        return false;
    }
    return true;
}

void closeCore() {
    if (core.handle) dlclose(core.handle);
    core = Core{};
}

}  // namespace

bool load(const std::string& corePath, const std::string& romPath,
          const std::string& systemDir, const std::string& saveDir,
          const std::map<std::string, std::string>& options, std::string& error) {
    unload();
    systemDirectory = systemDir;
    saveDirectory = saveDir;
    overrides = options;
    variables.clear();
    variablesChanged = false;
    freshFrame = false;
    pixelFormat = RETRO_PIXEL_FORMAT_0RGB1555;
    rotation = 0;
    avInfo = {};
    current = {};
    samples.clear();
    message.clear();
    input = 0;

    if (!openCore(corePath, error)) {
        closeCore();
        return false;
    }
    core.retro_set_environment(environment);
    core.retro_init();
    core.retro_set_video_refresh(videoRefresh);
    core.retro_set_audio_sample(audioSample);
    core.retro_set_audio_sample_batch(audioBatch);
    core.retro_set_input_poll(inputPoll);
    core.retro_set_input_state(inputState);

    retro_game_info game{};
    game.path = romPath.c_str();
    if (!core.retro_load_game(&game)) {
        error = message.empty() ? "Game gagal dibuka. Cek versi ROM dan BIOS-nya." : message;
        core.retro_deinit();
        closeCore();
        return false;
    }
    core.retro_get_system_av_info(&avInfo);
    core.retro_set_controller_port_device(0, RETRO_DEVICE_JOYPAD);
    gameLoaded = true;
    return true;
}

void unload() {
    if (!gameLoaded) return;
    gameLoaded = false;
    core.retro_unload_game();  // FBNeo writes NVRAM and high scores here
    core.retro_deinit();
    closeCore();
}

bool loaded() { return gameLoaded; }

void runFrame() {
    if (!gameLoaded) return;
    samples.clear();
    core.retro_run();
}

void reset() {
    if (gameLoaded) core.retro_reset();
}

const Frame& frame() { return current; }

bool takeNewFrame() {
    const bool fresh = freshFrame;
    freshFrame = false;
    return fresh;
}

std::vector<int16_t>& audio() { return samples; }
double fps() { return avInfo.timing.fps; }
double sampleRate() { return avInfo.timing.sample_rate; }

float aspectRatio() {
    if (avInfo.geometry.aspect_ratio > 0) return avInfo.geometry.aspect_ratio;
    return current.height ? static_cast<float>(current.width) / current.height : 4.0f / 3.0f;
}

std::string lastMessage() { return message; }
void setInput(uint16_t mask) { input.store(mask, std::memory_order_relaxed); }

void setOption(const std::string& key, const std::string& value) {
    overrides[key] = value;
    variablesChanged = true;
}

bool saveState(const std::string& path) {
    if (!gameLoaded) return false;
    const size_t size = core.retro_serialize_size();
    if (!size) return false;
    std::vector<uint8_t> state(size);
    if (!core.retro_serialize(state.data(), size)) return false;
    // write to a temporary file first so a crash cannot destroy the old save
    const std::string temporary = path + ".tmp";
    FILE* file = fopen(temporary.c_str(), "wb");
    if (!file) return false;
    bool ok = fwrite(state.data(), 1, size, file) == size;
    ok = fclose(file) == 0 && ok;
    ok = ok && rename(temporary.c_str(), path.c_str()) == 0;
    if (!ok) remove(temporary.c_str());
    return ok;
}

bool loadState(const std::string& path) {
    if (!gameLoaded) return false;
    FILE* file = fopen(path.c_str(), "rb");
    if (!file) return false;
    std::vector<uint8_t> state;
    uint8_t chunk[65536];
    size_t got;
    while ((got = fread(chunk, 1, sizeof(chunk), file)) > 0)
        state.insert(state.end(), chunk, chunk + got);
    fclose(file);
    return !state.empty() && core.retro_unserialize(state.data(), state.size());
}

}  // namespace host
