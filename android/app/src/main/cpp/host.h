// Minimal libretro frontend, independent of Android so it can be tested on a PC.
#pragma once
#include <atomic>
#include <cstdint>
#include <map>
#include <string>
#include <vector>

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

bool saveState(const std::string& path);
bool loadState(const std::string& path);

}  // namespace host
