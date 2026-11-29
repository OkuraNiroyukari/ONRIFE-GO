
#include <cstddef>
#include <cstdint>

namespace std {
inline namespace __ndk1 {

__attribute__((visibility("default")))
size_t __hash_memory(const void* ptr, size_t len) noexcept {
    const uint8_t* p = static_cast<const uint8_t*>(ptr);
    size_t h = 1469598103934665603ULL;
    for (size_t i = 0; i < len; i++) {
        h ^= p[i];
        h *= 1099511628211ULL;
    }
    return h;
}

}
}
