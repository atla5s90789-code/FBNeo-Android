#include "host.h"

#include <chrono>
#include <cstdlib>
#include <dlfcn.h>

#include <algorithm>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <deque>

#include "libretro.h"
#include "rewind.h"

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
    SYM(retro_get_memory_data);
    SYM(retro_get_memory_size);
    SYM(retro_serialize_size);
    SYM(retro_serialize);
    SYM(retro_unserialize);
    SYM(retro_load_game);
    SYM(retro_unload_game);
#undef SYM
} core;

std::string systemDirectory, saveDirectory, message;
retro_audio_buffer_status_callback_t statusCallback = nullptr;
double skipDebt = 0;     // for the even pattern of the percent frameskip
double busyMicros = 0;  // smoothed time one frame takes to emulate
bool stateTooBig = false;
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
std::deque<std::string> logLines;
std::vector<memsearch::Region> mapped;  // from the core's memory map
std::vector<memsearch::Freeze> freezes;
memsearch::Search finder;
RewindBuffer history;
int rewindInterval = 0;  // frames between snapshots, 0 = off
int sinceSnapshot = 0;
uint64_t frameNumber = 0;
struct Point {
    Frame picture;
    uint64_t frame;
};
std::deque<Point> points;  // one for each state in `history`, oldest first
std::vector<uint8_t> snapshot;

void remember(const char* line) {
    std::string text(line);
    while (!text.empty() && (text.back() == '\n' || text.back() == '\r')) text.pop_back();
    if (text.empty()) return;
    logLines.push_back(text);
    if (logLines.size() > 60) logLines.pop_front();
}

void logPrint(retro_log_level level, const char* fmt, ...) {
    va_list args;
    va_start(args, fmt);
    if (level >= RETRO_LOG_INFO) {
        va_list copy;
        va_copy(copy, args);
        char line[512];
        vsnprintf(line, sizeof(line), fmt, copy);
        va_end(copy);
        remember(line);
    }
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
struct Declared { std::string key, description, values; };
std::vector<Declared> declared;  // in the order the core listed them

void declareVariable(const char* key, const char* spec) {
    // remember what the player can choose; the core may list the same key again
    const char* split = strstr(spec, "; ");
    if (split) {
        Declared entry{key, std::string(spec, split), split + 2};
        bool known = false;
        for (auto& d : declared) if (d.key == entry.key) { d = entry; known = true; }
        if (!known) declared.push_back(entry);
    }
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
        case RETRO_ENVIRONMENT_SET_AUDIO_BUFFER_STATUS_CALLBACK:
            // the core wants to be told when we are running late, so it can skip drawing
            statusCallback = data ? static_cast<const retro_audio_buffer_status_callback*>(data)->callback : nullptr;
            return true;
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
            remember(message.c_str());
            return true;
        case RETRO_ENVIRONMENT_SET_MEMORY_MAPS: {
            const auto* map = static_cast<const retro_memory_map*>(data);
            mapped.clear();
            for (unsigned i = 0; i < map->num_descriptors; ++i) {
                const retro_memory_descriptor& d = map->descriptors[i];
                if ((d.flags & RETRO_MEMDESC_SYSTEM_RAM) && d.ptr && d.len)
                    mapped.push_back({static_cast<uint8_t*>(d.ptr) + d.offset, d.len});
            }
            return true;
        }
        case RETRO_ENVIRONMENT_GET_AUDIO_VIDEO_ENABLE:
            // Video and audio on. If unanswered, FBNeo assumes netplay while saving states
            // and switches hiscores off.
            *static_cast<int*>(data) = 1 | 2;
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
    LOAD(retro_get_memory_data)
    LOAD(retro_get_memory_size)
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
    logLines.clear();
    mapped.clear();
    freezes.clear();
    finder.clear();
    history.setBudget(0);
    points.clear();
    rewindInterval = 0;
    frameNumber = 0;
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
    freezes.clear();
    finder.clear();
    mapped.clear();  // these pointers die with the game
    history.clear();
    points.clear();
    snapshot.clear();
    snapshot.shrink_to_fit();
    core.retro_unload_game();  // FBNeo writes NVRAM and high scores here
    core.retro_deinit();
    closeCore();
}

bool loaded() { return gameLoaded; }

std::vector<memsearch::Region> memory();

namespace {
void applyFreezes() {
    if (freezes.empty()) return;
    const auto ram = memory();
    for (const auto& f : freezes) memsearch::write(ram, f.address, f.format, f.value);
}

void takeSnapshot() {
    if (snapshot.empty()) snapshot.resize(core.retro_serialize_size());  // costly, so only once
    if (snapshot.empty()) return;
    if (!core.retro_serialize(snapshot.data(), snapshot.size())) {
        snapshot.assign(core.retro_serialize_size(), 0);  // the size changed: try again later
        return;
    }
    history.push(snapshot);

    // the picture of this moment, at most 400 pixels wide or high to save memory
    Point point;
    point.frame = frameNumber;
    const int longest = std::max(current.width, current.height);
    const int step = longest > 400 ? (longest + 399) / 400 : 1;
    point.picture.width = current.width / step;
    point.picture.height = current.height / step;
    point.picture.pixels.reserve(static_cast<size_t>(point.picture.width) * point.picture.height);
    for (int y = 0; y < point.picture.height; ++y)
        for (int x = 0; x < point.picture.width; ++x)
            point.picture.pixels.push_back(current.pixels[y * step * current.width + x * step]);
    points.push_back(std::move(point));
    while (points.size() > history.states()) points.pop_front();  // follow what was dropped
}
}  // namespace

void runFrame() {
    if (!gameLoaded) return;
    samples.clear();
    applyFreezes();
    if (statusCallback) {
        // "late" when emulating a frame takes most of the time a frame lasts
        const double budget = 1e6 / (avInfo.timing.fps > 1 ? avInfo.timing.fps : 60.0);
        // "skip-percent": skip that share of frames, spread evenly (like PPSSPP's percent of FPS);
        // otherwise skip only when the game runs late
        const auto chosen = overrides.find("fbneo-skip-percent");
        const int percent = chosen == overrides.end() ? 0 : atoi(chosen->second.c_str());
        bool late = busyMicros > budget * 0.8;
        if (percent > 0) {
            skipDebt += percent > 90 ? 90 : percent;
            late = skipDebt >= 100;
            if (late) skipDebt -= 100;
        } else {
            skipDebt = 0;
        }
        statusCallback(true, 50, late);
    }
    const auto began = std::chrono::steady_clock::now();
    core.retro_run();
    const double took = std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - began).count();
    busyMicros = busyMicros * 0.9 + took * 0.1;
    ++frameNumber;
    if (rewindInterval && ++sinceSnapshot >= rewindInterval) {
        sinceSnapshot = 0;
        takeSnapshot();
    }
}

