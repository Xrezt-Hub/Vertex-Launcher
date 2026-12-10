#include "vertex_input_queue.h"

#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/log.h>
#include <android/native_window.h>
#include <dlfcn.h>
#include <time.h>

#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>

#define VERTEX_EXPORT __attribute__((visibility("default")))
#define LOG_TAG "VertexGLFW"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

struct GLFWwindow {
    int width = 1280;
    int height = 720;
    int shouldClose = 0;
    int cursorMode = 0x00034001; // GLFW_CURSOR_NORMAL
    double cursorX = 640.0;
    double cursorY = 360.0;
    void* userPointer = nullptr;
};

struct GLFWmonitor {
    int width = 1280;
    int height = 720;
    int refreshRate = 60;
};

struct GLFWvidmode {
    int width;
    int height;
    int redBits;
    int greenBits;
    int blueBits;
    int refreshRate;
};

typedef void (*GLFWkeyfun)(GLFWwindow*, int, int, int, int);
typedef void (*GLFWcharfun)(GLFWwindow*, unsigned int);
typedef void (*GLFWmousebuttonfun)(GLFWwindow*, int, int, int);
typedef void (*GLFWcursorposfun)(GLFWwindow*, double, double);
typedef void (*GLFWscrollfun)(GLFWwindow*, double, double);
typedef void (*GLFWframebuffersizefun)(GLFWwindow*, int, int);
typedef void (*GLFWwindowsizefun)(GLFWwindow*, int, int);
typedef void (*GLFWerrorfun)(int, const char*);

namespace {

constexpr int kGlfwCursorNormal = 0x00034001;
constexpr int kGlfwCursorDisabled = 0x00034003;
constexpr int kGlfwCursorMode = 0x00033001;

std::mutex g_stateMutex;
vertex::ThreadSafeInputQueue g_inputQueue;

ANativeWindow* g_nativeWindow = nullptr;
EGLDisplay g_eglDisplay = EGL_NO_DISPLAY;
EGLSurface g_eglSurface = EGL_NO_SURFACE;
EGLContext g_eglContext = EGL_NO_CONTEXT;
EGLConfig g_eglConfig = nullptr;

GLFWwindow g_primaryWindow{};
GLFWmonitor g_primaryMonitor{};
GLFWvidmode g_videoMode{1280, 720, 8, 8, 8, 60};

std::atomic<bool> g_initialized{false};
std::atomic<bool> g_pumping{false};
std::atomic<bool> g_cursorGrabbed{false};
std::atomic<int> g_surfaceWidth{1280};
std::atomic<int> g_surfaceHeight{720};
std::atomic<int> g_currentFps{0};

double g_startTimeSeconds = 0.0;
double g_fpsLastSampleTime = 0.0;
int g_fpsFrameCounter = 0;

void* g_rendererHandle = nullptr;

GLFWkeyfun g_keyCb = nullptr;
GLFWcharfun g_charCb = nullptr;
GLFWmousebuttonfun g_mouseBtnCb = nullptr;
GLFWcursorposfun g_cursorPosCb = nullptr;
GLFWscrollfun g_scrollCb = nullptr;
GLFWframebuffersizefun g_fbSizeCb = nullptr;
GLFWwindowsizefun g_winSizeCb = nullptr;
GLFWerrorfun g_errorCb = nullptr;

double monotonicSeconds() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<double>(ts.tv_sec) + static_cast<double>(ts.tv_nsec) * 1e-9;
}

