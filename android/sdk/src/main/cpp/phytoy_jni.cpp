#include "phytoy/phytoy.h"
#include "preview_cadence.hpp"
#include "photosite_grid.hpp"

#include <android/hardware_buffer.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <media/NdkImage.h>
#include <media/NdkImageReader.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdint>
#include <limits>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#include <unistd.h>

namespace {

constexpr const char* kLogTag = "PhyToyCamera2";
constexpr uint32_t kDefaultProcessingFrameRate = 15U;
constexpr uint32_t kMaximumProcessingFrameRate = 60U;

void log_error(const std::string& message) {
    __android_log_print(ANDROID_LOG_ERROR, kLogTag, "%s", message.c_str());
}

void log_info(const std::string& message) {
    __android_log_print(ANDROID_LOG_INFO, kLogTag, "%s", message.c_str());
}

void require_media(media_status_t status, const char* operation) {
    if (status != AMEDIA_OK) {
        throw std::runtime_error(std::string(operation) + " failed with media status " +
                                 std::to_string(status));
    }
}

void require_engine(pte_status_t status, pte_engine_t* engine, const char* operation) {
    if (status == PTE_STATUS_OK) return;
    const char* detail = engine == nullptr ? pte_last_error() : pte_engine_last_error(engine);
    throw std::runtime_error(std::string(operation) + " failed: " +
                             (detail == nullptr ? "unknown engine error" : detail));
}

class PendingImage {
public:
    PendingImage() = default;
    PendingImage(AImage* image, int fence_fd, uint64_t sequence, bool still_capture)
        : image_(image), fence_fd_(fence_fd), sequence_(sequence),
          still_capture_(still_capture) {}
    ~PendingImage() { reset(); }
    PendingImage(const PendingImage&) = delete;
    PendingImage& operator=(const PendingImage&) = delete;
    PendingImage(PendingImage&& other) noexcept { *this = std::move(other); }
    PendingImage& operator=(PendingImage&& other) noexcept {
        if (this != &other) {
            reset();
            image_ = std::exchange(other.image_, nullptr);
            fence_fd_ = std::exchange(other.fence_fd_, -1);
            sequence_ = other.sequence_;
            still_capture_ = other.still_capture_;
        }
        return *this;
    }

    [[nodiscard]] explicit operator bool() const noexcept { return image_ != nullptr; }
    [[nodiscard]] AImage* image() const noexcept { return image_; }
    [[nodiscard]] int fence_fd() const noexcept { return fence_fd_; }
    [[nodiscard]] uint64_t sequence() const noexcept { return sequence_; }
    [[nodiscard]] bool is_still_capture() const noexcept { return still_capture_; }

    void reset() noexcept {
        if (fence_fd_ >= 0) ::close(fence_fd_);
        if (image_ != nullptr) AImage_delete(image_);
        image_ = nullptr;
        fence_fd_ = -1;
        sequence_ = 0U;
        still_capture_ = false;
    }

private:
    AImage* image_{};
    int fence_fd_{-1};
    uint64_t sequence_{};
    bool still_capture_{};
};

class CameraSession {
public:
    CameraSession() = default;
    ~CameraSession() { close(); }
    CameraSession(const CameraSession&) = delete;
    CameraSession& operator=(const CameraSession&) = delete;

    void initialize(const std::string& host_profile, const std::string& toy_profile,
                    int32_t width, int32_t height,
                    int32_t still_width, int32_t still_height, int32_t max_images,
                    ANativeWindow* output_window, uint32_t output_rotation_degrees,
                    bool prefer_cpu_fallback, int32_t sensor_width, int32_t sensor_height) {
        output_window_ = output_window;
        output_rotation_degrees_ = output_rotation_degrees;
        const auto supported_dimensions = [](int32_t w, int32_t h) {
            return w > 0 && h > 0 && w <= 8192 && h <= 8192 &&
                static_cast<uint64_t>(w) * static_cast<uint64_t>(h) <= 16'777'216ULL;
        };
        if (!supported_dimensions(width, height) ||
            !supported_dimensions(still_width, still_height) ||
            max_images < 3 || max_images > 16) {
            throw std::invalid_argument(
                "Camera2 dimensions must fit 8192-side / 16MP; maxImages must be in 3..16");
        }
        if (sensor_width || sensor_height) {
            if (!supported_dimensions(sensor_width, sensor_height) ||
                sensor_width > std::min(width, still_width) || sensor_height > std::min(height, still_height))
                throw std::invalid_argument("Sensor grid exceeds camera input");
            grid_width_ = static_cast<uint32_t>(sensor_width);
            grid_height_ = static_cast<uint32_t>(sensor_height);
            log_info("Virtual sensor grid " + std::to_string(grid_width_) + "x" + std::to_string(grid_height_));
        }
        width_ = static_cast<uint32_t>(width);
        height_ = static_cast<uint32_t>(height);
        still_width_ = static_cast<uint32_t>(still_width);
        still_height_ = static_cast<uint32_t>(still_height);
        if (output_window == nullptr) {
            throw std::invalid_argument("processed preview output Surface is required");
        }

        require_engine(
            pte_engine_create(host_profile.c_str(), toy_profile.c_str(), &engine_),
            engine_, "pte_engine_create");

        bool vulkan_ready = false;
        if (!prefer_cpu_fallback) {
            try {
                require_engine(
                    pte_engine_set_backend(engine_, PTE_BACKEND_VULKAN),
                    engine_, "pte_engine_set_backend(Vulkan)");
                require_engine(
                    pte_engine_set_output_surface(
                        engine_, output_window_, output_rotation_degrees),
                    engine_, "pte_engine_set_output_surface(Vulkan swapchain)");
                if (pte_engine_supports_ahardware_buffer_input(engine_) == 0U) {
                    throw std::runtime_error(
                        "selected Vulkan device cannot import Camera2 AHardwareBuffer input");
                }
                const uint64_t max_vk_pixels = pte_engine_max_vulkan_frame_pixels(engine_);
                const uint64_t preview_pixels = grid_width_
                    ? static_cast<uint64_t>(grid_width_) * grid_height_
                    : static_cast<uint64_t>(width_) * height_;
                const uint64_t still_pixels = grid_width_
                    ? static_cast<uint64_t>(grid_width_) * grid_height_
                    : static_cast<uint64_t>(still_width_) * still_height_;
                if (max_vk_pixels > 0U && preview_pixels <= max_vk_pixels &&
                    still_pixels > max_vk_pixels) {
                    throw std::invalid_argument(
                        "Vulkan still capture dimensions exceed device maxStorageBufferRange");
                }
                if (max_vk_pixels > 0U && preview_pixels > max_vk_pixels) {
                    throw std::runtime_error(
                        "Vulkan preview dimensions exceed device maxStorageBufferRange");
                }
                require_media(
                    AImageReader_newWithUsage(
                        width, height, AIMAGE_FORMAT_PRIVATE,
                        AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE, max_images, &reader_),
                    "AImageReader_newWithUsage(PRIVATE/GPU_SAMPLED_IMAGE)");
                require_media(AImageReader_getWindow(reader_, &window_), "AImageReader_getWindow");
                require_media(
                    AImageReader_newWithUsage(
                        still_width, still_height, AIMAGE_FORMAT_PRIVATE,
                        AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE, 2, &still_reader_),
                    "AImageReader_newWithUsage(still PRIVATE/GPU_SAMPLED_IMAGE)");
                require_media(
                    AImageReader_getWindow(still_reader_, &still_window_),
                    "AImageReader_getWindow(still)");
                vulkan_ready = true;
            } catch (const std::invalid_argument&) {
                // Propagate still-size over-limit directly so the caller can step down
                // to a smaller PRIVATE still resolution while staying on hardware Vulkan.
                throw;
            } catch (const std::exception& vulkan_error) {
                log_info(std::string("Vulkan AHB path unavailable (") + vulkan_error.what() +
                         "); falling back to CPU YUV_420_888 pipeline");
                if (reader_ != nullptr) {
                    AImageReader_delete(reader_);
                    reader_ = nullptr;
                    window_ = nullptr;
                }
                if (still_reader_ != nullptr) {
                    AImageReader_delete(still_reader_);
                    still_reader_ = nullptr;
                    still_window_ = nullptr;
                }
            }
        }

        if (!vulkan_ready) {
            // A failed PRIVATE setup may still own a Vulkan swapchain. Release
            // its producer before the CPU tries to lock the same native window.
            if (!prefer_cpu_fallback) {
                pte_engine_destroy(engine_);
                engine_ = nullptr;
                require_engine(pte_engine_create(host_profile.c_str(), toy_profile.c_str(), &engine_),
                               engine_, "pte_engine_create(CPU fallback)");
            }
            use_cpu_fallback_ = true;
            require_engine(
                pte_engine_set_backend(engine_, PTE_BACKEND_CPU),
                engine_, "pte_engine_set_backend(CPU fallback)");
            require_media(
                AImageReader_new(width, height, AIMAGE_FORMAT_YUV_420_888, max_images, &reader_),
                "AImageReader_new(YUV_420_888)");
            require_media(AImageReader_getWindow(reader_, &window_), "AImageReader_getWindow");
            require_media(
                AImageReader_new(still_width, still_height, AIMAGE_FORMAT_YUV_420_888, 2, &still_reader_),
                "AImageReader_new(still YUV_420_888)");
            require_media(
                AImageReader_getWindow(still_reader_, &still_window_),
                "AImageReader_getWindow(still)");
        }

        worker_ = std::thread(&CameraSession::worker_loop, this);

        AImageReader_ImageListener image_listener{};
        image_listener.context = this;
        image_listener.onImageAvailable = &CameraSession::on_image_available;
        require_media(AImageReader_setImageListener(reader_, &image_listener),
                      "AImageReader_setImageListener");
        require_media(AImageReader_setImageListener(still_reader_, &image_listener),
                      "AImageReader_setImageListener(still)");

        if (!use_cpu_fallback_) {
            AImageReader_BufferRemovedListener removed_listener{};
            removed_listener.context = this;
            removed_listener.onBufferRemoved = &CameraSession::on_buffer_removed;
            require_media(AImageReader_setBufferRemovedListener(reader_, &removed_listener),
                          "AImageReader_setBufferRemovedListener");
            require_media(
                AImageReader_setBufferRemovedListener(still_reader_, &removed_listener),
                "AImageReader_setBufferRemovedListener(still)");
        }

        log_info(std::string("Camera2 ") + (use_cpu_fallback_ ? "CPU YUV_420_888 fallback" : "PRIVATE Vulkan") +
                 " session ready: " + std::to_string(width_) + "x" +
                 std::to_string(height_) + " preview + " +
                 std::to_string(still_width_) + "x" + std::to_string(still_height_) +
                 " still rotation=" + std::to_string(output_rotation_degrees) +
                 " thermal_cadence=" + std::to_string(target_processing_fps_.load()) + "fps " +
                 pte_version_string());
    }

