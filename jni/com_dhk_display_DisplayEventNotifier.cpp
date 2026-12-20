/*
 * Display Hot Keys
 * Copyright © 2024-2026 Jonathan R. Miller
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of version 3 of the GNU
 * General Public License as published by the Free Software Foundation, together with the additional terms under section
 * 7 of that License in ADDITIONAL_TERMS.txt.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License and the additional terms along with this program in
 * LICENSE.txt and ADDITIONAL_TERMS.txt. If not, see <https://www.gnu.org/licenses/>.
 */
#include "com_dhk_display_DisplayEventNotifier.h"
#include "DisplayConfig.h"

#include <algorithm>
#include <atomic>
#include <cctype>
#include <chrono>
#include <dbt.h>
#include <jni.h>
#include <string>
#include <thread>
#include <vector>
#include <windows.h>

using namespace std;

static void runNotifierThread();
LRESULT CALLBACK handleNotifierEvents(HWND windowHandle, UINT message, WPARAM eventType, LPARAM eventData);
static void invokeCallback(jmethodID methodId);
static bool processPotentialDisplayChange();
static vector<string> normalizeSignatures(const vector<string> &rawSignatures);
static chrono::steady_clock::time_point findNextCheckTime();

/**
 * Registered window class name for the hidden message window.
 */
static const wchar_t NOTIFIER_CLASS_NAME[] = L"DHK_DisplayEventNotifier_MessageWindow";

/**
 * Windows-universal monitor device interface class GUID (GUID_DEVINTERFACE_MONITOR), identical on every machine and OS
 * version. Used only as the RegisterDeviceNotification class filter for monitor DBT_DEVICEARRIVAL /
 * DBT_DEVICEREMOVECOMPLETE events. Kept as a literal because MinGW-w64 headers do not define the named constant.
 */
static constexpr GUID MONITOR_DEVICE_INTERFACE_GUID = {
    0xe6f07b5f, 0xee97, 0x4a90, {0xb0, 0x76, 0x33, 0xf5, 0x7b, 0xf4, 0xea, 0xa7}};

/**
 * Debounce interval (ms) limiting how often the callback fires, even after stabilization.
 */
static constexpr long DEBOUNCE_MS = 200;

/**
 * Polling interval (ms) for querying visible display paths, balancing CPU usage against responsiveness.
 */
static constexpr long POLL_INTERVAL_MS = 400;

/**
 * Stabilization interval (ms) the display configuration must stay unchanged before firing the callback.
 */
static constexpr long STABILIZATION_MS = 600;

/**
 * Global JavaVM pointer used to attach native threads when invoking callbacks.
 */
static JavaVM *jvm = nullptr;

/**
 * Atomic flag indicating whether the message loop thread should continue running.
 */
static atomic_bool notifierRunning(false);

/**
 * Global reference to the registered notifier instance used for callbacks from native code.
 */
static jobject displayEventNotifierGlobalRef = nullptr;

/**
 * Cached method ID for the onNativeNotify() callback.
 */
static jmethodID onNativeNotifyMethodId = nullptr;

/**
 * Cached method ID for the onShellRestart() callback; null when the method is unavailable.
 */
static jmethodID onShellRestartMethodId = nullptr;

/**
 * Cached method ID for the onWorkingAreaChange() callback; null when the method is unavailable.
 */
static jmethodID onWorkingAreaChangeMethodId = nullptr;

/**
 * Thread that runs the Windows message loop and polling logic.
 */
static thread notifierThread;

/**
 * Hidden message window used to receive broadcasts such as WM_DEVICECHANGE, WM_DISPLAYCHANGE, and WM_SETTINGCHANGE.
 */
static HWND notifierWindow = NULL;

/**
 * Whether the window class was registered, so it can be unregistered at shutdown.
 */
static atomic_bool notifierClassRegistered(false);

/**
 * Handle returned by RegisterDeviceNotification for monitor device interface notifications.
 */
static HDEVNOTIFY deviceNotificationHandle = NULL;

/**
 * Registered id of the "TaskbarCreated" broadcast the shell sends.
 */
static UINT taskbarCreatedMessage = 0;

/**
 * Timestamp of the last notification, used for debounce logic.
 */
static chrono::steady_clock::time_point lastNotifyTime;

/**
 * Timestamp of the last poll of the display configuration, used to control polling frequency.
 */
