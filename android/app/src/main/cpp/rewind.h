// Rewind history. Only the newest state is kept whole; every older one is stored as the
// difference to the one after it, which is tiny because little changes in a few frames.
#pragma once
#include <cstddef>
#include <cstdint>
#include <deque>
#include <vector>

class RewindBuffer {
public:
    // Older states are dropped beyond `bytes` of differences or `maxStates` states.
    void setBudget(size_t bytes, size_t maxStates = SIZE_MAX);
    void push(const std::vector<uint8_t>& state);
    bool pop(std::vector<uint8_t>& state);  // the state before the newest one
    void clear();
    bool newest(std::vector<uint8_t>& state) const;
    size_t steps() const { return deltas_.size(); }
    size_t states() const { return newest_.empty() ? 0 : deltas_.size() + 1; }
    size_t used() const { return used_; }

private:
    void trim();
    std::vector<uint8_t> newest_;
    std::deque<std::vector<uint8_t>> deltas_;
    size_t used_ = 0;
    size_t budget_ = 0;
    size_t maxStates_ = SIZE_MAX;
};