    [[nodiscard]] bool is_cpu_fallback() const noexcept { return use_cpu_fallback_; }

    jobject input_surface(JNIEnv* environment) const {
        if (window_ == nullptr) return nullptr;
        return ANativeWindow_toSurface(environment, window_);
    }

    jobject still_capture_surface(JNIEnv* environment) const {
        if (still_window_ == nullptr) return nullptr;
        return ANativeWindow_toSurface(environment, still_window_);
    }

    void set_processing_frame_rate(int32_t frames_per_second) {
        if (frames_per_second < 0 ||
            frames_per_second > static_cast<int32_t>(kMaximumProcessingFrameRate)) {
            throw std::invalid_argument("processing frame-rate limit must be in 0..60");
        }
        target_processing_fps_.store(static_cast<uint32_t>(frames_per_second));
        {
            std::lock_guard lock(queue_mutex_);
            preview_cadence_.reset();
            if (frames_per_second == 0 && pending_image_ &&
                !pending_image_.is_still_capture()) {
                ++throttled_frames_;
                pending_image_.reset();
            }
        }
        queue_ready_.notify_one();
        log_info("Camera2 Vulkan processing target changed to " +
                 std::to_string(frames_per_second) + " fps");
    }

    void set_toy_profile(const std::string& toy_profile_path) {
        // Track in-flight hot-swaps via callback_mutex_ so close() cannot proceed
        // past its drain barrier to join worker_ or destroy engine_ while we run.
        // Because close() sets closing_ under callback_mutex_ before draining,
        // the check below is strictly ordered against close().
        CallbackGuard callback(*this);
        if (closing_.load() || engine_ == nullptr) {
            throw std::runtime_error("camera session is closing");
        }
        // Core pte_engine_set_toy_profile loads the package outside engine->mutex
        // and swaps engine->toy atomically under engine->mutex, so we avoid holding
        // render_mutex_ during file I/O while CallbackGuard keeps engine_ alive.
        require_engine(
            pte_engine_set_toy_profile(engine_, toy_profile_path.c_str()),
            engine_, "pte_engine_set_toy_profile");
        log_info("Hot-swapped toy profile: " + toy_profile_path);
    }

    std::vector<jlong> snapshot() const {
        const auto [p50_latency_us, p95_latency_us] = latency_percentiles();
        return {
            static_cast<jlong>(received_frames_.load()),
            static_cast<jlong>(rendered_frames_.load()),
            static_cast<jlong>(dropped_frames_.load()),
            static_cast<jlong>(error_frames_.load()),
            static_cast<jlong>(last_latency_us_.load()),
            static_cast<jlong>(maximum_latency_us_.load()),
            static_cast<jlong>(queue_submissions_.load()),
            static_cast<jlong>(hardware_buffer_imports_.load()),
            static_cast<jlong>(zero_copy_frames_.load()),
            static_cast<jlong>(resource_allocations_.load()),
            static_cast<jlong>(allocated_bytes_.load()),
            static_cast<jlong>(p50_latency_us),
            static_cast<jlong>(p95_latency_us),
            static_cast<jlong>(input_image_format_.load()),
            static_cast<jlong>(input_buffer_format_.load()),
            static_cast<jlong>(input_buffer_usage_.load()),
            static_cast<jlong>(throttled_frames_.load()),
            static_cast<jlong>(target_processing_fps_.load()),
            static_cast<jlong>(presented_frames_.load()),
            static_cast<jlong>(swapchain_recreates_.load()),
            static_cast<jlong>(output_width_.load()),
            static_cast<jlong>(output_height_.load()),
        };
    }

    std::string last_error() const {
        std::lock_guard lock(error_mutex_);
        return last_error_;
    }

    std::vector<uint32_t> capture_next_frame(int32_t timeout_millis) {
        const uint64_t request_id = begin_capture(false);
        return await_capture(request_id, timeout_millis);
    }

    uint64_t begin_still_capture(bool capture_original = false) {
        return begin_capture(true, capture_original);
    }

    std::vector<uint32_t> consume_original_pixels() {
        std::lock_guard lock(capture_mutex_);
        return std::move(captured_original_pixels_);
    }

