#include "dxbc_header.h"

namespace dxvk {
  
  DxbcHeader::DxbcHeader(DxbcReader& reader) {
    // FourCC at the start of the file, must be 'DXBC'
    DxbcTag fourcc = reader.readTag();
    
    if (fourcc != "DXBC")
      throw DxvkError("DxbcHeader::DxbcHeader: Invalid fourcc, expected 'DXBC'");
    
    // Stuff we don't actually need to store
    reader.skip(4 * sizeof(uint32_t)); // Check sum
    reader.skip(1 * sizeof(uint32_t)); // Constant 1
    const uint32_t size = reader.readu32();
    reader = reader.resize(size);

    const uint32_t chunkCount = reader.readu32();
    if (chunkCount > reader.remaining() / sizeof(uint32_t))
      throw DxvkError("DxbcHeader: Truncated chunk table");

    const size_t tableEnd = 32 + size_t(chunkCount) * sizeof(uint32_t);
    for (uint32_t i = 0; i < chunkCount; i++) {
      const uint32_t offset = reader.readu32();
      if (offset < tableEnd)
        throw DxvkError("DxbcHeader: Chunk overlaps header");
      m_chunkOffsets.push_back(offset);
    }
  }
  
  
  DxbcHeader::~DxbcHeader() {
    
  }
  
}