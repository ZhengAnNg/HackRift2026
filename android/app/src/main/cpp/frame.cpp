#include "frame.h"

#include <cstring>
#include <limits>

namespace truthlens {
std::size_t rgba_size(int width, int height) {
    if (width <= 0 || height <= 0) {
        return 0;
    }

    const auto bytes = 4ull * width * height;
    return bytes <= std::numeric_limits<int>::max() ? static_cast<std::size_t>(bytes) : 0;
}

bool copy_visible_rgba(const std::uint8_t* source, std::size_t capacity,
                       int width, int height, int row_stride, int pixel_stride,
                       Bounds content, std::uint8_t* destination) {
    if (!source || !destination || !rgba_size(width, height) ||
        row_stride <= 0 || pixel_stride != 4) {
        return false;
    }

    const auto row_bytes = static_cast<std::size_t>(width) * pixel_stride;
    const auto required = static_cast<std::uint64_t>(height - 1) * row_stride + row_bytes;
    if (row_bytes > static_cast<std::size_t>(row_stride) || required > capacity) {
        return false;
    }

    if (content.left < 0 || content.top < 0 || content.right > width ||
        content.bottom > height || content.left >= content.right || content.top >= content.bottom) {
        return false;
    }

    bool visible = false;
    for (int y = content.top; !visible && y < content.bottom; ++y) {
        const auto* row = source + static_cast<std::size_t>(y) * row_stride;
        for (int x = content.left; !visible && x < content.right; ++x) {
            const auto* pixel = row + static_cast<std::size_t>(x) * pixel_stride;
            visible = pixel[0] != 0 || pixel[1] != 0 || pixel[2] != 0;
        }
    }
    if (!visible) {
        return false;
    }

    for (int y = 0; y < height; ++y) {
        const auto* row = source + static_cast<std::size_t>(y) * row_stride;
        std::memcpy(destination + static_cast<std::size_t>(y) * row_bytes, row, row_bytes);
    }
    return true;
}
}