    std::vector<uint32_t> await_capture(
        uint64_t request_id, int32_t timeout_millis) {
        if (timeout_millis < 250 || timeout_millis > 15'000) {
            throw std::invalid_argument("capture timeout must be in 250..15000 ms");
        }
        std::unique_lock lock(capture_mutex_);
        if (capture_active_id_ != request_id) {
            throw std::runtime_error("capture request is no longer active");
        }

        const bool completed = capture_finished_.wait_for(
            lock, std::chrono::milliseconds(timeout_millis), [this, request_id] {
                return closing_.load() ||
                    (!capture_pending_ && capture_active_id_ == request_id);
            });
        if (!completed) {
            if (capture_active_id_ == request_id) capture_pending_ = false;
            throw std::runtime_error("timed out waiting for a processed camera frame");
        }
        if (closing_.load()) {
            throw std::runtime_error("camera session closed during capture");
        }
        if (!capture_failure_.empty()) {
            throw std::runtime_error(capture_failure_);
        }
        const size_t expected_pixels = grid_width_ ? static_cast<size_t>(grid_width_) * grid_height_
            : capture_requires_still_
            ? static_cast<size_t>(still_width_) * still_height_
            : static_cast<size_t>(width_) * height_;
        if (captured_pixels_.size() != expected_pixels) {
            throw std::runtime_error("processed capture returned an unexpected pixel count");
        }
        return std::move(captured_pixels_);
    }

    void cancel_capture() noexcept {
        {
            std::lock_guard lock(capture_mutex_);
            if (!capture_pending_) return;
            capture_pending_ = false;
            capture_failure_ = "still capture was cancelled";
        }
        capture_finished_.notify_all();
    }

    void close() noexcept {
        bool expected = false;
        if (!closed_.compare_exchange_strong(expected, true)) return;
        closing_.store(true);
        {
            std::lock_guard lock(capture_mutex_);
            capture_pending_ = false;
            capture_failure_ = "camera session closed during capture";
        }
        capture_finished_.notify_all();

        if (reader_ != nullptr) {
            AImageReader_setImageListener(reader_, nullptr);
            AImageReader_setBufferRemovedListener(reader_, nullptr);
        }
        if (still_reader_ != nullptr) {
            AImageReader_setImageListener(still_reader_, nullptr);
            AImageReader_setBufferRemovedListener(still_reader_, nullptr);
        }
        {
            std::unique_lock lock(callback_mutex_);
            closing_.store(true);
            callback_finished_.wait(lock, [this] { return callbacks_in_flight_ == 0U; });
        }
        {
            std::lock_guard lock(queue_mutex_);
            worker_stopping_ = true;
            if (pending_image_) {
                ++dropped_frames_;
                pending_image_.reset();
            }
        }
        queue_ready_.notify_all();
        if (worker_.joinable()) worker_.join();

        if (reader_ != nullptr) {
            AImageReader_delete(reader_);
            reader_ = nullptr;
            window_ = nullptr;
        }
        if (still_reader_ != nullptr) {
            AImageReader_delete(still_reader_);
            still_reader_ = nullptr;
            still_window_ = nullptr;
        }
        if (engine_ != nullptr) {
            pte_engine_forget_ahardware_buffer(engine_, nullptr);
            pte_engine_destroy(engine_);
            engine_ = nullptr;
        }
        if (output_window_ != nullptr) {
            ANativeWindow_release(output_window_);
            output_window_ = nullptr;
        }
    }

private:
    uint64_t begin_capture(bool require_still_surface, bool capture_original = false) {
        if (target_processing_fps_.load() == 0U) {
            throw std::runtime_error(
                "capture is unavailable while thermal processing is paused");
        }
        std::lock_guard lock(capture_mutex_);
        if (capture_pending_) {
            throw std::runtime_error("another still capture is already pending");
        }
        const uint64_t request_id = ++capture_request_sequence_;
        capture_active_id_ = request_id;
        capture_pending_ = true;
        capture_claimed_ = false;
        capture_requires_still_ = require_still_surface;
        capture_original_ = capture_original;
        captured_pixels_.clear();
        captured_original_pixels_.clear();
        capture_failure_.clear();
        return request_id;
    }

    class CallbackGuard {
    public:
        explicit CallbackGuard(CameraSession& owner) : owner_(owner) {
            std::lock_guard lock(owner_.callback_mutex_);
            ++owner_.callbacks_in_flight_;
        }
        ~CallbackGuard() {
            std::lock_guard lock(owner_.callback_mutex_);
            --owner_.callbacks_in_flight_;
            owner_.callback_finished_.notify_all();
        }

    private:
        CameraSession& owner_;
    };

    static void on_image_available(void* context, AImageReader* reader) {
        auto& session = *static_cast<CameraSession*>(context);
        CallbackGuard callback(session);
        if (!session.closing_.load()) session.enqueue_latest_image(reader);
    }

    static void on_buffer_removed(void* context, AImageReader*, AHardwareBuffer* buffer) {
        auto& session = *static_cast<CameraSession*>(context);
        CallbackGuard callback(session);
        if (session.closing_.load() || session.engine_ == nullptr) return;
        std::lock_guard render_lock(session.render_mutex_);
        const pte_status_t status =
            pte_engine_forget_ahardware_buffer(session.engine_, buffer);
        if (status != PTE_STATUS_OK) {
            session.record_error(pte_engine_last_error(session.engine_));
        }
        session.refresh_engine_stats();
    }

    void enqueue_latest_image(AImageReader* reader) noexcept {
        const bool still_capture = reader == still_reader_;
        AImage* image = nullptr;
        int acquire_fence_fd = -1;
        media_status_t acquired = use_cpu_fallback_
            ? AImageReader_acquireLatestImage(reader, &image)
            : AImageReader_acquireLatestImageAsync(reader, &image, &acquire_fence_fd);
        if (!use_cpu_fallback_ && acquired == AMEDIA_ERROR_UNSUPPORTED) {
            acquire_fence_fd = -1;
            acquired = AImageReader_acquireLatestImage(reader, &image);
        }
        if (acquired == AMEDIA_IMGREADER_NO_BUFFER_AVAILABLE) return;
        if (acquired != AMEDIA_OK || image == nullptr) {
            ++error_frames_;
            record_error("AImageReader_acquireLatestImageAsync failed: " +
                         std::to_string(acquired));
            if (acquire_fence_fd >= 0) ::close(acquire_fence_fd);
            return;
        }

        const uint64_t sequence = ++received_frames_;
        PendingImage incoming(image, acquire_fence_fd, sequence, still_capture);
        {
            std::lock_guard lock(queue_mutex_);
            if (worker_stopping_) {
                ++dropped_frames_;
                return;
            }
            if (still_capture) {
                std::lock_guard capture_lock(capture_mutex_);
                if (!capture_pending_ || !capture_requires_still_) {
                    ++dropped_frames_;
                    return;
                }
            } else {
                const uint32_t target_fps = target_processing_fps_.load();
                if (target_fps == 0U) {
                    ++throttled_frames_;
                    return;
                }
                {
                    std::lock_guard capture_lock(capture_mutex_);
                    if (capture_pending_ && capture_requires_still_) {
                        // Do not enqueue fresh preview frames while awaiting a still capture;
                        // otherwise a slow CPU fallback device can stall the worker for seconds
                        // behind a preview render and time out the still shot.
                        ++throttled_frames_;
                        return;
                    }
                }
            }
            if (pending_image_) {
                if (!still_capture && pending_image_.is_still_capture()) {
                    ++dropped_frames_;
                    return;
                }
                // Until the worker's deadline, keep the freshest preview input.
                // Throttling callbacks used to retain a frame up to one whole
                // processing interval older during a pan.
                if (!still_capture && preview_cadence_waiting_) ++throttled_frames_;
                else ++dropped_frames_;
            }
            pending_image_ = std::move(incoming);
        }
        queue_ready_.notify_one();
    }

