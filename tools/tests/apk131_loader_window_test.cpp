#include "loader/game_window.h"
#include <algorithm>
#include <cassert>
#include <fstream>
#include <iostream>
#include <iterator>
#include <vector>

static void synthetic(const game_profile::Profile& profile) {
    const auto sites = game_window::sites_for_build(profile.build_id);
    assert(sites.size() == 8);
    size_t size = 0;
    for (const auto& site : sites) size = std::max(size, size_t(site.offset) + 4);
    std::vector<uint8_t> image(size);
    for (const auto& site : sites) {
        const auto code = game_window::movz(site.reg, site.original);
        std::memcpy(image.data() + site.offset, &code, sizeof code);
    }
    assert(game_window::matches(sites, image.data(), image.size()));
    assert(!game_window::matches(sites, nullptr, image.size()));
    assert(!game_window::matches(sites, image.data(), image.size() - 1));
    const auto& other = &profile == &game_profile::kUs1601 ? game_profile::kJp1602 : game_profile::kUs1601;
    assert(!game_window::matches(game_window::sites_for_build(other.build_id), image.data(), image.size()));
    for (const auto& site : sites) {
        image[site.offset] ^= 1;
        assert(!game_window::matches(sites, image.data(), image.size()));
        image[site.offset] ^= 1;
    }
}

template<class T> static T read(const std::vector<uint8_t>& data, size_t at) {
    assert(at <= data.size() && data.size() - at >= sizeof(T));
    T result;
    std::memcpy(&result, data.data() + at, sizeof result);
    return result;
}
static void real_image(const char* path, const game_profile::Profile& profile) {
    std::ifstream stream(path, std::ios::binary);
    assert(stream);
    const std::vector<uint8_t> data((std::istreambuf_iterator<char>(stream)), {});
    const uint8_t* base = data.data();
    size_t size = data.size();
    if (data.size() > 64 && std::memcmp(base, "\x7f" "ELF", 4) == 0) {
        assert(data[4] == 2 && data[5] == 1);
        const auto phoff = read<uint64_t>(data, 32);
        const auto stride = read<uint16_t>(data, 54), count = read<uint16_t>(data, 56);
        bool found = false;
        for (unsigned i = 0; i < count; ++i) {
            const size_t at = size_t(phoff) + size_t(i) * stride;
            if (read<uint32_t>(data, at) != 1 || !(read<uint32_t>(data, at + 4) & 1)) continue;
            const auto offset = read<uint64_t>(data, at + 8), address = read<uint64_t>(data, at + 16);
            const auto bytes = read<uint64_t>(data, at + 32);
            assert(address == 0 && offset <= data.size() && bytes <= data.size() - offset);
            base = data.data() + size_t(offset);
            size = size_t(bytes);
            found = true;
            break;
        }
        assert(found);
    }
    assert(game_window::matches(game_window::sites_for_build(profile.build_id), base, size));
    std::cout << profile.id << " window instructions match: " << path << '\n';
}
int main(int argc, char** argv) {
    uint8_t unknown[32]{};
    assert(game_window::sites_for_build(unknown).empty());
    assert(game_window::sites_for_build(nullptr).empty());
    assert(!game_window::matches({}, unknown, sizeof unknown));
    synthetic(game_profile::kUs1601);
    synthetic(game_profile::kJp1602);
    if (argc == 3 && std::string(argv[1]) == "--jp") real_image(argv[2], game_profile::kJp1602);
    else {
        if (argc > 1) real_image(argv[1], game_profile::kUs1601);
        if (argc > 2) real_image(argv[2], game_profile::kJp1602);
    }
    std::cout << "Window profile guards passed. No game code executed.\n";
}
