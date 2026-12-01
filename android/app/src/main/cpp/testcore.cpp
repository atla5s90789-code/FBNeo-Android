// A tiny fake core: lets the app and the frontend be tested without any ROM.
// It draws colour bars with a red marker in the top-left corner and a white
// square that follows the d-pad.
#include <cstdint>
#include <cstring>

#include "libretro.h"

#define API extern "C" __attribute__((visibility("default")))

namespace {
constexpr int W = 304, H = 224;
retro_environment_t env;
retro_video_refresh_t video;
retro_audio_sample_batch_t audioBatch;
retro_input_poll_t poll;
retro_input_state_t state;
uint16_t pixels[W * H];
struct { int x, y; uint32_t ticks; } game;
bool vertical = false;
}  // namespace

API unsigned retro_api_version() { return RETRO_API_VERSION; }
API void retro_set_environment(retro_environment_t cb) {
    env = cb;
    static const retro_variable vars[] = {{"test-speed", "Speed; 2|4"}, {nullptr, nullptr}};
    cb(RETRO_ENVIRONMENT_SET_VARIABLES, const_cast<retro_variable*>(vars));
}
API void retro_set_video_refresh(retro_video_refresh_t cb) { video = cb; }
API void retro_set_audio_sample(retro_audio_sample_t) {}
API void retro_set_audio_sample_batch(retro_audio_sample_batch_t cb) { audioBatch = cb; }
API void retro_set_input_poll(retro_input_poll_t cb) { poll = cb; }
API void retro_set_input_state(retro_input_state_t cb) { state = cb; }
API void retro_init() {}
API void retro_deinit() {}
API void retro_set_controller_port_device(unsigned, unsigned) {}
API void retro_reset() { game = {100, 100, 0}; }

API bool retro_load_game(const retro_game_info* info) {
    if (!info || !info->path || strstr(info->path, "broken")) return false;
    vertical = strstr(info->path, "vertical") != nullptr;
    retro_pixel_format format = RETRO_PIXEL_FORMAT_RGB565;
    env(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT, &format);
    unsigned turn = vertical ? 1 : 0;
    env(RETRO_ENVIRONMENT_SET_ROTATION, &turn);
    retro_reset();
    return true;
}
API void retro_unload_game() {}

API void retro_get_system_av_info(retro_system_av_info* info) {
    info->geometry = {W, H, W, H, vertical ? 3.0f / 4.0f : 4.0f / 3.0f};
    info->timing = {60.0, 48000.0};
}

API void retro_run() {
    poll();
    retro_variable speed{"test-speed", nullptr};
    const int step = env(RETRO_ENVIRONMENT_GET_VARIABLE, &speed) && speed.value[0] == '4' ? 4 : 2;
    const int16_t mask = state(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_MASK);
    if (mask & (1 << RETRO_DEVICE_ID_JOYPAD_LEFT)) game.x -= step;
    if (mask & (1 << RETRO_DEVICE_ID_JOYPAD_RIGHT)) game.x += step;
    if (mask & (1 << RETRO_DEVICE_ID_JOYPAD_UP)) game.y -= step;
    if (mask & (1 << RETRO_DEVICE_ID_JOYPAD_DOWN)) game.y += step;
    ++game.ticks;
    static const uint16_t bars[8] = {0xFFFF, 0xFFE0, 0x07FF, 0x07E0, 0xF81F, 0xF800, 0x001F, 0x2104};
    for (int y = 0; y < H; ++y)
        for (int x = 0; x < W; ++x) pixels[y * W + x] = bars[x * 8 / W] >> 1 & 0x7BEF;
    for (int y = 0; y < 16; ++y)
        for (int x = 0; x < 16; ++x) pixels[y * W + x] = 0xF800;
    for (int y = 0; y < 12; ++y)
        for (int x = 0; x < 12; ++x) {
            const int px = game.x + x, py = game.y + y;
            if (px >= 0 && px < W && py >= 0 && py < H) pixels[py * W + px] = 0xFFFF;
        }
    // a bar sweeping along the bottom, so movement is visible without any input
    for (int y = H - 24; y < H - 12; ++y)
        for (int x = 0; x < 40; ++x) pixels[y * W + (game.ticks * 3 + x) % W] = 0xFFE0;
    video(pixels, W, H, W * 2);
    static int16_t silence[800 * 2] = {};
    audioBatch(silence, 800);
}

API size_t retro_serialize_size() { return sizeof(game); }
API bool retro_serialize(void* data, size_t size) {
    if (size < sizeof(game)) return false;
    memcpy(data, &game, sizeof(game));
    return true;
}
API bool retro_unserialize(const void* data, size_t size) {
    if (size < sizeof(game)) return false;
    memcpy(&game, data, sizeof(game));
    return true;
}
