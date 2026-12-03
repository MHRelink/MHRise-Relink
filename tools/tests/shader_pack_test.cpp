// SPDX-License-Identifier: GPL-3.0-or-later
#include "nnsdk/nvn/shader_pack.h"
#include <cassert>
#include <iostream>
#include <sstream>
#include <string>

namespace pack = nvn::shader_pack;
static void u32(std::string& data, size_t at, uint32_t value) { std::memcpy(data.data() + at, &value, 4); }
static std::string sample() {
    std::string data(12 + 16 + pack::kControlBytes + 8192, '\0');
    u32(data, 0, 0x4b505352); u32(data, 4, 1); u32(data, 8, 1);
    u32(data, 12, 0x1234); u32(data, 20, 5); u32(data, 24, 8192);
    u32(data, 28, 0x98761234); u32(data, 28 + 0x714, 5);
    u32(data, 28 + 0x700, 8192); u32(data, 28 + 0x704, 8192);
    return data;
}
static bool valid(const std::string& data) {
    std::istringstream input(data, std::ios::binary);
    std::vector<pack::Shader> records{{}};
    const bool ok = pack::read(input, records);
    if (ok) assert(records.size() == 1 && records[0].stage == 5 && records[0].size == 8192 && records[0].offset == 28);
    else assert(records.empty());
    return ok;
}
int main() {
    const auto good = sample();
    assert(valid(good));
    for (auto [at, value] : {std::pair<size_t, uint32_t>{0, 0}, {4, 2}, {8, 0}, {8, 0xffffffff},
                            {12, 0}, {20, 6}, {24, 0}, {24, (16u << 20) + 1}, {28, 0},
                            {28 + 0x714, 1}, {28 + 0x700, 0}, {28 + 0x700, 8193},
                            {28 + 0x704, 8191}, {28 + 0x704, 8193}}) {
        auto broken = good;
        u32(broken, at, value);
        assert(!valid(broken));
    }
    assert(!valid(good.substr(0, good.size() - 1)));
    assert(!valid(good + "extra"));
    assert(!valid("RSPK"));
    auto no_constants = good;
    u32(no_constants, 28 + 0x704, 0);
    assert(valid(no_constants));
    std::cout << "Shader pack boundary tests passed\n";
}