    void worker_loop() noexcept {
        for (;;) {
            PendingImage image;
            {
                std::unique_lock lock(queue_mutex_);
                queue_ready_.wait(lock, [this] {
                    return worker_stopping_ || static_cast<bool>(pending_image_);
                });
                if (worker_stopping_) return;
                if (!pending_image_.is_still_capture()) {
                    {
                        std::lock_guard capture_lock(capture_mutex_);
                        if (capture_pending_ && capture_requires_still_) {
                            ++throttled_frames_;
                            pending_image_.reset();
                            continue;
                        }
                    }
                    const uint32_t fps = target_processing_fps_.load();
                    if (fps == 0U) {
                        ++throttled_frames_;
                        pending_image_.reset();
                        continue;
                    }
                    const auto now = std::chrono::steady_clock::now();
                    const auto deadline = preview_cadence_.deadline(now, fps);
                    if (deadline > now) {
                        preview_cadence_waiting_ = true;
                        queue_ready_.wait_until(lock, deadline);
                        preview_cadence_waiting_ = false;
                        continue;
                    }
                    preview_cadence_.begin(now);
                }
                image = std::move(pending_image_);
            }
            process_image(image);
        }
    }

    uint64_t claim_capture_request(bool still_capture) {
        std::lock_guard lock(capture_mutex_);
        if (!capture_pending_ || capture_claimed_) return 0U;
        if (capture_requires_still_ && !still_capture) return 0U;
        capture_claimed_ = true;
        return capture_active_id_;
    }

    void complete_capture(uint64_t request_id, std::vector<uint32_t> pixels,
                          std::vector<uint32_t> original_pixels = {}) {
        {
            std::lock_guard lock(capture_mutex_);
            if (!capture_pending_) return;
            const size_t preview_pixels = grid_width_
                ? static_cast<size_t>(grid_width_) * grid_height_
                : static_cast<size_t>(width_) * height_;
            const bool accept_for_rescue = !capture_requires_still_ && pixels.size() == preview_pixels;
            if (capture_active_id_ != request_id && !accept_for_rescue) return;
            if (capture_requires_still_) {
                hold_until_ = std::chrono::steady_clock::now() + std::chrono::milliseconds(185);
            }
            captured_pixels_ = std::move(pixels);
            captured_original_pixels_ = std::move(original_pixels);
            capture_failure_.clear();
            capture_pending_ = false;
        }
        capture_finished_.notify_all();
    }

    static float srgb_encode_channel(float linear) noexcept {
        const float v = std::max(linear, 0.0F);
        return v <= 0.0031308F ? v * 12.92F : 1.055F * std::pow(v, 1.0F / 2.4F) - 0.055F;
    }

    static void capture_scene_linear_callback(
        void* user_data, pte_stage_t stage, const float* data,
        uint32_t width, uint32_t height, uint32_t channels) {
        if (stage != PTE_STAGE_SCENE_LINEAR || channels != 3U || data == nullptr || user_data == nullptr) return;
        auto* out = static_cast<std::vector<uint32_t>*>(user_data);
        const size_t pixels = static_cast<size_t>(width) * height;
        out->resize(pixels);
        for (size_t i = 0U; i < pixels; ++i) {
            const float r2020 = data[i * 3U];
            const float g2020 = data[i * 3U + 1U];
            const float b2020 = data[i * 3U + 2U];
            const float lr = 1.66024000F * r2020 - 0.58754781F * g2020 - 0.07284033F * b2020;
            const float lg = -0.12455047F * r2020 + 1.13292614F * g2020 - 0.00834956F * b2020;
            const float lb = -0.01815076F * r2020 - 0.10060300F * g2020 + 1.11899818F * b2020;
            const uint32_t r = static_cast<uint32_t>(std::lround(std::clamp(srgb_encode_channel(lr), 0.0F, 1.0F) * 255.0F));
            const uint32_t g = static_cast<uint32_t>(std::lround(std::clamp(srgb_encode_channel(lg), 0.0F, 1.0F) * 255.0F));
            const uint32_t b = static_cast<uint32_t>(std::lround(std::clamp(srgb_encode_channel(lb), 0.0F, 1.0F) * 255.0F));
            (*out)[i] = 0xFF000000U | (r << 16U) | (g << 8U) | b;
        }
    }

    void fail_capture(uint64_t request_id, const std::string& message) {
        {
            std::lock_guard lock(capture_mutex_);
            if (!capture_pending_ || capture_active_id_ != request_id) return;
            captured_pixels_.clear();
            capture_failure_ = message;
            capture_pending_ = false;
        }
        capture_finished_.notify_all();
    }

    // Worker only. Keep the last presented frame visible briefly after a still.
    // Drain returning images normally; never sleep or defer a capture request.
    std::chrono::steady_clock::time_point hold_until_{};
    void process_image(PendingImage& pending) noexcept {
        const uint64_t capture_request_id =
            claim_capture_request(pending.is_still_capture());
        if (capture_request_id == 0U && !pending.is_still_capture() &&
            std::chrono::steady_clock::now() < hold_until_) {
            ++throttled_frames_;
            return;
        }
        try {
            AImage* image = pending.image();
            int32_t image_width = 0;
            int32_t image_height = 0;
            int32_t image_format = 0;
            require_media(AImage_getWidth(image, &image_width), "AImage_getWidth");
            require_media(AImage_getHeight(image, &image_height), "AImage_getHeight");
            require_media(AImage_getFormat(image, &image_format), "AImage_getFormat");
            const uint32_t source_width = pending.is_still_capture() ? still_width_ : width_;
            const uint32_t source_height = pending.is_still_capture() ? still_height_ : height_;
            if (image_width != static_cast<int32_t>(source_width) ||
                image_height != static_cast<int32_t>(source_height)) {
                throw std::runtime_error(
                    "Camera2 image dimensions changed from configured reader size");
            }
            const uint32_t frame_width = grid_width_ ? grid_width_ : source_width;
            const uint32_t frame_height = grid_height_ ? grid_height_ : source_height;
            input_image_format_.store(static_cast<uint32_t>(image_format));

            if (use_cpu_fallback_) {
                process_cpu_yuv_image(image, source_width, source_height, frame_width, frame_height, pending.sequence(),
                                      pending.is_still_capture(), capture_request_id);
                return;
            }

            AHardwareBuffer* hardware_buffer = nullptr;
            require_media(AImage_getHardwareBuffer(image, &hardware_buffer),
                          "AImage_getHardwareBuffer");
            if (hardware_buffer == nullptr) {
                throw std::runtime_error("Camera2 PRIVATE image has no AHardwareBuffer");
            }
            AHardwareBuffer_Desc description{};
            AHardwareBuffer_describe(hardware_buffer, &description);
            input_buffer_format_.store(description.format);
            if (description.width != source_width || description.height != source_height)
                throw std::runtime_error("Unexpected hardware buffer dimensions");
            input_buffer_usage_.store(description.usage);

            pte_ahardware_buffer_frame_t frame{};
            frame.abi_version = PTE_ABI_VERSION;
            frame.buffer = hardware_buffer;
            frame.width = frame_width;
            frame.height = frame_height;
            frame.acquire_fence_fd = pending.fence_fd();

            pte_render_options_t options{};
            options.abi_version = PTE_ABI_VERSION;
            options.seed = pending.sequence();

            const auto started = std::chrono::steady_clock::now();
            {
                std::lock_guard render_lock(render_mutex_);
                if (capture_request_id == 0U) {
                    require_engine(
                        pte_engine_process_ahardware_buffer(engine_, &frame, &options),
                        engine_, "pte_engine_process_ahardware_buffer(Camera2 PRIVATE)");
                } else {
                    bool want_original = false;
                    {
                        std::lock_guard capture_lock(capture_mutex_);
                        want_original = capture_original_;
                    }
                    std::vector<uint32_t> original_pixels;
                    if (want_original) {
                        options.stage_callback = &CameraSession::capture_scene_linear_callback;
                        options.stage_user_data = &original_pixels;
                    }
                    std::vector<float> captured(
                        static_cast<size_t>(frame_width) * frame_height * 3U);
                    pte_output_f32_t output{};
                    output.data = captured.data();
                    output.capacity_floats = captured.size();
                    output.row_stride_floats = frame_width * 3U;
                    require_engine(
                        pte_engine_render_ahardware_buffer(
                            engine_, &frame, &options, &output),
                        engine_, "pte_engine_render_ahardware_buffer(still capture)");
                    std::vector<uint32_t> pixels(
                        static_cast<size_t>(frame_width) * frame_height);
                    for (size_t pixel = 0U; pixel < pixels.size(); ++pixel) {
                        const auto encoded = [&captured, pixel](size_t channel) {
                            return static_cast<uint32_t>(std::lround(
                                std::clamp(captured[pixel * 3U + channel], 0.0F, 1.0F) *
                                255.0F));
                        };
                        pixels[pixel] = 0xFF000000U |
                            (encoded(0U) << 16U) |
                            (encoded(1U) << 8U) |
                            encoded(2U);
                    }
                    complete_capture(capture_request_id, std::move(pixels), std::move(original_pixels));
                    log_info(
                        "Profile still capture ready: " +
                        std::to_string(frame_width) + "x" +
                        std::to_string(frame_height) +
                        " one_submission host_readback source=" +
                        (pending.is_still_capture() ? "still" : "preview"));
                }
                refresh_engine_stats();
            }
            const auto ended = std::chrono::steady_clock::now();
            const uint64_t latency = static_cast<uint64_t>(
                std::chrono::duration_cast<std::chrono::microseconds>(ended - started).count());
            last_latency_us_.store(latency);
            record_latency(latency);
            uint64_t previous_maximum = maximum_latency_us_.load();
            while (previous_maximum < latency &&
                   !maximum_latency_us_.compare_exchange_weak(previous_maximum, latency)) {}
            const uint64_t rendered = ++rendered_frames_;

            if (rendered == 1U || rendered % 30U == 0U) log_progress(rendered);
        } catch (const std::exception& exception) {
            if (capture_request_id != 0U) {
                fail_capture(capture_request_id, exception.what());
            }
            ++error_frames_;
            record_error(exception.what());
        } catch (...) {
            if (capture_request_id != 0U) {
                fail_capture(capture_request_id, "unknown still-capture failure");
            }
            ++error_frames_;
            record_error("unknown Camera2 render failure");
        }
    }