bool ensureEglContextLocked() {
    if (g_eglDisplay != EGL_NO_DISPLAY && g_eglContext != EGL_NO_CONTEXT && g_eglSurface != EGL_NO_SURFACE) {
        return true;
    }
    if (g_nativeWindow == nullptr) {
        return false;
    }

    if (g_eglDisplay == EGL_NO_DISPLAY) {
        g_eglDisplay = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (g_eglDisplay == EGL_NO_DISPLAY) {
            LOGE("eglGetDisplay failed");
            return false;
        }
        EGLint major = 0, minor = 0;
        if (!eglInitialize(g_eglDisplay, &major, &minor)) {
            LOGE("eglInitialize failed: 0x%x", eglGetError());
            g_eglDisplay = EGL_NO_DISPLAY;
            return false;
        }
        LOGI("Initialized EGL %d.%d", major, minor);
    }

    if (g_eglConfig == nullptr) {
        const EGLint attribs[] = {
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 24,
            EGL_STENCIL_SIZE, 8,
            EGL_NONE
        };
        EGLint numConfigs = 0;
        if (!eglChooseConfig(g_eglDisplay, attribs, &g_eglConfig, 1, &numConfigs) || numConfigs == 0) {
            LOGE("eglChooseConfig failed: 0x%x", eglGetError());
            return false;
        }
    }

    if (g_eglSurface == EGL_NO_SURFACE) {
        g_eglSurface = eglCreateWindowSurface(g_eglDisplay, g_eglConfig, g_nativeWindow, nullptr);
        if (g_eglSurface == EGL_NO_SURFACE) {
            LOGE("eglCreateWindowSurface failed: 0x%x", eglGetError());
            return false;
        }
    }

    if (g_eglContext == EGL_NO_CONTEXT) {
        const EGLint ctxAttribs3[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
        g_eglContext = eglCreateContext(g_eglDisplay, g_eglConfig, EGL_NO_CONTEXT, ctxAttribs3);
        if (g_eglContext == EGL_NO_CONTEXT) {
            const EGLint ctxAttribs2[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
            g_eglContext = eglCreateContext(g_eglDisplay, g_eglConfig, EGL_NO_CONTEXT, ctxAttribs2);
        }
        if (g_eglContext == EGL_NO_CONTEXT) {
            LOGE("eglCreateContext failed: 0x%x", eglGetError());
            return false;
        }
    }

    return true;
}

void destroyEglSurfaceLocked() {
    if (g_eglDisplay != EGL_NO_DISPLAY && g_eglSurface != EGL_NO_SURFACE) {
        eglMakeCurrent(g_eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroySurface(g_eglDisplay, g_eglSurface);
        g_eglSurface = EGL_NO_SURFACE;
    }
}

} // namespace

extern "C" {

// ---- Pojav-compatible C Hooks (exported explicitly with default visibility) ----

VERTEX_EXPORT void pojavSetRendererLibrary(const char* libPath) {
    std::lock_guard<std::mutex> lock(g_stateMutex);
    if (libPath == nullptr || std::strlen(libPath) == 0) return;
    void* handle = dlopen(libPath, RTLD_NOW | RTLD_GLOBAL);
    if (handle != nullptr) {
        g_rendererHandle = handle;
        LOGI("Loaded renderer library: %s", libPath);
    } else {
        LOGE("Renderer library not preloaded (%s): %s", libPath, dlerror());
    }
}

VERTEX_EXPORT void pojavSetWindow(ANativeWindow* window, int width, int height) {
    std::lock_guard<std::mutex> lock(g_stateMutex);
    if (g_nativeWindow == window && width == g_surfaceWidth.load() && height == g_surfaceHeight.load()) {
        return;
    }
    destroyEglSurfaceLocked();
    if (g_nativeWindow != nullptr) {
        ANativeWindow_release(g_nativeWindow);
        g_nativeWindow = nullptr;
    }
    if (window != nullptr) {
        ANativeWindow_acquire(window);
        g_nativeWindow = window;
        g_surfaceWidth.store(width > 0 ? width : 1280);
        g_surfaceHeight.store(height > 0 ? height : 720);
        g_primaryWindow.width = g_surfaceWidth.load();
        g_primaryWindow.height = g_surfaceHeight.load();
        g_videoMode.width = g_primaryWindow.width;
        g_videoMode.height = g_primaryWindow.height;
        LOGI("Bound ANativeWindow (%dx%d)", g_primaryWindow.width, g_primaryWindow.height);
    }
}

VERTEX_EXPORT void pojavUpdateWindowSize(int width, int height) {
    if (width <= 0 || height <= 0) return;
    g_surfaceWidth.store(width);
    g_surfaceHeight.store(height);
    g_primaryWindow.width = width;
    g_primaryWindow.height = height;
    vertex::InputEvent ev{};
    ev.type = vertex::InputEventType::FRAMEBUFFER_SIZE;
    ev.i1 = width;
    ev.i2 = height;
    g_inputQueue.push(ev);
}

VERTEX_EXPORT int pojavGetWindowWidth() { return g_surfaceWidth.load(); }
VERTEX_EXPORT int pojavGetWindowHeight() { return g_surfaceHeight.load(); }

VERTEX_EXPORT void pojavStartPumping() {
    g_pumping.store(true);
    LOGI("pojavStartPumping active");
}

VERTEX_EXPORT void pojavStopPumping() {
    g_pumping.store(false);
}

VERTEX_EXPORT void pojavPumpEvents() {
    if (!g_pumping.load()) return;

    vertex::InputEvent ev{};
    while (g_inputQueue.pop(ev)) {
        switch (ev.type) {
            case vertex::InputEventType::KEY:
                if (g_keyCb != nullptr) {
                    g_keyCb(&g_primaryWindow, ev.i1, ev.i2, ev.i3, ev.i4);
                }
                break;
            case vertex::InputEventType::CHAR:
                if (g_charCb != nullptr) {
                    g_charCb(&g_primaryWindow, static_cast<unsigned int>(ev.i1));
                }
                break;
            case vertex::InputEventType::MOUSE_BUTTON:
                if (g_mouseBtnCb != nullptr) {
                    g_mouseBtnCb(&g_primaryWindow, ev.i1, ev.i2, ev.i3);
                }
                break;
            case vertex::InputEventType::CURSOR_POS:
                g_primaryWindow.cursorX = ev.d1;
                g_primaryWindow.cursorY = ev.d2;
                if (g_cursorPosCb != nullptr) {
                    g_cursorPosCb(&g_primaryWindow, ev.d1, ev.d2);
                }
                break;
            case vertex::InputEventType::SCROLL:
                if (g_scrollCb != nullptr) {
                    g_scrollCb(&g_primaryWindow, ev.d1, ev.d2);
                }
                break;
            case vertex::InputEventType::FRAMEBUFFER_SIZE:
                if (g_fbSizeCb != nullptr) {
                    g_fbSizeCb(&g_primaryWindow, ev.i1, ev.i2);
                }
                if (g_winSizeCb != nullptr) {
                    g_winSizeCb(&g_primaryWindow, ev.i1, ev.i2);
                }
                break;
        }
    }
}

VERTEX_EXPORT void pojavSendKey(int key, int scancode, int action, int mods) {
    vertex::InputEvent ev{};
    ev.type = vertex::InputEventType::KEY;
    ev.i1 = key;
    ev.i2 = scancode;
    ev.i3 = action;
    ev.i4 = mods;
    g_inputQueue.push(ev);
}

VERTEX_EXPORT void pojavSendChar(unsigned int codepoint) {
    vertex::InputEvent ev{};
    ev.type = vertex::InputEventType::CHAR;
    ev.i1 = static_cast<int32_t>(codepoint);
    g_inputQueue.push(ev);
}

VERTEX_EXPORT void pojavSendMouseButton(int button, int action, int mods) {
    vertex::InputEvent ev{};
    ev.type = vertex::InputEventType::MOUSE_BUTTON;
    ev.i1 = button;
    ev.i2 = action;
    ev.i3 = mods;
    g_inputQueue.push(ev);
}

VERTEX_EXPORT void pojavSendCursorPos(double x, double y) {
    vertex::InputEvent ev{};
    ev.type = vertex::InputEventType::CURSOR_POS;
    ev.d1 = x;
    ev.d2 = y;
    g_inputQueue.push(ev);
}

VERTEX_EXPORT void pojavSendScroll(double xOffset, double yOffset) {
    vertex::InputEvent ev{};
    ev.type = vertex::InputEventType::SCROLL;
    ev.d1 = xOffset;
    ev.d2 = yOffset;
    g_inputQueue.push(ev);
}

VERTEX_EXPORT void pojavSetGrabbing(int grabbed) {
    g_cursorGrabbed.store(grabbed != 0);
    g_primaryWindow.cursorMode = grabbed != 0 ? kGlfwCursorDisabled : kGlfwCursorNormal;
}

VERTEX_EXPORT int pojavIsGrabbing() {
    return g_cursorGrabbed.load() ? 1 : 0;
}

VERTEX_EXPORT int pojavGetCurrentFps() {
    return g_currentFps.load();
}

VERTEX_EXPORT void pojavTerminate() {
    g_pumping.store(false);
    g_primaryWindow.shouldClose = 1;
    g_inputQueue.clear();
    std::lock_guard<std::mutex> lock(g_stateMutex);
    destroyEglSurfaceLocked();
    if (g_eglDisplay != EGL_NO_DISPLAY) {
        if (g_eglContext != EGL_NO_CONTEXT) {
            eglDestroyContext(g_eglDisplay, g_eglContext);
            g_eglContext = EGL_NO_CONTEXT;
        }
        eglTerminate(g_eglDisplay);
        g_eglDisplay = EGL_NO_DISPLAY;
    }
    if (g_nativeWindow != nullptr) {
        ANativeWindow_release(g_nativeWindow);
        g_nativeWindow = nullptr;
    }
    g_initialized.store(false);
    LOGI("pojavTerminate completed");
}

// ---- Standard GLFW 3.3 C API Entries for LWJGL ----

VERTEX_EXPORT int glfwInit() {
    g_startTimeSeconds = monotonicSeconds();
    g_fpsLastSampleTime = g_startTimeSeconds;
    g_fpsFrameCounter = 0;
    g_primaryWindow.shouldClose = 0;
    g_initialized.store(true);
    pojavStartPumping();
    return 1;
}

VERTEX_EXPORT void glfwTerminate() {
    pojavTerminate();
}

VERTEX_EXPORT void glfwDefaultWindowHints() {}
VERTEX_EXPORT void glfwWindowHint(int hint, int value) {}

VERTEX_EXPORT GLFWwindow* glfwCreateWindow(int width, int height, const char* title, GLFWmonitor* monitor, GLFWwindow* share) {
    std::lock_guard<std::mutex> lock(g_stateMutex);
    g_primaryWindow.width = g_surfaceWidth.load() > 0 ? g_surfaceWidth.load() : width;
    g_primaryWindow.height = g_surfaceHeight.load() > 0 ? g_surfaceHeight.load() : height;
    g_primaryWindow.shouldClose = 0;
    ensureEglContextLocked();
    LOGI("glfwCreateWindow(%dx%d, title=%s)", g_primaryWindow.width, g_primaryWindow.height, title ? title : "");
    return &g_primaryWindow;
}

VERTEX_EXPORT void glfwDestroyWindow(GLFWwindow* window) {
    if (window != nullptr) {
        window->shouldClose = 1;
    }
}

VERTEX_EXPORT void glfwMakeContextCurrent(GLFWwindow* window) {
    std::lock_guard<std::mutex> lock(g_stateMutex);
    if (window == nullptr) {
        if (g_eglDisplay != EGL_NO_DISPLAY) {
            eglMakeCurrent(g_eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        }
        return;
    }
    if (ensureEglContextLocked()) {
        eglMakeCurrent(g_eglDisplay, g_eglSurface, g_eglSurface, g_eglContext);
    }
}

VERTEX_EXPORT void glfwSwapBuffers(GLFWwindow* window) {
    {
        std::lock_guard<std::mutex> lock(g_stateMutex);
        if (g_eglDisplay != EGL_NO_DISPLAY && g_eglSurface != EGL_NO_SURFACE) {
            eglSwapBuffers(g_eglDisplay, g_eglSurface);
        }
    }
    g_fpsFrameCounter++;
    const double now = monotonicSeconds();
    const double elapsed = now - g_fpsLastSampleTime;
    if (elapsed >= 1.0) {
        g_currentFps.store(static_cast<int>(g_fpsFrameCounter / elapsed));
        g_fpsFrameCounter = 0;
        g_fpsLastSampleTime = now;
    }
}

VERTEX_EXPORT void glfwSwapInterval(int interval) {
    std::lock_guard<std::mutex> lock(g_stateMutex);
    if (g_eglDisplay != EGL_NO_DISPLAY) {
        eglSwapInterval(g_eglDisplay, interval);
    }
}

VERTEX_EXPORT void glfwPollEvents() {
    pojavPumpEvents();
}

VERTEX_EXPORT int glfwWindowShouldClose(GLFWwindow* window) {
    return window ? window->shouldClose : 1;
}

VERTEX_EXPORT void glfwSetWindowShouldClose(GLFWwindow* window, int value) {
    if (window) window->shouldClose = value;
}

VERTEX_EXPORT void glfwGetFramebufferSize(GLFWwindow* window, int* width, int* height) {
    if (width) *width = g_surfaceWidth.load();
    if (height) *height = g_surfaceHeight.load();
}

VERTEX_EXPORT void glfwGetWindowSize(GLFWwindow* window, int* width, int* height) {
    if (width) *width = g_surfaceWidth.load();
    if (height) *height = g_surfaceHeight.load();
}

VERTEX_EXPORT void glfwSetInputMode(GLFWwindow* window, int mode, int value) {
    if (window && mode == kGlfwCursorMode) {
        window->cursorMode = value;
        g_cursorGrabbed.store(value == kGlfwCursorDisabled);
    }
}

VERTEX_EXPORT int glfwGetInputMode(GLFWwindow* window, int mode) {
    if (window && mode == kGlfwCursorMode) {
        return window->cursorMode;
    }
    return 0;
}

VERTEX_EXPORT void glfwGetCursorPos(GLFWwindow* window, double* xpos, double* ypos) {
    if (xpos) *xpos = window ? window->cursorX : 0.0;
    if (ypos) *ypos = window ? window->cursorY : 0.0;
}

VERTEX_EXPORT void glfwSetCursorPos(GLFWwindow* window, double xpos, double ypos) {
    if (window) {
        window->cursorX = xpos;
        window->cursorY = ypos;
    }
}

VERTEX_EXPORT GLFWkeyfun glfwSetKeyCallback(GLFWwindow* window, GLFWkeyfun cb) {
    GLFWkeyfun prev = g_keyCb;
    g_keyCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWcharfun glfwSetCharCallback(GLFWwindow* window, GLFWcharfun cb) {
    GLFWcharfun prev = g_charCb;
    g_charCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWmousebuttonfun glfwSetMouseButtonCallback(GLFWwindow* window, GLFWmousebuttonfun cb) {
    GLFWmousebuttonfun prev = g_mouseBtnCb;
    g_mouseBtnCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWcursorposfun glfwSetCursorPosCallback(GLFWwindow* window, GLFWcursorposfun cb) {
    GLFWcursorposfun prev = g_cursorPosCb;
    g_cursorPosCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWscrollfun glfwSetScrollCallback(GLFWwindow* window, GLFWscrollfun cb) {
    GLFWscrollfun prev = g_scrollCb;
    g_scrollCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWframebuffersizefun glfwSetFramebufferSizeCallback(GLFWwindow* window, GLFWframebuffersizefun cb) {
    GLFWframebuffersizefun prev = g_fbSizeCb;
    g_fbSizeCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWwindowsizefun glfwSetWindowSizeCallback(GLFWwindow* window, GLFWwindowsizefun cb) {
    GLFWwindowsizefun prev = g_winSizeCb;
    g_winSizeCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWerrorfun glfwSetErrorCallback(GLFWerrorfun cb) {
    GLFWerrorfun prev = g_errorCb;
    g_errorCb = cb;
    return prev;
}

VERTEX_EXPORT GLFWmonitor* glfwGetPrimaryMonitor() {
    g_primaryMonitor.width = g_surfaceWidth.load();
    g_primaryMonitor.height = g_surfaceHeight.load();
    return &g_primaryMonitor;
}

VERTEX_EXPORT const GLFWvidmode* glfwGetVideoMode(GLFWmonitor* monitor) {
    g_videoMode.width = g_surfaceWidth.load();
    g_videoMode.height = g_surfaceHeight.load();
    return &g_videoMode;
}

VERTEX_EXPORT double glfwGetTime() {
    return monotonicSeconds() - g_startTimeSeconds;
}

VERTEX_EXPORT void glfwSetTime(double timeSeconds) {
    g_startTimeSeconds = monotonicSeconds() - timeSeconds;
}

VERTEX_EXPORT void* glfwGetProcAddress(const char* procname) {
    if (procname == nullptr) return nullptr;
    if (g_rendererHandle != nullptr) {
        if (void* sym = dlsym(g_rendererHandle, procname)) {
            return sym;
        }
    }
    if (void* eglSym = reinterpret_cast<void*>(eglGetProcAddress(procname))) {
        return eglSym;
    }
    return dlsym(RTLD_DEFAULT, procname);
}

} // extern "C"
