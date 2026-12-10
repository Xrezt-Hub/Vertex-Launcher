#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <unistd.h>

#include <atomic>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#define LOG_TAG "VertexJVM"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" {
void pojavSetRendererLibrary(const char* libPath);
void pojavStartPumping();
void pojavTerminate();
}

typedef int (*JLI_Launch_func)(
    int argc,
    char** argv,
    int jargc,
    const char** jargv,
    int appclassc,
    const char** appclassv,
    const char* fullversion,
    const char* dotversion,
    const char* pname,
    const char* lname,
    jboolean javaargs,
    jboolean cpwildcard,
    jboolean javaw,
    jint ergo
);

namespace vertex {

namespace {

int g_stdoutPipe[2] = {-1, -1};
std::atomic<bool> g_logThreadRunning{false};
pthread_t g_logThread{};
JavaVM* g_androidVm = nullptr;
jclass g_bridgeClass = nullptr;
jmethodID g_onNativeLogMethod = nullptr;

void emitLogLineToKotlin(const std::string& line) {
    LOGI("%s", line.c_str());
    if (g_androidVm == nullptr || g_bridgeClass == nullptr || g_onNativeLogMethod == nullptr) {
        return;
    }
    JNIEnv* env = nullptr;
    bool attached = false;
    if (g_androidVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_androidVm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            return;
        }
        attached = true;
    }
    jstring jLine = env->NewStringUTF(line.c_str());
    if (jLine != nullptr) {
        env->CallStaticVoidMethod(g_bridgeClass, g_onNativeLogMethod, jLine);
        env->DeleteLocalRef(jLine);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    if (attached) {
        g_androidVm->DetachCurrentThread();
    }
}

void* logReaderThread(void*) {
    char buf[1024];
    std::string pending;
    while (g_logThreadRunning.load()) {
        const ssize_t n = read(g_stdoutPipe[0], buf, sizeof(buf) - 1);
        if (n <= 0) break;
        buf[n] = '\0';
        pending.append(buf, static_cast<size_t>(n));
        size_t pos = 0;
        while ((pos = pending.find('\n')) != std::string::npos) {
            std::string line = pending.substr(0, pos);
            if (!line.empty() && line.back() == '\r') {
                line.pop_back();
            }
            if (!line.empty()) {
                emitLogLineToKotlin(line);
            }
            pending.erase(0, pos + 1);
        }
    }
    if (!pending.empty()) {
        emitLogLineToKotlin(pending);
    }
    return nullptr;
}

void startStdioRedirect() {
    if (g_logThreadRunning.exchange(true)) return;
    if (pipe(g_stdoutPipe) != 0) {
        g_logThreadRunning.store(false);
        return;
    }
    dup2(g_stdoutPipe[1], STDOUT_FILENO);
    dup2(g_stdoutPipe[1], STDERR_FILENO);
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IOLBF, 0);
    pthread_create(&g_logThread, nullptr, logReaderThread, nullptr);
}

} // namespace

void registerLogCallback(JNIEnv* env, jclass bridgeClass) {
    if (g_androidVm == nullptr) {
        env->GetJavaVM(&g_androidVm);
    }
    if (g_bridgeClass == nullptr) {
        g_bridgeClass = reinterpret_cast<jclass>(env->NewGlobalRef(bridgeClass));
        g_onNativeLogMethod = env->GetStaticMethodID(
            g_bridgeClass,
            "onNativeLogLine",
            "(Ljava/lang/String;)V"
        );
    }
}

int launchEmbeddedJvm(
    const std::string& libJliPath,
    const std::string& workingDir,
    const std::string& rendererLibName,
    const std::vector<std::string>& jvmArgs
) {
    startStdioRedirect();

    if (!workingDir.empty()) {
        if (chdir(workingDir.c_str()) != 0) {
            LOGE("Failed to chdir to %s", workingDir.c_str());
        }
    }

    // Preload GLFW bridge and renderer library globally so LWJGL resolves every symbol cleanly
    dlopen("libvertex_glfw.so", RTLD_NOW | RTLD_GLOBAL);
    if (!rendererLibName.empty()) {
        pojavSetRendererLibrary(rendererLibName.c_str());
    }
    pojavStartPumping();

    void* jliHandle = dlopen(libJliPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (jliHandle == nullptr) {
        const char* err = dlerror();
        emitLogLineToKotlin(std::string("[VertexJVM] dlopen failed for ") + libJliPath + ": " + (err ? err : "unknown"));
        return -101;
    }

    auto jliLaunch = reinterpret_cast<JLI_Launch_func>(dlsym(jliHandle, "JLI_Launch"));
    if (jliLaunch == nullptr) {
        const char* err = dlerror();
        emitLogLineToKotlin(std::string("[VertexJVM] dlsym(JLI_Launch) failed: ") + (err ? err : "unknown"));
        return -102;
    }

    std::vector<char*> argv;
    argv.reserve(jvmArgs.size() + 1);
    for (const auto& arg : jvmArgs) {
        argv.push_back(strdup(arg.c_str()));
    }
    argv.push_back(nullptr);

    emitLogLineToKotlin("[VertexJVM] Invoking JLI_Launch with " + std::to_string(jvmArgs.size()) + " arguments...");

    const int exitCode = jliLaunch(
        static_cast<int>(jvmArgs.size()),
        argv.data(),
        0,
        nullptr,
        0,
        nullptr,
        "1.8.0-vertex",
        "1.8",
        "java",
        "java",
        JNI_FALSE,
        JNI_FALSE,
        JNI_FALSE,
        0
    );

    for (char* ptr : argv) {
        if (ptr != nullptr) free(ptr);
    }

    emitLogLineToKotlin("[VertexJVM] JLI_Launch returned exit code " + std::to_string(exitCode));
    return exitCode;
}

} // namespace vertex
