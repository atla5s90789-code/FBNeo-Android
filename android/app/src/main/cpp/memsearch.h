// Value search over the emulated RAM ("cheat finder"). No Android or libretro calls here.
#pragma once
#include <cstddef>
#include <cstdint>
#include <vector>

namespace memsearch {

struct Region {
    uint8_t* data;
    size_t size;
};

enum Type {
    U8 = 0,
    U16 = 1,        // 16 bit as the host reads it (right for FBNeo's 68000 words)
    U32 = 2,        // 32 bit little endian
    U32_68K = 3,    // 32 bit as two words, high word first (68000 games)
};

enum Compare { EQUAL = 0, CHANGED = 1, UNCHANGED = 2, INCREASED = 3, DECREASED = 4 };

struct Format {
    Type type = U8;
    bool bcd = false;  // each hex digit is one decimal digit, common for score and timers
};

struct Hit {
    uint32_t address;
    int64_t value;
    int64_t previous;
};

struct Freeze {
    uint32_t address;
    Format format;
    int64_t value;
};

// Addresses run through all regions one after another.
size_t totalSize(const std::vector<Region>& memory);
bool read(const std::vector<Region>& memory, uint32_t address, Format format, int64_t& value);
bool write(const std::vector<Region>& memory, uint32_t address, Format format, int64_t value);

class Search {
public:
    // value == nullptr: the number is unknown, remember everything. Returns the number of hits.
    size_t start(const std::vector<Region>& memory, Format format, const int64_t* value);
    // Keeps the hits that satisfy `compare` against the value seen at the previous step.
    size_t filter(const std::vector<Region>& memory, Compare compare, int64_t value);
    std::vector<Hit> results(const std::vector<Region>& memory, size_t limit) const;
    size_t count() const { return hits_.size(); }
    bool active() const { return active_; }
    Format format() const { return format_; }
    void clear();

private:
    struct Entry {
        uint32_t address;
        uint32_t last;  // raw bits at the previous step
    };
    std::vector<Entry> hits_;
    Format format_;
    bool active_ = false;
};

}  // namespace memsearch
