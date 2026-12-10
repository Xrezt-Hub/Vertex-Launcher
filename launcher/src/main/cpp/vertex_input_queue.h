#pragma once

#include <cstdint>
#include <deque>
#include <mutex>

namespace vertex {

enum class InputEventType : int32_t {
    KEY = 1,
    CHAR = 2,
    MOUSE_BUTTON = 3,
    CURSOR_POS = 4,
    SCROLL = 5,
    FRAMEBUFFER_SIZE = 6
};

struct InputEvent {
    InputEventType type;
    int32_t i1 = 0;
    int32_t i2 = 0;
    int32_t i3 = 0;
    int32_t i4 = 0;
    double d1 = 0.0;
    double d2 = 0.0;
};

class ThreadSafeInputQueue {
public:
    static constexpr size_t kMaxCapacity = 2048;

    void push(const InputEvent& ev) {
        std::lock_guard<std::mutex> lock(mutex_);
        if (queue_.size() >= kMaxCapacity) {
            queue_.pop_front();
        }
        queue_.push_back(ev);
    }

    bool pop(InputEvent& out) {
        std::lock_guard<std::mutex> lock(mutex_);
        if (queue_.empty()) {
            return false;
        }
        out = queue_.front();
        queue_.pop_front();
        return true;
    }

    void clear() {
        std::lock_guard<std::mutex> lock(mutex_);
        queue_.clear();
    }

private:
    std::mutex mutex_;
    std::deque<InputEvent> queue_;
};

} // namespace vertex
