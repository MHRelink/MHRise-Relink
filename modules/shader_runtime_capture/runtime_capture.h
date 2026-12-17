// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "nnsdk/nvn/shader_pack.h"

#include <cstdint>
#include <string>
#include <vector>

namespace nvn::shader_runtime_capture {

struct Snapshot {
    int fd = -1;
    uint64_t size = 0;
    std::string source_id;
    std::vector<shader_pack::Shader> shaders;
};

// RSPJ v1 is a 12-byte header followed by length/payload/FNV-1a frames.
// A partial final frame is deliberately ignored; append() truncates that tail
// under an advisory file lock before writing another frame.
bool open_snapshot(const std::string& path, Snapshot& out);
void close_snapshot(Snapshot& snapshot);
// Copies into a bounded background queue; the live translation thread never
// waits for journal I/O. copy reads the live code from the game's memory pool.
bool enqueue(const std::string& data_dir, uint64_t print, uint32_t stage, const uint8_t* control,
             const uint8_t* code, uint32_t size, size_t (*copy)(void*, const void*, size_t));

}  // namespace nvn::shader_runtime_capture
