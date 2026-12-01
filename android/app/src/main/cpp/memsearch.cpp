#include "memsearch.h"

#include <algorithm>

namespace memsearch {
namespace {

int width(Type type) { return type == U8 ? 1 : type == U16 ? 2 : 4; }
int alignment(Type type) { return type == U8 ? 1 : 2; }

// A value never spans two regions.
uint8_t* locate(const std::vector<Region>& memory, uint32_t address, int bytes) {
    size_t offset = address;
    for (const Region& region : memory) {
        if (offset < region.size)
            return offset + bytes <= region.size ? region.data + offset : nullptr;
        offset -= region.size;
    }
    return nullptr;
}

uint32_t load(const uint8_t* p, Type type) {
    auto word = [p](int at) { return static_cast<uint32_t>(p[at] | (p[at + 1] << 8)); };
    switch (type) {
        case U8: return p[0];
        case U16: return word(0);
        case U32: return word(0) | (word(2) << 16);
        default: return (word(0) << 16) | word(2);
    }
}

void save(uint8_t* p, Type type, uint32_t raw) {
    auto word = [p](int at, uint32_t v) {
        p[at] = v & 0xFF;
        p[at + 1] = (v >> 8) & 0xFF;
    };
    switch (type) {
        case U8: p[0] = raw & 0xFF; break;
        case U16: word(0, raw); break;
        case U32: word(0, raw); word(2, raw >> 16); break;
        default: word(0, raw >> 16); word(2, raw); break;
    }
}

// Raw bits to the number the player sees; false if they are not valid BCD.
bool decode(uint32_t raw, Format format, int64_t& value) {
    if (!format.bcd) {
        value = raw;
        return true;
    }
    int64_t result = 0, scale = 1;
    for (int i = 0; i < width(format.type) * 2; ++i, scale *= 10) {
        const uint32_t digit = (raw >> (i * 4)) & 0xF;
        if (digit > 9) return false;
        result += digit * scale;
    }
    value = result;
    return true;
}

bool encode(int64_t value, Format format, uint32_t& raw) {
    if (value < 0) return false;
    const int bytes = width(format.type);
    if (!format.bcd) {
        if (value > static_cast<int64_t>((1ULL << (bytes * 8)) - 1)) return false;
        raw = static_cast<uint32_t>(value);
        return true;
    }
    uint32_t result = 0;
    for (int i = 0; i < bytes * 2; ++i, value /= 10)
        result |= static_cast<uint32_t>(value % 10) << (i * 4);
    raw = result;
    return value == 0;  // false if there were more digits than fit
}

}  // namespace

size_t totalSize(const std::vector<Region>& memory) {
    size_t total = 0;
    for (const Region& region : memory) total += region.size;
    return total;
}

bool read(const std::vector<Region>& memory, uint32_t address, Format format, int64_t& value) {
    const uint8_t* p = locate(memory, address, width(format.type));
    return p && decode(load(p, format.type), format, value);
}

bool write(const std::vector<Region>& memory, uint32_t address, Format format, int64_t value) {
    uint8_t* p = locate(memory, address, width(format.type));
    uint32_t raw;
    if (!p || !encode(value, format, raw)) return false;
    save(p, format.type, raw);
    return true;
}

size_t Search::start(const std::vector<Region>& memory, Format format, const int64_t* value) {
    clear();
    format_ = format;
    active_ = true;
    const size_t total = std::min<size_t>(totalSize(memory), 16 * 1024 * 1024);
    for (size_t address = 0; address < total; address += alignment(format.type)) {
        const uint8_t* p = locate(memory, address, width(format.type));
        if (!p) continue;
        const uint32_t raw = load(p, format.type);
        int64_t seen;
        const bool valid = decode(raw, format, seen);
        if (value ? (valid && seen == *value) : valid)
            hits_.push_back({static_cast<uint32_t>(address), raw});
    }
    return hits_.size();
}

size_t Search::filter(const std::vector<Region>& memory, Compare compare, int64_t value) {
    size_t kept = 0;
    for (const Entry& entry : hits_) {
        const uint8_t* p = locate(memory, entry.address, width(format_.type));
        if (!p) continue;
        const uint32_t raw = load(p, format_.type);
        int64_t now, before;
        if (!decode(raw, format_, now) || !decode(entry.last, format_, before)) continue;
        bool keep = false;
        switch (compare) {
            case EQUAL: keep = now == value; break;
            case CHANGED: keep = now != before; break;
            case UNCHANGED: keep = now == before; break;
            case INCREASED: keep = now > before; break;
            case DECREASED: keep = now < before; break;
        }
        if (keep) hits_[kept++] = {entry.address, raw};
    }
    hits_.resize(kept);
    return kept;
}

std::vector<Hit> Search::results(const std::vector<Region>& memory, size_t limit) const {
    std::vector<Hit> out;
    for (const Entry& entry : hits_) {
        if (out.size() >= limit) break;
        int64_t now = -1, before = -1;
        read(memory, entry.address, format_, now);
        decode(entry.last, format_, before);
        out.push_back({entry.address, now, before});
    }
    return out;
}

void Search::clear() {
    hits_.clear();
    hits_.shrink_to_fit();
    active_ = false;
}

}  // namespace memsearch
