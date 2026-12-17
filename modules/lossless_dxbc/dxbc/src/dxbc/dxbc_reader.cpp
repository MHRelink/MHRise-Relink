#include <cstring>

#include "dxbc_reader.h"

namespace dxvk {
  
  DxbcTag DxbcReader::readTag() {
    DxbcTag tag;
    this->read(&tag, 4);
    return tag;
  }
  
  
  std::string DxbcReader::readString() {
    if (!remaining())
      throw DxvkError("DxbcReader::readString: Unexpected end of file");
    const char* start = m_data + m_pos;
    const auto* end = static_cast<const char*>(std::memchr(start, 0, remaining()));
    if (!end)
      throw DxvkError("DxbcReader::readString: Missing terminator");
    m_pos += end - start + 1;
    return std::string(start, end);
  }
  
  
  void DxbcReader::read(void* dst, size_t n) {
    if (n > remaining())
      throw DxvkError("DxbcReader::read: Unexpected end of file");
    if (n)
      std::memcpy(dst, m_data + m_pos, n);
    m_pos += n;
  }
  
  
  void DxbcReader::skip(size_t n) {
    if (n > remaining())
      throw DxvkError("DxbcReader::skip: Unexpected end of file");
    m_pos += n;
  }
  
  
  DxbcReader DxbcReader::clone(size_t pos) const {
    if (pos > m_size)
      throw DxvkError("DxbcReader::clone: Invalid offset");
    return DxbcReader(m_data + pos, m_size - pos);
  }
  
  
  DxbcReader DxbcReader::resize(size_t size) const {
    if (size < m_pos || size > m_size)
      throw DxvkError("DxbcReader::resize: Invalid size");
    return DxbcReader(m_data, size, m_pos);
  }
  
  
  void DxbcReader::store(std::ostream&& stream) const {
    stream.write(m_data, m_size);
  }
  
}