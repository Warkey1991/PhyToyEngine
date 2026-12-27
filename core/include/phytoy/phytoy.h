#ifndef PHYTOY_PHYTOY_H
#define PHYTOY_PHYTOY_H

#include <stddef.h>
#include <stdint.h>

#if defined(_WIN32)
#  if defined(PHYTOY_CORE_BUILD)
#    define PTE_API __declspec(dllexport)
#  else
#    define PTE_API __declspec(dllimport)
#  endif
#elif defined(__GNUC__) || defined(__clang__)
#  define PTE_API __attribute__((visibility("default")))
#else
#  define PTE_API
#endif

#ifdef __cplusplus
extern "C" {
#endif

#define PTE_ABI_VERSION 2u

/* Production frame budget; invalid dimensions are rejected before allocation. */
#define PTE_MAX_IMAGE_DIMENSION 8192u
#define PTE_MAX_IMAGE_PIXELS 16777216u

typedef struct pte_engine pte_engine_t;
typedef struct AHardwareBuffer AHardwareBuffer;
typedef struct ANativeWindow ANativeWindow;

typedef enum pte_status {
    PTE_STATUS_OK = 0,
    PTE_STATUS_INVALID_ARGUMENT = 1,
    PTE_STATUS_IO_ERROR = 2,
    PTE_STATUS_PROFILE_ERROR = 3,
    PTE_STATUS_BUFFER_TOO_SMALL = 4,
    PTE_STATUS_INTERNAL_ERROR = 5,
    PTE_STATUS_UNSUPPORTED = 6
} pte_status_t;

typedef enum pte_pixel_format {
    PTE_PIXEL_FORMAT_SRGB_F32 = 1,
    PTE_PIXEL_FORMAT_YUV420_BT709_F32 = 2,
    PTE_PIXEL_FORMAT_RAW_BAYER_F32 = 3
} pte_pixel_format_t;

typedef enum pte_stage {
    PTE_STAGE_SCENE_LINEAR = 1,
    PTE_STAGE_TARGET_OPTICS = 2,
    PTE_STAGE_TARGET_SENSOR_DN = 3,
    PTE_STAGE_TARGET_ISP_LINEAR = 4,
    PTE_STAGE_OUTPUT_SRGB = 5
} pte_stage_t;

typedef enum pte_backend {
    PTE_BACKEND_CPU = 1,
    PTE_BACKEND_VULKAN = 2,
    PTE_BACKEND_AUTO = 3
} pte_backend_t;

typedef struct pte_const_plane_f32 {
    const float* data;
    uint32_t row_stride_floats;
} pte_const_plane_f32_t;

typedef struct pte_frame_f32 {
    uint32_t abi_version;
    pte_pixel_format_t format;
    uint32_t width;
    uint32_t height;
    /* sRGB: plane[0] is interleaved RGB. RAW: plane[0] is one channel.
       YUV420: plane[0] is Y and plane[1] is interleaved UV at half size. */
    pte_const_plane_f32_t plane[3];
    uint32_t yuv_full_range;
} pte_frame_f32_t;

typedef struct pte_output_f32 {
    float* data;
    /* Must cover (height - 1) * effective_stride + width * 3 floats.
       Zero row stride uses width * 3; row padding is never written. */
    size_t capacity_floats;
    uint32_t row_stride_floats;
} pte_output_f32_t;

typedef void (*pte_stage_callback_f32)(
    void* user_data,
    pte_stage_t stage,
    const float* data,
    uint32_t width,
    uint32_t height,
    uint32_t channels);

typedef struct pte_render_options {
    uint32_t abi_version;
    uint64_t seed;
    pte_stage_callback_f32 stage_callback;
    void* stage_user_data;
} pte_render_options_t;

/* String pointers are owned by the engine and remain valid until it is destroyed. */
typedef struct pte_engine_profile_info {
    uint32_t abi_version;
    const char* host_profile_id;
    const char* toy_profile_id;
    const char* toy_profile_version;
    const char* toy_profile_type;
    const char* toy_calibration_status;
    const char* toy_target_name;
    const char* toy_dataset_id;
    const char* toy_dataset_sha256;
} pte_engine_profile_info_t;

typedef struct pte_runtime_stats {
    uint32_t abi_version;
    uint64_t rendered_frames;
    uint64_t cpu_frames;
    uint64_t vulkan_frames;
    uint64_t vulkan_queue_submissions;
    uint64_t vulkan_resource_allocations;
    uint64_t vulkan_allocated_bytes;
    uint64_t ahardware_buffer_imports;
    uint64_t zero_copy_input_frames;
    uint64_t vulkan_presented_frames;
    uint64_t vulkan_swapchain_recreates;
    uint32_t vulkan_output_width;
    uint32_t vulkan_output_height;
} pte_runtime_stats_t;

typedef struct pte_ahardware_buffer_frame {
    uint32_t abi_version;
    AHardwareBuffer* buffer;
    /* Processing and output grid. A larger source is center-cropped and
       integrated in linear light before the optical and sensor stages. */
    uint32_t width;
    uint32_t height;
    /* Optional sync fence from AImageReader_acquire*ImageAsync. The caller retains
       ownership; the engine duplicates it before importing it into Vulkan. */
    int32_t acquire_fence_fd;
} pte_ahardware_buffer_frame_t;

PTE_API const char* pte_version_string(void);

/* C++ exceptions are contained by the C ABI. Error reporting uses a static
   fallback if allocating diagnostic text fails. This thread-local error is
   used before an engine exists, including create, and for mutex-acquisition
   failures where engine state cannot safely be accessed. */
PTE_API const char* pte_last_error(void);

PTE_API pte_status_t pte_engine_create(
    const char* host_profile_package_path,
    const char* toy_profile_package_path,
    pte_engine_t** out_engine);

PTE_API void pte_engine_destroy(pte_engine_t* engine);

/* Hot-swaps the active toy camera profile on an existing engine without recreating
   its Vulkan device/swapchain or Camera2 surfaces. Safe to call between frames. */
PTE_API pte_status_t pte_engine_set_toy_profile(
    pte_engine_t* engine,
    const char* toy_profile_package_path);

PTE_API uint32_t pte_backend_is_available(pte_backend_t backend);

/* Backend selection is sticky for subsequent renders. CPU is the default. */
PTE_API pte_status_t pte_engine_set_backend(pte_engine_t* engine, pte_backend_t backend);

PTE_API pte_status_t pte_engine_get_profile_info(
    pte_engine_t* engine,
    pte_engine_profile_info_t* out_info);

PTE_API pte_status_t pte_engine_get_runtime_stats(
    pte_engine_t* engine,
    pte_runtime_stats_t* out_stats);

/* Returns nonzero only when Android AHardwareBuffer Vulkan import and YCbCr
   conversion are available on the selected device. */
PTE_API uint32_t pte_engine_supports_ahardware_buffer_input(pte_engine_t* engine);

/* Returns the maximum per-frame pixel count that fits safely within the
   selected Vulkan device's maxStorageBufferRange and process address budget,
   or 0 when Vulkan is unavailable. */
PTE_API uint64_t pte_engine_max_vulkan_frame_pixels(pte_engine_t* engine);

/* Releases a cached Vulkan import. Call this from AImageReader's buffer-removed
   handling when the reader retires a buffer, or pass NULL to clear the cache. */
PTE_API pte_status_t pte_engine_forget_ahardware_buffer(
    pte_engine_t* engine,
    AHardwareBuffer* buffer);

/* Android-only GPU preview output. The caller owns window and must keep it valid
   until the engine is destroyed or another output window is installed. Rotation
   is clockwise and must be one of 0, 90, 180 or 270 degrees. */
PTE_API pte_status_t pte_engine_set_output_surface(
    pte_engine_t* engine,
    ANativeWindow* window,
    uint32_t rotation_degrees);

/* Android-only synchronous zero-copy input path. The host profile must describe
   encoded sRGB input; Camera2 YUV/private buffers are converted by Vulkan's
   sampler YCbCr conversion before host-profile normalization. */
PTE_API pte_status_t pte_engine_render_ahardware_buffer(
    pte_engine_t* engine,
    const pte_ahardware_buffer_frame_t* input,
    const pte_render_options_t* options,
    pte_output_f32_t* output);

/* Android preview path that executes the complete Vulkan graph and presents the
   final sRGB result to the configured GPU surface without CPU readback. GPU
   completion is synchronous; use a dedicated worker thread. */
PTE_API pte_status_t pte_engine_process_ahardware_buffer(
    pte_engine_t* engine,
    const pte_ahardware_buffer_frame_t* input,
    const pte_render_options_t* options);

PTE_API pte_status_t pte_engine_render(
    pte_engine_t* engine,
    const pte_frame_f32_t* input,
    const pte_render_options_t* options,
    pte_output_f32_t* output);

/* Thread-local snapshot, stable across renders on other threads. Valid until
   the next pte_engine_last_error call on the same thread. NULL returns pte_last_error. */
PTE_API const char* pte_engine_last_error(const pte_engine_t* engine);

#ifdef __cplusplus
}
#endif

#endif