static chrono::steady_clock::time_point lastPollTime;

/**
 * Last-known visible display signatures (stable ID plus resolution, refresh rate, DPI scale, scaling mode, rotation,
 * position, and display number) used to detect real configuration changes, even when the visible set is unchanged.
 */
static vector<string> lastVisibleSignatures;

/**
 * Cached normalized version of lastVisibleSignatures to avoid re-normalizing repeatedly.
 */
static vector<string> lastNormalizedSignatures;

/**
 * Whether a detected signature change still awaits notification, so a configuration that settles back on the
 * last-notified state (a round trip) still notifies once instead of being suppressed as a repeat.
 */
static bool notificationPending = false;

/**
 * Timestamp of the last time the visible display ID set changed, used for stabilization logic.
 */
static chrono::steady_clock::time_point lastStateChangeTime;

/**
 * Called when the native library is loaded. Caches the JavaVM pointer for attaching native threads to invoke callbacks.
 *
 * @param vm
 *            - The JavaVM pointer
 * @param reserved
 *            - Reserved for future use
 *
 * @return The JNI version supported by this library
 */
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) reserved;
    jvm = vm;

    return JNI_VERSION_1_6;
}

/**
 * Starts native display event notifications. Stores a global reference to the registered notifier instance, resolves
 * the onNativeNotify callback and the optional onShellRestart and onWorkingAreaChange callbacks, and launches the
 * message loop thread. Performs basic JNI error checks and does not start the thread if setup fails.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 */
extern "C" JNIEXPORT void JNICALL Java_com_dhk_display_DisplayEventNotifier_nativeStart(JNIEnv *env, jobject obj) {
    if (notifierRunning.load()) {
        return;
    }

    // Create a global ref and validate it
    jobject globalRef = env->NewGlobalRef(obj);

    if (!globalRef) {
        return;
    }

    jclass notifierClass = env->GetObjectClass(obj);

    if (!notifierClass) {
        env->DeleteGlobalRef(globalRef);
        return;
    }

    jmethodID nativeNotifyMethodId = env->GetMethodID(notifierClass, "onNativeNotify", "()V");

    if (!nativeNotifyMethodId) {
        env->DeleteGlobalRef(globalRef);
        return;
    }

    // The shell-restart callback is optional; a null id simply skips it while the display-change callback still fires
    jmethodID shellRestartMethodId = env->GetMethodID(notifierClass, "onShellRestart", "()V");

    if (!shellRestartMethodId) {
        env->ExceptionClear();
    }

    // The working area callback is optional in the same way, so a null id simply skips it
    jmethodID workingAreaChangeMethodId = env->GetMethodID(notifierClass, "onWorkingAreaChange", "()V");

    if (!workingAreaChangeMethodId) {
        env->ExceptionClear();
    }

    // All JNI setup succeeded; commit to globals and start thread
    displayEventNotifierGlobalRef = globalRef;
    onNativeNotifyMethodId = nativeNotifyMethodId;
    onShellRestartMethodId = shellRestartMethodId;
    onWorkingAreaChangeMethodId = workingAreaChangeMethodId;

    notifierRunning.store(true);
    notifierThread = thread(runNotifierThread);
}

/**
 * Stops native display event notifications, shuts down the message loop thread, and releases the global reference.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 */
extern "C" JNIEXPORT void JNICALL Java_com_dhk_display_DisplayEventNotifier_nativeStop(JNIEnv *env, jobject obj) {
    (void) obj;

    if (!notifierRunning.load()) {
        return;
    }

    notifierRunning.store(false);

    if (notifierWindow) {
        PostMessage(notifierWindow, WM_QUIT, 0, 0);
    }

    if (notifierThread.joinable()) {
        notifierThread.join();
    }

    if (displayEventNotifierGlobalRef) {
        env->DeleteGlobalRef(displayEventNotifierGlobalRef);
        displayEventNotifierGlobalRef = NULL;
    }

    onNativeNotifyMethodId = nullptr;
    onShellRestartMethodId = nullptr;
    onWorkingAreaChangeMethodId = nullptr;
}

/**
 * Called when the native library is unloaded. Releases global references and clears the JVM pointer to avoid leaks.
 */
