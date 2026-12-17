#include "dxbc_chunk_shex.h"

namespace dxvk {
  
  DxbcShex::DxbcShex(DxbcReader reader) {
    // The shader version and type are stored in a 32-bit unit,
    // where the first byte contains the major and minor version
    // numbers, and the high word contains the program type.
    reader.skip(2);
    auto pType    = reader.readEnum<DxbcProgramType>();
    m_programInfo = DxbcProgramInfo(pType);
    
    // Read the actual shader code as an array of DWORDs.
    const uint32_t tokenCount = reader.readu32();
    if (tokenCount <= 2 || tokenCount - 2 > reader.remaining() / sizeof(uint32_t))
      throw DxvkError("DxbcShex: Invalid shader token count");
    const size_t codeLength = tokenCount - 2;
    m_code.resize(codeLength);
    reader.read(m_code.data(), codeLength * sizeof(uint32_t));
  }
  
  
  DxbcShex::~DxbcShex() {
    
  }
  
}
