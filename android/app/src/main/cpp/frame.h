#pragma once

#include <cstddef>
#include <cstdint>

namespace truthlens {
struct Bounds {
    int left;
    int top;
    int right;
    int bottom;
};

// Copies into a destination of rgba_size(width, height) bytes. False means invalid or blank.
bool copy_visible_rgba(const std::uint8_t* source, std::size_t capacity,
                       int width, int height, int row_stride, int pixel_stride,
                       Bounds content, std::uint8_t* destination);
std::size_t rgba_size(int width, int height);
}
