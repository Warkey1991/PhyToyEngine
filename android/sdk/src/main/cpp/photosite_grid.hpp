#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>

namespace phytoy_camera {
// The CPU engine takes encoded sRGB. Average in linear light, then re-encode
// once at the boundary. Keep the original 1:1 path free of transfer round trips.
template<class Sample>
void integrate_photosites(uint32_t sw, uint32_t sh, uint32_t w, uint32_t h,
                          Sample sample, float* dst) {
    const float pitch = std::min(float(sw) / w, float(sh) / h);
    const float ox = (sw - w * pitch) * 0.5F, oy = (sh - h * pitch) * 0.5F;
    for (uint32_t y = 0; y < h; ++y) {
        for (uint32_t x = 0; x < w; ++x) {
            if (sw == w && sh == h) {
                for (float v : sample(x, y)) *dst++ = v;
                continue;
            }
            const float left = std::max(0.F, ox + x * pitch);
            const float top = std::max(0.F, oy + y * pitch);
            std::array<float, 3> sum{};
            for (uint32_t j = uint32_t(top); j < sh && j < top + pitch; ++j) {
                const float dy = std::min(j + 1.F, top + pitch) - std::max(float(j), top);
                for (uint32_t i = uint32_t(left); i < sw && i < left + pitch; ++i) {
                    const float dx = std::min(i + 1.F, left + pitch) - std::max(float(i), left);
                    const auto rgb = sample(i, j);
                    for (int k = 0; k < 3; ++k) {
                        const float v = rgb[k];
                        sum[k] += dx * dy * (v <= 0.04045F ? v / 12.92F :
                            std::pow((v + 0.055F) / 1.055F, 2.4F));
                    }
                }
            }
            for (float v : sum) {
                v = std::clamp(v / (pitch * pitch), 0.F, 1.F);
                *dst++ = v <= 0.0031308F ? 12.92F * v : 1.055F * std::pow(v, 1.F / 2.4F) - 0.055F;
            }
        }
    }
}
} // namespace phytoy_camera