extern "C" JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved) {
    (void) vm;
    (void) reserved;

    // Ensure the notifier is stopped and resources are released
    notifierRunning.store(false);

    if (notifierWindow) {
        PostMessage(notifierWindow, WM_QUIT, 0, 0);
    }

    if (notifierThread.joinable()) {
        notifierThread.join();
    }

    // Delete global ref if present
    if (displayEventNotifierGlobalRef && jvm) {
        JNIEnv *env = nullptr;

        if (jvm->GetEnv((void **) &env, JNI_VERSION_1_6) == JNI_OK && env) {
            env->DeleteGlobalRef(displayEventNotifierGlobalRef);
        }

        displayEventNotifierGlobalRef = NULL;
    }

    onNativeNotifyMethodId = nullptr;
    onShellRestartMethodId = nullptr;
    onWorkingAreaChangeMethodId = nullptr;
    jvm = nullptr;
}

/**
 * Message loop runner executed on a dedicated thread. Creates a hidden top-level window to receive WM_DISPLAYCHANGE,
 * WM_DEVICECHANGE, WM_SETTINGCHANGE, and the shell's TaskbarCreated broadcasts, registers for monitor device interface
 * notifications, and periodically polls the visible display configuration via queryVisibleDisplaySignatures().
 */
static void runNotifierThread() {
    WNDCLASSW windowClass = {};
    windowClass.lpfnWndProc = handleNotifierEvents;
    windowClass.hInstance = GetModuleHandleW(NULL);
    windowClass.lpszClassName = NOTIFIER_CLASS_NAME;

    if (RegisterClassW(&windowClass) != 0) {
        notifierClassRegistered.store(true);
    }

    notifierWindow =
        CreateWindowExW(0, NOTIFIER_CLASS_NAME, L"", 0, 0, 0, 0, 0, NULL, NULL, GetModuleHandleW(NULL), NULL);

    if (!notifierWindow) {
        // If window creation failed, ensure we unregister class if we registered it
        if (notifierClassRegistered.load()) {
            UnregisterClassW(NOTIFIER_CLASS_NAME, GetModuleHandleW(NULL));
            notifierClassRegistered.store(false);
        }

        return;
    }

    DEV_BROADCAST_DEVICEINTERFACE_W notificationFilter;
    SecureZeroMemory(&notificationFilter, sizeof(notificationFilter));
    notificationFilter.dbcc_size = sizeof(notificationFilter);
    notificationFilter.dbcc_devicetype = DBT_DEVTYP_DEVICEINTERFACE;
    notificationFilter.dbcc_classguid = MONITOR_DEVICE_INTERFACE_GUID;

    deviceNotificationHandle =
        RegisterDeviceNotificationW(notifierWindow, &notificationFilter, DEVICE_NOTIFY_WINDOW_HANDLE);

    // The shell broadcasts this registered message to top-level windows when it is recreated (explorer.exe restart)
    taskbarCreatedMessage = RegisterWindowMessageW(L"TaskbarCreated");

    /*
     * The app runs elevated, so UIPI would drop this broadcast from the lower-integrity shell by default. Allow the
     * specific message through the per-window filter so the restart is still delivered
     */
    if (taskbarCreatedMessage != 0) {
        ChangeWindowMessageFilterEx(notifierWindow, taskbarCreatedMessage, MSGFLT_ALLOW, NULL);
    }

    // The shell broadcasts the working area change of a moved or resized task bar, which UIPI would drop the same way
    ChangeWindowMessageFilterEx(notifierWindow, WM_SETTINGCHANGE, MSGFLT_ALLOW, NULL);

    // Initialize timers so first notify is not blocked by debounce or poll
    lastNotifyTime = chrono::steady_clock::now() - chrono::milliseconds(DEBOUNCE_MS);
    lastPollTime = chrono::steady_clock::now() - chrono::milliseconds(POLL_INTERVAL_MS);

    try {
        lastVisibleSignatures = queryVisibleDisplaySignatures();
    } catch (...) {
        lastVisibleSignatures.clear();
    }

    // Cache normalized initial state and avoid notifying on startup
    lastNormalizedSignatures = normalizeSignatures(lastVisibleSignatures);
    notificationPending = false;

    lastStateChangeTime = chrono::steady_clock::now();

    MSG message;

    while (notifierRunning.load()) {
        // Process all pending messages first
        while (PeekMessage(&message, NULL, 0, 0, PM_REMOVE)) {
            if (message.message == WM_QUIT) {
                notifierRunning.store(false);
                break;
            }

            TranslateMessage(&message);
            DispatchMessage(&message);
        }

        // A stop request ends the loop at once instead of waiting out another check
        if (!notifierRunning.load()) {
            break;
        }

        // Poll at a modest interval, and check a pending change the moment it can have settled
        auto now = chrono::steady_clock::now();

        if (now >= findNextCheckTime()) {
            processPotentialDisplayChange();
            lastPollTime = now;
        }

        /*
         * Sleep until the next check, waking at once for any message, so a stop request is answered immediately and an
         * unchanged display configuration costs no wake-ups between polls
         */
        auto waitMs = chrono::ceil<chrono::milliseconds>(findNextCheckTime() - chrono::steady_clock::now()).count();
        MsgWaitForMultipleObjectsEx(0, nullptr, (DWORD) max<long long>(waitMs, 0), QS_ALLINPUT, MWMO_INPUTAVAILABLE);
    }

    // Cleanup resources deterministically
    if (notifierWindow) {
        DestroyWindow(notifierWindow);
        notifierWindow = NULL;
    }

    if (deviceNotificationHandle) {
        UnregisterDeviceNotification(deviceNotificationHandle);
        deviceNotificationHandle = NULL;
    }

    if (notifierClassRegistered.load()) {
        UnregisterClassW(NOTIFIER_CLASS_NAME, GetModuleHandleW(NULL));
        notifierClassRegistered.store(false);
    }
}

