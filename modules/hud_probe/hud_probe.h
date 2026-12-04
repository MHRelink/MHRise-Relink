#pragma once
#include <algorithm>
#include <cstdint>
#include <cstdlib>
#include <string>

namespace nvn::hud_probe {

struct Range {
    uint32_t start = 0, count = 0;
    bool contains(uint64_t index) const { return index >= start && index - start < count; }
    bool operator==(const Range& other) const { return start == other.start && count == other.count; }
};

inline Range parse(const std::string& text, uint32_t max_start) {
    const char* input = text.c_str();
    while (*input == ' ' || *input == '\t') ++input;
    if (*input < '0' || *input > '9') return {};
    char* end;
    const unsigned long start = std::strtoul(input, &end, 10);
    while (*end == ' ' || *end == '\t') ++end;
    if (*end++ != ',' || start > max_start) return {};
    while (*end == ' ' || *end == '\t') ++end;
    if (*end < '0' || *end > '9') return {};
    const unsigned long count = std::strtoul(end, &end, 10);
    while (*end == ' ' || *end == '\t') ++end;
    if (*end || count > 60) return {};
    return {uint32_t(start), uint32_t(count)};
}

struct Settings { Range tail, absolute; };
template<class Values> Settings settings(const Values& values) {
    const auto get = [&](const char* name, uint32_t limit) {
        const auto it = values.find(name);
        return it == values.end() ? Range{} : parse(it->second, limit);
    };
    return {get("hud_probe_tail", 1995), get("hud_probe_hide", 1'000'000)};
}

class State {
    uint64_t draws_ = 0, previous_ = 0;
    Range active_;
public:
    bool skip_draw() { return active_.contains(draws_++); }
    uint64_t index() const { return draws_ ? draws_ - 1 : 0; }
    uint64_t previous() const { return previous_; }
    Range active() const { return active_; }
    void finish(Settings options) {
        previous_ = draws_;
        draws_ = 0;
        active_ = options.absolute;
        if (!active_.count && options.tail.count && previous_ > options.tail.start) {
            const uint64_t end = previous_ - options.tail.start;
            const uint64_t count = std::min<uint64_t>(end, options.tail.count);
            active_ = {uint32_t(std::min<uint64_t>(end - count, UINT32_MAX)), uint32_t(count)};
        }
    }
};

inline State state;
void end_frame(uint64_t frame);

}  // namespace nvn::hud_probe
