#include <android/native_window_jni.h>
#include <jni.h>

#include <cstdlib>
#include <string>
#include <vector>

extern "C" {
void pojavSetWindow(ANativeWindow* window, int width, int height);
void pojavUpdateWindowSize(int width, int height);
void pojavSendKey(int key, int scancode, int action, int mods);
void pojavSendChar(unsigned int codepoint);
void pojavSendMouseButton(int button, int action, int mods);
void pojavSendCursorPos(double x, double y);
void pojavSendScroll(double xOffset, double yOffset);
int pojavIsGrabbing();
int pojavGetCurrentFps();
void pojavTerminate();
}

namespace vertex {
void registerLogCallback(JNIEnv* env, jclass bridgeClass);
int launchEmbeddedJvm(
    const std::string& libJliPath,
    const std::string& workingDir,
    const std::string& rendererLibName,
    const std::vector<std::string>& jvmArgs
);
} // namespace vertex

namespace {

std::string jstringToStd(JNIEnv* env, jstring str) {
    if (str == nullptr) return "";
    const char* utf = env->GetStringUTFChars(str, nullptr);
    if (utf == nullptr) return "";
    std::string out(utf);
    env->ReleaseStringUTFChars(str, utf);
    return out;
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeSetEnv(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jKey,
    jstring jValue
) {
    const std::string key = jstringToStd(env, jKey);
    const std::string value = jstringToStd(env, jValue);
    if (!key.empty()) {
        setenv(key.c_str(), value.c_str(), 1);
    }
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeBindSurface(
    JNIEnv* env,
    jobject /* thiz */,
    jobject jSurface,
    jint width,
    jint height
) {
    ANativeWindow* window = jSurface != nullptr ? ANativeWindow_fromSurface(env, jSurface) : nullptr;
    pojavSetWindow(window, static_cast<int>(width), static_cast<int>(height));
    if (window != nullptr) {
        ANativeWindow_release(window);
    }
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeReleaseSurface(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    pojavSetWindow(nullptr, 0, 0);
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeUpdateSurfaceSize(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint width,
    jint height
) {
    pojavUpdateWindowSize(static_cast<int>(width), static_cast<int>(height));
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeSendKey(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint key,
    jint scancode,
    jint action,
    jint mods
) {
    pojavSendKey(key, scancode, action, mods);
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeSendChar(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint codepoint
) {
    pojavSendChar(static_cast<unsigned int>(codepoint));
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeSendMouseButton(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint button,
    jint action,
    jint mods
) {
    pojavSendMouseButton(button, action, mods);
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeSendCursorPos(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jdouble x,
    jdouble y
) {
    pojavSendCursorPos(x, y);
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeSendScroll(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jdouble xOffset,
    jdouble yOffset
) {
    pojavSendScroll(xOffset, yOffset);
}

JNIEXPORT jboolean JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeIsCursorGrabbed(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    return pojavIsGrabbing() != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeGetFps(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    return static_cast<jint>(pojavGetCurrentFps());
}

JNIEXPORT void JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeRequestShutdown(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    pojavTerminate();
}

JNIEXPORT jint JNICALL
Java_com_xrezt_vertexlauncher_launcher_nativebridge_VertexNativeBridge_nativeLaunchJvm(
    JNIEnv* env,
    jobject thiz,
    jstring jLibJliPath,
    jstring jWorkingDir,
    jstring jRendererLib,
    jobjectArray jArgs
) {
    jclass clazz = env->GetObjectClass(thiz);
    vertex::registerLogCallback(env, clazz);
    env->DeleteLocalRef(clazz);

    const std::string libJliPath = jstringToStd(env, jLibJliPath);
    const std::string workingDir = jstringToStd(env, jWorkingDir);
    const std::string rendererLib = jstringToStd(env, jRendererLib);

    std::vector<std::string> args;
    if (jArgs != nullptr) {
        const jsize len = env->GetArrayLength(jArgs);
        args.reserve(static_cast<size_t>(len));
        for (jsize i = 0; i < len; ++i) {
            auto elem = reinterpret_cast<jstring>(env->GetObjectArrayElement(jArgs, i));
            args.push_back(jstringToStd(env, elem));
            if (elem != nullptr) {
                env->DeleteLocalRef(elem);
            }
        }
    }

    return static_cast<jint>(vertex::launchEmbeddedJvm(libJliPath, workingDir, rendererLib, args));
}

} // extern "C"