    void present_cpu_srgb(const std::vector<float>& rendered,
                          uint32_t source_width, uint32_t source_height) noexcept {
        if (output_window_ == nullptr) return;
        const int32_t win_w = ANativeWindow_getWidth(output_window_);
        const int32_t win_h = ANativeWindow_getHeight(output_window_);
        if (win_w <= 0 || win_h <= 0) return;
        ANativeWindow_setBuffersGeometry(output_window_, win_w, win_h, WINDOW_FORMAT_RGBA_8888);
        ANativeWindow_Buffer buffer{};
        if (ANativeWindow_lock(output_window_, &buffer, nullptr) != 0 || buffer.bits == nullptr) return;
        if (buffer.width <= 0 || buffer.height <= 0 || buffer.stride < buffer.width) {
            ANativeWindow_unlockAndPost(output_window_);
            return;
        }
        const bool is_rgba32 = buffer.format == WINDOW_FORMAT_RGBA_8888 ||
            buffer.format == WINDOW_FORMAT_RGBX_8888;
        const bool is_rgb565 = buffer.format == WINDOW_FORMAT_RGB_565;
        if (!is_rgba32 && !is_rgb565) {
            ANativeWindow_unlockAndPost(output_window_);
            return;
        }
        const uint32_t out_w = static_cast<uint32_t>(buffer.width);
        const uint32_t out_h = static_cast<uint32_t>(buffer.height);
        auto* dst32 = is_rgba32 ? static_cast<uint32_t*>(buffer.bits) : nullptr;
        auto* dst16 = is_rgb565 ? static_cast<uint16_t*>(buffer.bits) : nullptr;
        const bool quarter_turn = output_rotation_degrees_ == 90U || output_rotation_degrees_ == 270U;
        const float rot_w = static_cast<float>(quarter_turn ? source_height : source_width);
        const float rot_h = static_cast<float>(quarter_turn ? source_width : source_height);
        const float source_aspect = rot_w / rot_h;
        const float output_aspect = static_cast<float>(out_w) / static_cast<float>(out_h);
        for (uint32_t y = 0U; y < out_h; ++y) {
            const float out_v = (static_cast<float>(y) + 0.5F) / static_cast<float>(out_h);
            uint32_t* row32 = dst32 != nullptr ? dst32 + static_cast<size_t>(y) * static_cast<size_t>(buffer.stride) : nullptr;
            uint16_t* row16 = dst16 != nullptr ? dst16 + static_cast<size_t>(y) * static_cast<size_t>(buffer.stride) : nullptr;
            for (uint32_t x = 0U; x < out_w; ++x) {
                const float out_u = (static_cast<float>(x) + 0.5F) / static_cast<float>(out_w);
                float ru = out_u;
                float rv = out_v;
                if (source_aspect > output_aspect) {
                    ru = (ru - 0.5F) * output_aspect / source_aspect + 0.5F;
                } else {
                    rv = (rv - 0.5F) * source_aspect / output_aspect + 0.5F;
                }
                float su = ru;
                float sv = rv;
                if (output_rotation_degrees_ == 90U) {
                    su = rv;
                    sv = 1.0F - ru;
                } else if (output_rotation_degrees_ == 180U) {
                    su = 1.0F - ru;
                    sv = 1.0F - rv;
                } else if (output_rotation_degrees_ == 270U) {
                    su = 1.0F - rv;
                    sv = ru;
                }
                const int32_t sx = std::clamp(
                    static_cast<int32_t>(su * static_cast<float>(source_width)),
                    0, static_cast<int32_t>(source_width) - 1);
                const int32_t sy = std::clamp(
                    static_cast<int32_t>(sv * static_cast<float>(source_height)),
                    0, static_cast<int32_t>(source_height) - 1);
                const size_t offset = (static_cast<size_t>(sy) * source_width + static_cast<size_t>(sx)) * 3U;
                const uint32_t r = static_cast<uint32_t>(std::clamp(rendered[offset], 0.0F, 1.0F) * 255.0F + 0.5F);
                const uint32_t g = static_cast<uint32_t>(std::clamp(rendered[offset + 1U], 0.0F, 1.0F) * 255.0F + 0.5F);
                const uint32_t b = static_cast<uint32_t>(std::clamp(rendered[offset + 2U], 0.0F, 1.0F) * 255.0F + 0.5F);
                if (row32 != nullptr) {
                    row32[x] = 0xFF000000U | (b << 16U) | (g << 8U) | r;
                } else {
                    row16[x] = static_cast<uint16_t>(((r & 0xF8U) << 8U) | ((g & 0xFCU) << 3U) | (b >> 3U));
                }
            }
        }
        if (ANativeWindow_unlockAndPost(output_window_) != 0) return;
        ++presented_frames_;
        output_width_.store(out_w);
        output_height_.store(out_h);
    }

