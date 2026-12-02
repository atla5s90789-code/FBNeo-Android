// Minimal libretro frontend, independent of Android so it can be tested on a PC.
#pragma once
#include <atomic>
#include <cstdint>
#include <map>
#include <string>
#include <vector>

#include "memsearch.h"

namespace host {

struct Frame {
    std::vector<uint16_t> pixels;  // RGB565, already rotated
    int width = 0;
    int height = 0;
};

// Only one core can be active at a time (libretro callbacks carry no context).
// Every function except setInput() must be called from the same thread.
bool load(const std::string& corePath, const std::string& romPath,
          const std::string& systemDir, const std::string& saveDir,
          const std::map<std::string, std::string>& options, std::string& error);
void unload();
bool loaded();
void runFrame();
void reset();

const Frame& frame();
bool takeNewFrame();                 // true once per freshly rendered frame
std::vector<int16_t>& audio();       // interleaved stereo produced by the last runFrame()
double fps();
double sampleRate();
float aspectRatio();                 // of the picture as displayed
std::string lastMessage();           // last on-screen message sent by the core

void setInput(uint16_t mask);        // bit n = RETRO_DEVICE_ID_JOYPAD_n
void setOption(const std::string& key, const std::string& value);
/** key, description, "a|b|c" and current value for every option the core declared. */
std::vector<std::string> optionList();

// Recent log lines and messages from the core, to explain why a game does not open.
std::string log();

// The emulated main RAM (empty if the core does not expose it for this system).
std::vector<memsearch::Region> memory();
memsearch::Search& search();
void setFreezes(const std::vector<memsearch::Freeze>& values);  // rewritten every frame

// Rewind timeline: every `interval` frames a point with a picture is stored, at most
// `maxPoints` of them and `budget` bytes of state data. budget 0 turns it off.
/** True when rewind was switched off because the game's state is too large. */
bool rewindTooBig();
void setRewind(size_t budget, int interval, size_t maxPoints);
void markNow();                            // adds a point for this very moment
size_t timelineSize();                     // point 0 is the oldest
const Frame* timelinePicture(size_t index);
int framesBeforeEnd(size_t index);         // how long before the newest point
bool rewindTo(size_t index);               // continues from there; later points are dropped

bool saveState(const std::string& path);
bool loadState(const std::string& path);

}  // namespace host
