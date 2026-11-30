// PC test of the frontend against the fake core.
#include <cassert>
#include <cstdio>

#include "host.h"
#include "libretro.h"

static uint16_t at(int x, int y) {
    const auto& f = host::frame();
    return f.pixels[y * f.width + x];
}
static constexpr uint16_t RED = 0xF800, WHITE = 0xFFFF;

int main(int argc, char** argv) {
    assert(argc == 3);
    const std::string core = argv[1], dir = argv[2];
    std::string error;

    assert(!host::load(dir + "/missing.so", "game.zip", dir, dir, {}, error) && !error.empty());
    assert(!host::load(core, "broken.zip", dir, dir, {}, error) && !host::loaded());

    assert(host::load(core, "game.zip", dir, dir, {}, error));
    host::runFrame();
    assert(host::takeNewFrame() && !host::takeNewFrame());
    assert(host::frame().width == 304 && host::frame().height == 224);
    assert(at(0, 0) == RED && at(100 + 2, 100) == WHITE);  // default option: 2 px per frame
    assert(host::audio().size() == 1600 && host::fps() == 60.0 && host::sampleRate() == 48000.0);

    assert(host::saveState(dir + "/slot.state"));
    host::setInput(1 << RETRO_DEVICE_ID_JOYPAD_RIGHT);
    for (int i = 0; i < 10; ++i) host::runFrame();
    assert(at(100 + 22, 100) == WHITE && at(100 + 2, 100) != WHITE);

    host::setOption("test-speed", "4");
    host::runFrame();
    assert(at(100 + 26, 100) == WHITE);

    host::setInput(0);
    assert(host::loadState(dir + "/slot.state"));
    host::runFrame();
    assert(at(100 + 2, 100) == WHITE);
    assert(!host::loadState(dir + "/nothing.state"));
    assert(!host::saveState(dir + "/no/such/dir/slot.state"));
    host::unload();
    assert(!host::loaded());

    // vertical game: picture turned 90 degrees counter-clockwise, top-left goes bottom-left
    assert(host::load(core, "vertical.zip", dir, dir, {{"test-speed", "4"}}, error));
    host::runFrame();
    assert(host::frame().width == 224 && host::frame().height == 304);
    assert(at(0, 303) == RED && at(0, 0) != RED);
    assert(host::aspectRatio() < 1.0f);
    host::unload();

    puts("HOST TESTS PASSED");
}