    void process_cpu_yuv_image(AImage* image, uint32_t source_width, uint32_t source_height,
                               uint32_t frame_width, uint32_t frame_height,
                               uint64_t sequence, bool is_still, uint64_t capture_request_id) {
        uint8_t* y_data = nullptr;
        uint8_t* u_data = nullptr;
        uint8_t* v_data = nullptr;
        int y_len = 0, u_len = 0, v_len = 0;
        int32_t y_row_stride = 0, u_row_stride = 0, v_row_stride = 0;
        int32_t y_pixel_stride = 1, u_pixel_stride = 1, v_pixel_stride = 1;
        require_media(AImage_getPlaneData(image, 0, &y_data, &y_len), "AImage_getPlaneData(Y)");
        require_media(AImage_getPlaneData(image, 1, &u_data, &u_len), "AImage_getPlaneData(U)");
        require_media(AImage_getPlaneData(image, 2, &v_data, &v_len), "AImage_getPlaneData(V)");
        require_media(AImage_getPlaneRowStride(image, 0, &y_row_stride), "AImage_getPlaneRowStride(Y)");
        require_media(AImage_getPlaneRowStride(image, 1, &u_row_stride), "AImage_getPlaneRowStride(U)");
        require_media(AImage_getPlaneRowStride(image, 2, &v_row_stride), "AImage_getPlaneRowStride(V)");
        require_media(AImage_getPlanePixelStride(image, 0, &y_pixel_stride), "AImage_getPlanePixelStride(Y)");
        require_media(AImage_getPlanePixelStride(image, 1, &u_pixel_stride), "AImage_getPlanePixelStride(U)");
        require_media(AImage_getPlanePixelStride(image, 2, &v_pixel_stride), "AImage_getPlanePixelStride(V)");
        if (y_data == nullptr || u_data == nullptr || v_data == nullptr ||
            y_len <= 0 || u_len <= 0 || v_len <= 0 ||
            y_row_stride <= 0 || u_row_stride <= 0 || v_row_stride <= 0 ||
            y_pixel_stride <= 0 || u_pixel_stride <= 0 || v_pixel_stride <= 0) {
            throw std::runtime_error("Camera2 YUV_420_888 plane metadata is invalid");
        }
        const uint64_t y_required =
            static_cast<uint64_t>(source_height - 1U) * static_cast<uint64_t>(y_row_stride) +
            static_cast<uint64_t>(source_width - 1U) * static_cast<uint64_t>(y_pixel_stride) + 1ULL;
        const uint64_t uv_max_y = static_cast<uint64_t>((source_height - 1U) / 2U);
        const uint64_t uv_max_x = static_cast<uint64_t>((source_width - 1U) / 2U);
        const uint64_t u_required =
            uv_max_y * static_cast<uint64_t>(u_row_stride) +
            uv_max_x * static_cast<uint64_t>(u_pixel_stride) + 1ULL;
        const uint64_t v_required =
            uv_max_y * static_cast<uint64_t>(v_row_stride) +
            uv_max_x * static_cast<uint64_t>(v_pixel_stride) + 1ULL;
        if (static_cast<uint64_t>(y_len) < y_required ||
            static_cast<uint64_t>(u_len) < u_required ||
            static_cast<uint64_t>(v_len) < v_required) {
            throw std::runtime_error("Camera2 YUV_420_888 plane buffer smaller than image bounds");
        }

        const size_t pixels = static_cast<size_t>(frame_width) * frame_height;
        std::vector<float> srgb_input(pixels * 3U);
        const auto sample = [&](uint32_t x, uint32_t y) {
            const uint8_t* y_row = y_data + static_cast<size_t>(y) * static_cast<size_t>(y_row_stride);
            const uint8_t* u_row = u_data + static_cast<size_t>(y / 2U) * static_cast<size_t>(u_row_stride);
            const uint8_t* v_row = v_data + static_cast<size_t>(y / 2U) * static_cast<size_t>(v_row_stride);
            const float yv = static_cast<float>(y_row[static_cast<size_t>(x) * static_cast<size_t>(y_pixel_stride)]) / 255.0F;
            const float uv = static_cast<float>(u_row[static_cast<size_t>(x / 2U) * static_cast<size_t>(u_pixel_stride)]) / 255.0F - 0.5F;
            const float vv = static_cast<float>(v_row[static_cast<size_t>(x / 2U) * static_cast<size_t>(v_pixel_stride)]) / 255.0F - 0.5F;
            return std::array<float, 3>{
                std::clamp(yv + 1.402F * vv, 0.0F, 1.0F),
                std::clamp(yv - 0.344136F * uv - 0.714136F * vv, 0.0F, 1.0F),
                std::clamp(yv + 1.772F * uv, 0.0F, 1.0F)};
        };
        phytoy_camera::integrate_photosites(source_width, source_height, frame_width, frame_height,
                             sample, srgb_input.data());

        pte_frame_f32_t frame{};
        frame.abi_version = PTE_ABI_VERSION;
        frame.format = PTE_PIXEL_FORMAT_SRGB_F32;
        frame.width = frame_width;
        frame.height = frame_height;
        frame.plane[0].data = srgb_input.data();
        frame.plane[0].row_stride_floats = frame_width * 3U;

        pte_render_options_t options{};
        options.abi_version = PTE_ABI_VERSION;
        options.seed = sequence;

        std::vector<float> rendered(pixels * 3U);
        pte_output_f32_t output{};
        output.data = rendered.data();
        output.capacity_floats = rendered.size();
        output.row_stride_floats = frame_width * 3U;

        const auto started = std::chrono::steady_clock::now();
        {
            std::lock_guard render_lock(render_mutex_);
            require_engine(
                pte_engine_render(engine_, &frame, &options, &output),
                engine_, "pte_engine_render(CPU YUV fallback)");
            if (capture_request_id == 0U) {
                present_cpu_srgb(rendered, frame_width, frame_height);
            } else {
                std::vector<uint32_t> argb(pixels);
                for (size_t pixel = 0U; pixel < pixels; ++pixel) {
                    const uint32_t r = static_cast<uint32_t>(std::lround(std::clamp(rendered[pixel * 3U], 0.0F, 1.0F) * 255.0F));
                    const uint32_t g = static_cast<uint32_t>(std::lround(std::clamp(rendered[pixel * 3U + 1U], 0.0F, 1.0F) * 255.0F));
                    const uint32_t b = static_cast<uint32_t>(std::lround(std::clamp(rendered[pixel * 3U + 2U], 0.0F, 1.0F) * 255.0F));
                    argb[pixel] = 0xFF000000U | (r << 16U) | (g << 8U) | b;
                }
                std::vector<uint32_t> orig_argb;
                bool want_original = false;
                {
                    std::lock_guard capture_lock(capture_mutex_);
                    want_original = capture_original_;
                }
                if (want_original) {
                    orig_argb.resize(pixels);
                    for (size_t pixel = 0U; pixel < pixels; ++pixel) {
                        const uint32_t r = static_cast<uint32_t>(std::lround(std::clamp(srgb_input[pixel * 3U], 0.0F, 1.0F) * 255.0F));
                        const uint32_t g = static_cast<uint32_t>(std::lround(std::clamp(srgb_input[pixel * 3U + 1U], 0.0F, 1.0F) * 255.0F));
                        const uint32_t b = static_cast<uint32_t>(std::lround(std::clamp(srgb_input[pixel * 3U + 2U], 0.0F, 1.0F) * 255.0F));
                        orig_argb[pixel] = 0xFF000000U | (r << 16U) | (g << 8U) | b;
                    }
                }
                complete_capture(capture_request_id, std::move(argb), std::move(orig_argb));
                log_info("CPU fallback still capture ready: " + std::to_string(frame_width) + "x" +
                         std::to_string(frame_height) + " source=" + (is_still ? "still" : "preview"));
            }
        }
        const auto ended = std::chrono::steady_clock::now();
        const uint64_t latency = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(ended - started).count());
        last_latency_us_.store(latency);
        record_latency(latency);
        uint64_t previous_maximum = maximum_latency_us_.load();
        while (previous_maximum < latency &&
               !maximum_latency_us_.compare_exchange_weak(previous_maximum, latency)) {}
        const uint64_t rendered_count = ++rendered_frames_;
        if (rendered_count == 1U || rendered_count % 30U == 0U) log_progress(rendered_count);
    }

