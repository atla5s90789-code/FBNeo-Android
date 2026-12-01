// PC test of the frontend against the fake core.
#include <cassert>
#include <cstdio>

#include "host.h"
#include "libretro.h"
#include "rewind.h"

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
    assert(error.find("broken") != std::string::npos && host::log().find("broken") != std::string::npos);
    assert(host::memory().empty());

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

    // ---- memory search ----
    using namespace memsearch;
    assert(host::load(core, "game.zip", dir, dir, {}, error));
    host::runFrame();
    auto ram = host::memory();
    assert(totalSize(ram) == 256);
    auto& search = host::search();
    assert(!search.active());

    // known value, then narrow down after it changes
    const int64_t three = 3;
    assert(search.start(ram, {U8, false}, &three) >= 1);
    host::setInput(1 << RETRO_DEVICE_ID_JOYPAD_Y);
    host::runFrame();
    host::setInput(0);
    host::runFrame();
    assert(search.filter(ram, EQUAL, 2) == 1);
    auto hits = search.results(ram, 10);
    assert(hits.size() == 1 && hits[0].address == 0 && hits[0].value == 2);

    // unknown value: decreased / unchanged
    search.start(ram, {U8, false}, nullptr);
    assert(search.count() == 256);
    host::setInput(1 << RETRO_DEVICE_ID_JOYPAD_Y);
    host::runFrame();
    host::setInput(0);
    host::runFrame();
    assert(search.filter(ram, DECREASED, 0) == 1 && search.results(ram, 1)[0].previous == 1);
    assert(search.filter(ram, UNCHANGED, 0) == 1 && search.filter(ram, INCREASED, 0) == 0);

    // a counter that goes up, 16 bit
    search.start(ram, {U16, false}, nullptr);
    host::runFrame();
    assert(search.filter(ram, INCREASED, 0) >= 1 && search.results(ram, 1)[0].address == 2);
    assert(search.filter(ram, CHANGED, 0) == 0);  // nothing ran since the last step

    // BCD and 68000 style 32 bit
    int64_t value = 0;
    assert(read(ram, 2, {U16, false}, value));
    const int64_t shown = value % 100;
    assert(read(ram, 4, {U8, true}, value) && value == shown);
    assert(read(ram, 8, {U32_68K, false}, value) && value == 0x0001A086);
    assert(write(ram, 8, {U32_68K, false}, 0x00ABCDEF) && ram[0].data[8] == 0xAB && ram[0].data[10] == 0xEF);
    assert(write(ram, 20, {U16, true}, 1234) && ram[0].data[20] == 0x34 && ram[0].data[21] == 0x12);

    // limits: too big, negative, outside RAM, not BCD
    assert(!write(ram, 0, {U8, false}, 256) && !write(ram, 0, {U8, true}, 100));
    assert(!write(ram, 0, {U8, false}, -1) && !write(ram, 255, {U16, false}, 1));
    assert(!read(ram, 1000, {U8, false}, value));
    assert(write(ram, 30, {U8, false}, 0xAB) && !read(ram, 30, {U8, true}, value));

    // values spread over two regions are addressed one after another, never across the edge
    uint8_t a[3] = {1, 2, 3}, b[3] = {4, 5, 6};
    std::vector<Region> two{{a, 3}, {b, 3}};
    assert(totalSize(two) == 6 && read(two, 3, {U8, false}, value) && value == 4);
    assert(!read(two, 2, {U16, false}, value));

    // freeze keeps the number, even though the game takes lives away
    host::setFreezes({{0, {U8, false}, 9}});
    host::setInput(1 << RETRO_DEVICE_ID_JOYPAD_Y);
    host::runFrame();
    host::setInput(0);
    host::runFrame();
    assert(read(ram, 0, {U8, false}, value) && value == 9);
    host::unload();
    assert(host::memory().empty() && !host::search().active());

    // ---- rewind buffer: every state comes back exactly ----
    {
        RewindBuffer buffer;
        std::vector<std::vector<uint8_t>> states;
        std::vector<uint8_t> state(100000, 0);
        buffer.setBudget(1024 * 1024);
        unsigned seed = 7;
        for (int step = 0; step < 50; ++step) {
            for (int i = 0; i < 40; ++i) {
                seed = seed * 1103515245 + 12345;
                state[seed % state.size()] ^= static_cast<uint8_t>(seed >> 16);
            }
            if (step % 10 == 0)
                for (size_t i = 5000; i < 5600; ++i) state[i] = static_cast<uint8_t>(step + i);
            state.front() = static_cast<uint8_t>(step);
            state.back() = static_cast<uint8_t>(step * 3);
            states.push_back(state);
            buffer.push(state);
        }
        assert(buffer.steps() == 49 && buffer.used() < 100000);  // far less than 50 full copies
        std::vector<uint8_t> out;
        for (int step = 48; step >= 0; --step) assert(buffer.pop(out) && out == states[step]);
        assert(!buffer.pop(out) && buffer.used() == 0);

        buffer.clear();
        buffer.setBudget(3000);  // old steps are dropped, the rest stay correct
        for (const auto& s : states) buffer.push(s);
        assert(buffer.used() <= 3000 && buffer.steps() > 0 && buffer.steps() < 49);
        for (int step = 48; buffer.pop(out); --step) assert(out == states[step]);

        buffer.push(std::vector<uint8_t>(10, 1));  // another size: history restarts
        assert(buffer.steps() == 0);
        buffer.setBudget(0);
        buffer.push(state);
        buffer.push(state);
        assert(buffer.steps() == 0);
    }

    // ---- rewind timeline through the frontend ----
    assert(host::load(core, "game.zip", dir, dir, {}, error));
    assert(!host::rewindTo(0) && host::timelineSize() == 0);
    host::setRewind(1024 * 1024, 5, 100);
    host::setInput(1 << RETRO_DEVICE_ID_JOYPAD_RIGHT);
    for (int i = 0; i < 52; ++i) host::runFrame();  // square moves 2 px each frame
    host::setInput(0);
    assert(host::timelineSize() == 10);
    host::markNow();
    host::markNow();  // the same moment is added only once
    assert(host::timelineSize() == 11 && host::framesBeforeEnd(10) == 0 && host::framesBeforeEnd(0) == 47);
    // every point has the picture of its own moment: frame 5, 10, ... 50, 52
    for (int i = 0; i < 11; ++i) {
        const host::Frame* p = host::timelinePicture(i);
        const int x = 100 + 2 * (i < 10 ? (i + 1) * 5 : 52);
        assert(p && p->width == 304 && p->pixels[100 * 304 + x] == WHITE && p->pixels[100 * 304 + x - 1] != WHITE);
    }
    assert(!host::timelinePicture(11) && !host::rewindTo(11));

    assert(host::rewindTo(10) && host::timelineSize() == 11);  // "now" changes nothing
    assert(host::rewindTo(5) && host::timelineSize() == 6);    // frame 30
    assert(host::takeNewFrame() && at(160, 100) == WHITE);
    host::runFrame();                                          // continues from there
    assert(at(160, 100) == WHITE && at(204, 100) != WHITE);
    assert(host::rewindTo(0) && host::timelineSize() == 1);
    host::runFrame();
    assert(at(110, 100) == WHITE);

    // limited number of points, pictures stay matched with their states
    host::setRewind(1024 * 1024, 5, 4);
    host::setInput(1 << RETRO_DEVICE_ID_JOYPAD_DOWN);
    for (int i = 0; i < 60; ++i) host::runFrame();
    assert(host::timelineSize() == 4 && host::framesBeforeEnd(0) == 15);
    const host::Frame oldest = *host::timelinePicture(0);
    host::setInput(0);
    assert(host::rewindTo(0));
    host::runFrame();
    for (int y = 96; y < 240 && y < 224; ++y)
        assert((host::frame().pixels[y * 304 + 110] == WHITE) == (oldest.pixels[y * 304 + 110] == WHITE));

    host::setRewind(0, 5, 100);
    for (int i = 0; i < 20; ++i) host::runFrame();
    assert(host::timelineSize() == 0 && !host::rewindTo(0));
    host::unload();

    puts("HOST TESTS PASSED");
}