bool rewindTooBig() { return stateTooBig; }

void setRewind(size_t budget, int interval, size_t maxPoints) {
    stateTooBig = false;
    // heavy systems have huge states: copying one twice a second would slow the game down
    if (budget && gameLoaded && core.retro_serialize_size() > budget / 4) {
        stateTooBig = true;
        budget = 0;
    }
    history.setBudget(budget, maxPoints);
    while (points.size() > history.states()) points.pop_front();
    rewindInterval = budget && interval > 0 ? interval : 0;
    sinceSnapshot = 0;
}

void markNow() {
    if (!gameLoaded || !rewindInterval || (!points.empty() && points.back().frame == frameNumber))
        return;
    sinceSnapshot = 0;
    takeSnapshot();
}

size_t timelineSize() { return points.size(); }

const Frame* timelinePicture(size_t index) {
    return index < points.size() ? &points[index].picture : nullptr;
}

int framesBeforeEnd(size_t index) {
    return index < points.size() ? static_cast<int>(points.back().frame - points[index].frame) : 0;
}

bool rewindTo(size_t index) {
    if (!gameLoaded || index >= points.size()) return false;
    std::vector<uint8_t> state;
    while (points.size() > index + 1) {
        if (!history.pop(state)) return false;
        points.pop_back();
    }
    if (!history.newest(state) || !core.retro_unserialize(state.data(), state.size())) return false;
    current = points.back().picture;  // shown until the game draws again
    freshFrame = true;
    frameNumber = points.back().frame;
    sinceSnapshot = 0;
    samples.clear();
    return true;
}

std::string log() {
    std::string all;
    for (const auto& line : logLines) all += line + "\n";
    return all;
}

std::vector<memsearch::Region> memory() {
    if (!gameLoaded) return {};
    auto* data = static_cast<uint8_t*>(core.retro_get_memory_data(RETRO_MEMORY_SYSTEM_RAM));
    const size_t size = core.retro_get_memory_size(RETRO_MEMORY_SYSTEM_RAM);
    if (data && size) return {{data, size}};
    return mapped;
}

memsearch::Search& search() { return finder; }
void setFreezes(const std::vector<memsearch::Freeze>& values) { freezes = values; }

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

std::vector<std::string> optionList() {
    std::vector<std::string> flat;
    for (const auto& d : declared) {
        auto chosen = overrides.find(d.key);
        auto shown = variables.find(d.key);
        flat.push_back(d.key);
        flat.push_back(d.description);
        flat.push_back(d.values);
        flat.push_back(chosen != overrides.end() ? chosen->second : shown != variables.end() ? shown->second : "");
    }
    return flat;
}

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