    void refresh_engine_stats() noexcept {
        pte_runtime_stats_t stats{};
        stats.abi_version = PTE_ABI_VERSION;
        if (engine_ == nullptr ||
            pte_engine_get_runtime_stats(engine_, &stats) != PTE_STATUS_OK) return;
        queue_submissions_.store(stats.vulkan_queue_submissions);
        hardware_buffer_imports_.store(stats.ahardware_buffer_imports);
        zero_copy_frames_.store(stats.zero_copy_input_frames);
        resource_allocations_.store(stats.vulkan_resource_allocations);
        allocated_bytes_.store(stats.vulkan_allocated_bytes);
        presented_frames_.store(stats.vulkan_presented_frames);
        swapchain_recreates_.store(stats.vulkan_swapchain_recreates);
        output_width_.store(stats.vulkan_output_width);
        output_height_.store(stats.vulkan_output_height);
    }

    void log_progress(uint64_t rendered) const {
        const std::vector<jlong> values = snapshot();
        log_info(
            "Camera2 PRIVATE rendered=" + std::to_string(rendered) +
            " received=" + std::to_string(values[0]) +
            " dropped=" + std::to_string(values[2]) +
            " p50_ms=" + std::to_string(values[11] / 1000.0) +
            " p95_ms=" + std::to_string(values[12] / 1000.0) +
            " errors=" + std::to_string(values[3]) +
            " submits=" + std::to_string(values[6]) +
            " imports=" + std::to_string(values[7]) +
            " zero_copy=" + std::to_string(values[8]) +
            " aimage_format=" + std::to_string(values[13]) +
            " buffer_format=" + std::to_string(values[14]) +
            " usage=" + std::to_string(values[15]) +
            " throttled=" + std::to_string(values[16]) +
            " target_fps=" + std::to_string(values[17]) +
            " presented=" + std::to_string(values[18]) +
            " swapchain_recreates=" + std::to_string(values[19]) +
            " output=" + std::to_string(values[20]) + "x" +
            std::to_string(values[21]));
    }

    void record_error(std::string message) noexcept {
        {
            std::lock_guard lock(error_mutex_);
            last_error_ = std::move(message);
        }
        log_error(last_error());
    }

    void record_latency(uint64_t latency_us) {
        std::lock_guard lock(latency_mutex_);
        latency_samples_[latency_next_] = latency_us;
        latency_next_ = (latency_next_ + 1U) % latency_samples_.size();
        latency_count_ = std::min(latency_count_ + 1U, latency_samples_.size());
    }

    std::pair<uint64_t, uint64_t> latency_percentiles() const {
        std::vector<uint64_t> samples;
        {
            std::lock_guard lock(latency_mutex_);
            samples.assign(
                latency_samples_.begin(),
                latency_samples_.begin() + static_cast<std::ptrdiff_t>(latency_count_));
        }
        if (samples.empty()) return {0U, 0U};
        std::sort(samples.begin(), samples.end());
        const auto percentile = [&samples](double fraction) {
            const size_t index = static_cast<size_t>(
                std::round(fraction * static_cast<double>(samples.size() - 1U)));
            return samples[index];
        };
        return {percentile(0.50), percentile(0.95)};
    }

    pte_engine_t* engine_{};
    AImageReader* reader_{};
    AImageReader* still_reader_{};
    ANativeWindow* window_{};
    ANativeWindow* still_window_{};
    ANativeWindow* output_window_{};
    uint32_t output_rotation_degrees_{};
    bool use_cpu_fallback_{};
    uint32_t grid_width_{}, grid_height_{};
    uint32_t width_{};
    uint32_t height_{};
    uint32_t still_width_{};
    uint32_t still_height_{};

    std::atomic<bool> closing_{};
    std::atomic<bool> closed_{};
    mutable std::mutex callback_mutex_;
    std::condition_variable callback_finished_;
    uint32_t callbacks_in_flight_{};

    std::thread worker_;
    mutable std::mutex queue_mutex_;
    std::condition_variable queue_ready_;
    PendingImage pending_image_;
    bool worker_stopping_{};
    phytoy::android_detail::PreviewCadence preview_cadence_;
    bool preview_cadence_waiting_{};
    mutable std::mutex render_mutex_;

    mutable std::mutex capture_mutex_;
    std::condition_variable capture_finished_;
    uint64_t capture_request_sequence_{};
    uint64_t capture_active_id_{};
    bool capture_pending_{};
    bool capture_claimed_{};
    bool capture_requires_still_{};
    bool capture_original_{};
    std::vector<uint32_t> captured_pixels_;
    std::vector<uint32_t> captured_original_pixels_;
    std::string capture_failure_;

    std::atomic<uint64_t> received_frames_{};
    std::atomic<uint64_t> rendered_frames_{};
    std::atomic<uint64_t> dropped_frames_{};
    std::atomic<uint64_t> error_frames_{};
    std::atomic<uint64_t> last_latency_us_{};
    std::atomic<uint64_t> maximum_latency_us_{};
    std::atomic<uint64_t> queue_submissions_{};
    std::atomic<uint64_t> hardware_buffer_imports_{};
    std::atomic<uint64_t> zero_copy_frames_{};
    std::atomic<uint64_t> resource_allocations_{};
    std::atomic<uint64_t> allocated_bytes_{};
    std::atomic<uint32_t> input_image_format_{};
    std::atomic<uint32_t> input_buffer_format_{};
    std::atomic<uint64_t> input_buffer_usage_{};
    std::atomic<uint64_t> throttled_frames_{};
    std::atomic<uint32_t> target_processing_fps_{kDefaultProcessingFrameRate};
    std::atomic<uint64_t> presented_frames_{};
    std::atomic<uint64_t> swapchain_recreates_{};
    std::atomic<uint32_t> output_width_{};
    std::atomic<uint32_t> output_height_{};

    mutable std::mutex latency_mutex_;
    std::array<uint64_t, 300U> latency_samples_{};
    size_t latency_next_{};
    size_t latency_count_{};
    mutable std::mutex error_mutex_;
    std::string last_error_;
};

CameraSession* session_from(jlong handle) {
    if (handle == 0) throw std::invalid_argument("native session is closed");
    return reinterpret_cast<CameraSession*>(static_cast<uintptr_t>(handle));
}

std::string utf8(JNIEnv* environment, jstring value) {
    if (value == nullptr) throw std::invalid_argument("profile path is null");
    const char* raw = environment->GetStringUTFChars(value, nullptr);
    if (raw == nullptr) throw std::runtime_error("unable to read profile path");
    std::string result(raw);
    environment->ReleaseStringUTFChars(value, raw);
    return result;
}

