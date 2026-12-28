#pragma once
#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>

namespace zf {
class Engine {
    struct Pack;
    std::shared_ptr<const Pack> data;

  public:
    explicit Engine(const std::string &gzPath);
    const std::string &language(int index) const;
    // One complete, mono 16-kHz signed PCM recording. Throws on invalid input.
    std::string transcribe(const int16_t *samples, size_t count, const std::string &language = "en",
                           int beam = 1) const;
};
} // namespace zf