/**
 * Window procedure for the hidden message window. Handles display arrival/removal and display change broadcasts,
 * forwarding meaningful changes through the common display-change processing logic, and forwards the shell's
 * TaskbarCreated broadcast and working area changes as their own callbacks.
 *
 * @param windowHandle
 *            - The handle to the hidden message window
 * @param message
 *            - The message identifier
 * @param eventType
 *            - The WPARAM event type
 * @param eventData
 *            - The LPARAM event data
 *
 * @return The result of message processing
 */
LRESULT CALLBACK handleNotifierEvents(HWND windowHandle, UINT message, WPARAM eventType, LPARAM eventData) {
    // The registered TaskbarCreated id is resolved at runtime, so it cannot be a switch case
    if (taskbarCreatedMessage != 0 && message == taskbarCreatedMessage) {
        invokeCallback(onShellRestartMethodId);

        return 0;
    }

    switch (message) {
    case WM_DEVICECHANGE: {
        if (eventType == DBT_DEVICEARRIVAL || eventType == DBT_DEVICEREMOVECOMPLETE) {
            DEV_BROADCAST_HDR *broadcastHeader = (DEV_BROADCAST_HDR *) eventData;

            if (broadcastHeader != NULL && broadcastHeader->dbch_devicetype == DBT_DEVTYP_DEVICEINTERFACE) {
                processPotentialDisplayChange();
            }
        }

        return 0;
    }

    case WM_DISPLAYCHANGE:
        processPotentialDisplayChange();
        return 0;

    case WM_SETTINGCHANGE:
        // Only a working area change matters, which the shell reports when the task bar moves, resizes, or auto-hides
        if (eventType == SPI_SETWORKAREA) {
            invokeCallback(onWorkingAreaChangeMethodId);

            // The task bar also resizes right after a DPI scale change, so the change is caught here before any poll
            processPotentialDisplayChange();
        }

        return 0;

    case WM_DESTROY:
        PostQuitMessage(0);
        return 0;

    default:
        return DefWindowProcW(windowHandle, message, eventType, eventData);
    }
}

/**
 * Invokes a cached no-argument callback on the registered notifier instance, attaching the current thread to the JVM if
 * necessary and detaching it when done. A null method id is ignored so an unavailable callback is safe.
 *
 * @param methodId
 *            - The cached method id to invoke, or null to do nothing
 */
static void invokeCallback(jmethodID methodId) {
    if (!jvm || !displayEventNotifierGlobalRef || !methodId) {
        return;
    }

    JNIEnv *env = nullptr;
    bool attachedToJvm = false;
    jint getEnvResult = jvm->GetEnv((void **) &env, JNI_VERSION_1_6);

    if (getEnvResult == JNI_EDETACHED) {
        if (jvm->AttachCurrentThread((void **) &env, nullptr) != 0) {
            return;
        }

        attachedToJvm = true;
    } else if (getEnvResult != JNI_OK) {
        return;
    }

    // Re-check the global ref after attaching
    if (!displayEventNotifierGlobalRef) {
        if (attachedToJvm) {
            jvm->DetachCurrentThread();
        }

        return;
    }

    env->CallVoidMethod(displayEventNotifierGlobalRef, methodId);

    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
    }

    if (attachedToJvm) {
        jvm->DetachCurrentThread();
    }
}