void throw_java(JNIEnv* environment, const std::exception& exception) {
    // JNI allocations and string access can already have raised (for example)
    // OutOfMemoryError. Calling FindClass while that exception is pending is
    // invalid under CheckJNI and can abort instead of returning the exception.
    if (environment->ExceptionCheck()) return;
    jclass type = environment->FindClass("java/lang/IllegalStateException");
    if (type != nullptr) environment->ThrowNew(type, exception.what());
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeCreate(
    JNIEnv* environment, jclass, jstring host_profile, jstring toy_profile,
    jint width, jint height, jint still_width, jint still_height,
    jint max_images, jobject output_surface,
    jint output_rotation_degrees, jboolean prefer_cpu_fallback, jint sensor_width, jint sensor_height) {
    try {
        auto session = std::make_unique<CameraSession>();
        if (output_surface == nullptr) {
            throw std::invalid_argument("processed preview output Surface is null");
        }
        ANativeWindow* output_window = ANativeWindow_fromSurface(
            environment, output_surface);
        session->initialize(
            utf8(environment, host_profile), utf8(environment, toy_profile),
            width, height, still_width, still_height, max_images, output_window,
            static_cast<uint32_t>(output_rotation_degrees),
            prefer_cpu_fallback == JNI_TRUE, sensor_width, sensor_height);
        return static_cast<jlong>(reinterpret_cast<uintptr_t>(session.release()));
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return 0;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeIsCpuFallback(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        return session_from(handle)->is_cpu_fallback() ? JNI_TRUE : JNI_FALSE;
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeInputSurface(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        return session_from(handle)->input_surface(environment);
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeStillCaptureSurface(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        return session_from(handle)->still_capture_surface(environment);
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeSnapshot(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        const std::vector<jlong> values = session_from(handle)->snapshot();
        jlongArray result = environment->NewLongArray(static_cast<jsize>(values.size()));
        if (result == nullptr) {
            throw std::runtime_error("unable to allocate native snapshot array");
        }
        environment->SetLongArrayRegion(
            result, 0, static_cast<jsize>(values.size()), values.data());
        return result;
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeCaptureNextFrame(
    JNIEnv* environment, jclass, jlong handle, jint timeout_millis) {
    try {
        const std::vector<uint32_t> pixels =
            session_from(handle)->capture_next_frame(timeout_millis);
        if (pixels.size() > static_cast<size_t>(std::numeric_limits<jsize>::max())) {
            throw std::runtime_error("processed capture is too large for a Java array");
        }
        jintArray result = environment->NewIntArray(static_cast<jsize>(pixels.size()));
        if (result == nullptr) {
            throw std::runtime_error("unable to allocate processed capture array");
        }
        environment->SetIntArrayRegion(
            result, 0, static_cast<jsize>(pixels.size()),
            reinterpret_cast<const jint*>(pixels.data()));
        return result;
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeBeginStillCapture(
    JNIEnv* environment, jclass, jlong handle, jboolean capture_original) {
    try {
        return static_cast<jlong>(session_from(handle)->begin_still_capture(capture_original == JNI_TRUE));
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return 0;
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeConsumeOriginalPixels(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        const std::vector<uint32_t> pixels = session_from(handle)->consume_original_pixels();
        if (pixels.empty()) return nullptr;
        jintArray result = environment->NewIntArray(static_cast<jsize>(pixels.size()));
        if (result == nullptr) throw std::runtime_error("unable to allocate original capture array");
        environment->SetIntArrayRegion(
            result, 0, static_cast<jsize>(pixels.size()),
            reinterpret_cast<const jint*>(pixels.data()));
        return result;
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeRenderArgb(
    JNIEnv* environment, jclass, jstring host_profile, jstring toy_profile,
    jintArray input_argb, jint width, jint height, jlong seed) {
    try {
        if (input_argb == nullptr || width <= 0 || height <= 0 ||
            width > 8192 || height > 8192 ||
            static_cast<uint64_t>(width) * static_cast<uint64_t>(height) > 16'777'216ULL) {
            throw std::invalid_argument("Invalid dimensions for gallery photo rendering");
        }
        const size_t pixels = static_cast<size_t>(width) * static_cast<size_t>(height);
        if (static_cast<size_t>(environment->GetArrayLength(input_argb)) < pixels) {
            throw std::invalid_argument("Input pixel array is smaller than width * height");
        }
        std::vector<uint32_t> src(pixels);
        environment->GetIntArrayRegion(input_argb, 0, static_cast<jsize>(pixels),
                                       reinterpret_cast<jint*>(src.data()));
        std::vector<float> srgb_in(pixels * 3U);
        for (size_t i = 0U; i < pixels; ++i) {
            const uint32_t px = src[i];
            srgb_in[i * 3U] = static_cast<float>((px >> 16U) & 0xFFU) / 255.0F;
            srgb_in[i * 3U + 1U] = static_cast<float>((px >> 8U) & 0xFFU) / 255.0F;
            srgb_in[i * 3U + 2U] = static_cast<float>(px & 0xFFU) / 255.0F;
        }
        pte_engine_t* raw_engine = nullptr;
        require_engine(
            pte_engine_create(utf8(environment, host_profile).c_str(),
                              utf8(environment, toy_profile).c_str(), &raw_engine),
            raw_engine, "pte_engine_create(import)");
        struct EngineDeleter { void operator()(pte_engine_t* p) const noexcept { if (p) pte_engine_destroy(p); } };
        std::unique_ptr<pte_engine_t, EngineDeleter> engine(raw_engine);
        require_engine(pte_engine_set_backend(engine.get(), PTE_BACKEND_CPU),
                       engine.get(), "pte_engine_set_backend(import CPU)");

        pte_frame_f32_t frame{};
        frame.abi_version = PTE_ABI_VERSION;
        frame.format = PTE_PIXEL_FORMAT_SRGB_F32;
        frame.width = static_cast<uint32_t>(width);
        frame.height = static_cast<uint32_t>(height);
        frame.plane[0].data = srgb_in.data();
        frame.plane[0].row_stride_floats = static_cast<uint32_t>(width) * 3U;

        pte_render_options_t options{};
        options.abi_version = PTE_ABI_VERSION;
        options.seed = static_cast<uint64_t>(seed);

        std::vector<float> rendered(pixels * 3U);
        pte_output_f32_t output{};
        output.data = rendered.data();
        output.capacity_floats = rendered.size();
        output.row_stride_floats = static_cast<uint32_t>(width) * 3U;

        require_engine(pte_engine_render(engine.get(), &frame, &options, &output),
                       engine.get(), "pte_engine_render(import)");
        std::vector<uint32_t> out_argb(pixels);
        for (size_t i = 0U; i < pixels; ++i) {
            const uint32_t r = static_cast<uint32_t>(std::lround(std::clamp(rendered[i * 3U], 0.0F, 1.0F) * 255.0F));
            const uint32_t g = static_cast<uint32_t>(std::lround(std::clamp(rendered[i * 3U + 1U], 0.0F, 1.0F) * 255.0F));
            const uint32_t b = static_cast<uint32_t>(std::lround(std::clamp(rendered[i * 3U + 2U], 0.0F, 1.0F) * 255.0F));
            out_argb[i] = 0xFF000000U | (r << 16U) | (g << 8U) | b;
        }
        jintArray result = environment->NewIntArray(static_cast<jsize>(pixels));
        if (result == nullptr) throw std::runtime_error("unable to allocate imported render array");
        environment->SetIntArrayRegion(
            result, 0, static_cast<jsize>(pixels),
            reinterpret_cast<const jint*>(out_argb.data()));
        return result;
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeAwaitCapture(
    JNIEnv* environment, jclass, jlong handle, jlong request_id,
    jint timeout_millis) {
    try {
        const std::vector<uint32_t> pixels = session_from(handle)->await_capture(
            static_cast<uint64_t>(request_id), timeout_millis);
        if (pixels.size() > static_cast<size_t>(std::numeric_limits<jsize>::max())) {
            throw std::runtime_error("processed capture is too large for a Java array");
        }
        jintArray result = environment->NewIntArray(static_cast<jsize>(pixels.size()));
        if (result == nullptr) {
            throw std::runtime_error("unable to allocate processed capture array");
        }
        environment->SetIntArrayRegion(
            result, 0, static_cast<jsize>(pixels.size()),
            reinterpret_cast<const jint*>(pixels.data()));
        return result;
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeCancelCapture(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        session_from(handle)->cancel_capture();
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeSetProcessingFrameRate(
    JNIEnv* environment, jclass, jlong handle, jint frames_per_second) {
    try {
        session_from(handle)->set_processing_frame_rate(frames_per_second);
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeSetToyProfile(
    JNIEnv* environment, jclass, jlong handle, jstring toy_profile) {
    try {
        session_from(handle)->set_toy_profile(utf8(environment, toy_profile));
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeLastError(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        const std::string message = session_from(handle)->last_error();
        return environment->NewStringUTF(message.c_str());
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_phytoy_engine_PhyToyCameraSession_nativeClose(
    JNIEnv* environment, jclass, jlong handle) {
    try {
        delete session_from(handle);
    } catch (const std::exception& exception) {
        throw_java(environment, exception);
    }
}
