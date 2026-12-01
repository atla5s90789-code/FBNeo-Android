#include "rewind.h"

#include <cstring>

namespace {

void putNumber(std::vector<uint8_t>& out, size_t value) {
    while (value >= 0x80) {
        out.push_back(static_cast<uint8_t>(value | 0x80));
        value >>= 7;
    }
    out.push_back(static_cast<uint8_t>(value));
}

size_t takeNumber(const std::vector<uint8_t>& in, size_t& at) {
    size_t value = 0;
    for (int shift = 0; at < in.size(); shift += 7) {
        const uint8_t byte = in[at++];
        value |= static_cast<size_t>(byte & 0x7F) << shift;
        if (!(byte & 0x80)) break;
    }
    return value;
}

// Records of: <unchanged bytes> <changed count> <changed bytes XORed>
std::vector<uint8_t> difference(const std::vector<uint8_t>& a, const std::vector<uint8_t>& b) {
    std::vector<uint8_t> out;
    const size_t size = a.size();
    size_t at = 0;
    while (at < size) {
        const size_t same = at;
        // skip unchanged data eight bytes at a time
        while (at + 8 <= size && memcmp(&a[at], &b[at], 8) == 0) at += 8;
        while (at < size && a[at] == b[at]) ++at;
        if (at == size) break;
        const size_t first = at;
        // a changed run ends at four equal bytes in a row
        size_t equal = 0;
        while (at < size && equal < 4) {
            equal = a[at] == b[at] ? equal + 1 : 0;
            ++at;
        }
        at -= equal;
        putNumber(out, first - same);
        putNumber(out, at - first);
        for (size_t i = first; i < at; ++i) out.push_back(a[i] ^ b[i]);
    }
    out.shrink_to_fit();
    return out;
}

void applyDifference(std::vector<uint8_t>& state, const std::vector<uint8_t>& delta) {
    size_t in = 0, at = 0;
    while (in < delta.size()) {
        at += takeNumber(delta, in);
        const size_t count = takeNumber(delta, in);
        for (size_t i = 0; i < count && at < state.size() && in < delta.size(); ++i)
            state[at++] ^= delta[in++];
    }
}

}  // namespace

void RewindBuffer::setBudget(size_t bytes, size_t maxStates) {
    budget_ = bytes;
    maxStates_ = maxStates ? maxStates : 1;
    if (!budget_) clear();
    trim();
}

void RewindBuffer::push(const std::vector<uint8_t>& state) {
    if (!budget_) return;
    if (newest_.size() != state.size()) {
        clear();
    } else {
        deltas_.push_back(difference(newest_, state));
        used_ += deltas_.back().size() + sizeof(std::vector<uint8_t>);
        trim();
    }
    newest_ = state;
}

bool RewindBuffer::pop(std::vector<uint8_t>& state) {
    if (deltas_.empty()) return false;
    applyDifference(newest_, deltas_.back());
    used_ -= deltas_.back().size() + sizeof(std::vector<uint8_t>);
    deltas_.pop_back();
    state = newest_;
    return true;
}

bool RewindBuffer::newest(std::vector<uint8_t>& state) const {
    if (newest_.empty()) return false;
    state = newest_;
    return true;
}

void RewindBuffer::clear() {
    deltas_.clear();
    newest_.clear();
    used_ = 0;
}

void RewindBuffer::trim() {
    while (!deltas_.empty() && (used_ > budget_ || states() > maxStates_)) {
        used_ -= deltas_.front().size() + sizeof(std::vector<uint8_t>);
        deltas_.pop_front();
    }
}