/**
 * Runs the common stabilization, debounce, query, and compare logic shared by event-driven notifications
 * (WM_DEVICECHANGE, WM_DISPLAYCHANGE) and periodic polling. It compares the current visible display signatures to the
 * last-known set, records the new state and timestamp without notifying when they differ, checks that an unchanged set
 * has stayed stable for STABILIZATION_MS, and fires the callback exactly once per real change when stable and
 * debounced.
 *
 * @return Whether a real display configuration change was detected and the callback was fired
 */
static bool processPotentialDisplayChange() {
    auto now = chrono::steady_clock::now();
    vector<string> currentVisibleSignatures;

    try {
        currentVisibleSignatures = queryVisibleDisplaySignatures();
    } catch (...) {
        currentVisibleSignatures.clear();
    }

    // Normalize once and reuse
    auto normalizedCurrent = normalizeSignatures(currentVisibleSignatures);

    // If normalized differs from lastNormalizedSignatures, update state and reset stabilization timer
    if (normalizedCurrent != lastNormalizedSignatures) {
        // Neither local is read after this branch returns, so move instead of copying into the cache fields
        lastVisibleSignatures = std::move(currentVisibleSignatures);
        lastNormalizedSignatures = std::move(normalizedCurrent);
        lastStateChangeTime = now;

        // Mark the change so the settle notifies even when the configuration lands back on the last-notified state
        notificationPending = true;

        return false;
    }

    // At this point normalizedCurrent == lastNormalizedSignatures, so check stabilization
    auto elapsedSinceStateChange = chrono::duration_cast<chrono::milliseconds>(now - lastStateChangeTime).count();

    if (elapsedSinceStateChange < STABILIZATION_MS) {
        return false;
    }

    // Debounce check to ensure we don't notify too frequently
    auto elapsedSinceLastNotify = chrono::duration_cast<chrono::milliseconds>(now - lastNotifyTime).count();

    if (elapsedSinceLastNotify < DEBOUNCE_MS) {
        return false;
    }

    // Suppress re-notifying a stable configuration the callback already reported
    if (!notificationPending) {
        return false;
    }

    /*
     * Update lastNotifyTime before invoking the callback so elapsed calculations remain consistent even if the
     * callback blocks briefly
     */
    lastNotifyTime = now;
    invokeCallback(onNativeNotifyMethodId);

    notificationPending = false;

    return true;
}

/**
 * Normalizes a signature list by trimming whitespace from each entry and sorting the result so comparisons are
 * order-insensitive.
 *
 * @param rawSignatures
 *            - The signature strings to normalize (trim + sort)
 *
 * @return A new vector of the trimmed, sorted signatures
 */
static vector<string> normalizeSignatures(const vector<string> &rawSignatures) {
    vector<string> normalizedIds;
    normalizedIds.reserve(rawSignatures.size());

    for (const auto &id : rawSignatures) {
        // Compute the trim bounds and build each result once, avoiding a full copy plus front-erase shifting
        size_t begin = 0;
        size_t end = id.size();

        while (begin < end && isspace((unsigned char) id[begin])) {
            begin++;
        }

        while (end > begin && isspace((unsigned char) id[end - 1])) {
            end--;
        }

        normalizedIds.emplace_back(id, begin, end - begin);
    }

    sort(normalizedIds.begin(), normalizedIds.end());

    return normalizedIds;
}

/**
 * Returns when the display configuration is next checked, which is the next poll, or sooner when a pending change can
 * have settled first. A pending change also waits out the debounce, so a check never repeats before it can notify.
 *
 * @return The time of the next check
 */
static chrono::steady_clock::time_point findNextCheckTime() {
    auto nextPollTime = lastPollTime + chrono::milliseconds(POLL_INTERVAL_MS);

    if (!notificationPending) {
        return nextPollTime;
    }

    auto settleTime = max(lastStateChangeTime + chrono::milliseconds(STABILIZATION_MS),
                          lastNotifyTime + chrono::milliseconds(DEBOUNCE_MS));

    return min(nextPollTime, settleTime);
}
