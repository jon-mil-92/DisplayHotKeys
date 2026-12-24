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
#include "com_dhk_display_GetDisplay.h"
#include "ActiveDisplaySettings.h"
#include "DisplayConfig.h"

#include <cstdint>
#include <dxgi.h>
#include <jni.h>
#include <map>
#include <string>
#include <unordered_set>
#include <utility>
#include <vector>
#include <windows.h>

using namespace std;

static wstring copyWideString(JNIEnv *env, jstring javaString);
static wstring findGdiDeviceName(const wstring &devicePath);
static int findEnumDisplayDevicesIndex(const wstring &devicePath);
static vector<ModeInfo> queryOutputModes(const wstring &gdiDeviceName);
static void collectOutputModes(IDXGIOutput *output, vector<ModeInfo> &modes);
static void addCustomResolutionRefreshRates(vector<ModeInfo> &modes, map<long long, pair<int, int>> &canonicalRates);
static long long buildRateKey(int refreshNumerator, int refreshDenominator);
static vector<ModeInfo> buildUniqueModes(const vector<ModeInfo> &modes,
                                         const map<long long, pair<int, int>> &canonicalRates);
static jintArray newJavaIntArray(JNIEnv *env, const vector<int> &values);
static jobjectArray newJavaStringArray(JNIEnv *env, const vector<wstring> &strings);
static vector<wstring> copyWideStrings(JNIEnv *env, jobjectArray strings);
static ActiveDisplaySettings readActiveDisplaySettings(const DISPLAYCONFIG_PATH_INFO &path,
                                                       const DISPLAYCONFIG_SOURCE_MODE &sourceMode,
                                                       const vector<DISPLAYCONFIG_MODE_INFO> &modes,
                                                       const DisplayConfig &databaseConfig);
static jint readDpiScalePercentage(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo);
static jint toScalingModeIndex(DISPLAYCONFIG_SCALING scaling);
static int toOrientationIndex(DISPLAYCONFIG_ROTATION rotation);
static int readHdrState(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo);

/**
 * Number of integer fields packed per mode in the flat queryDisplayModes result: width, height, refresh-rate numerator,
 * and refresh-rate denominator.
 */
static const jsize MODE_FIELD_COUNT = 4;

/**
 * Number of integer fields packed per display in the flat queryActiveDisplaySettings result, which is one per field of
 * ActiveDisplaySettings in declaration order.
 */
static const jsize ACTIVE_DISPLAY_FIELD_COUNT = 10;

/**
 * Number of modes a display's mode list is first read with room for, which is about twice what a display with many
 * custom resolutions reports. A longer list is still read in full.
 */
static constexpr UINT INITIAL_MODE_CAPACITY = 2048;

/**
 * Enumerates the supported display modes for the given display, reading each mode's exact rational refresh rate from
 * the matching DXGI output so no truncated integer rate is ever used, then augmenting GPU-scaled custom resolutions
 * with the panel rates DXGI omits. The returned modes are de-duplicated in first-seen order.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 * @param devicePath
 *            - The device path of the display to enumerate modes for
 *
 * @return A flat int array of {width, height, refreshNumerator, refreshDenominator} per mode, an empty array if none,
 *         or null on unrecoverable native failure
 */
JNIEXPORT jintArray JNICALL Java_com_dhk_display_GetDisplay_queryDisplayModes(JNIEnv *env, jobject obj,
                                                                              jstring devicePath) {
    (void) obj;

    if (devicePath == nullptr) {
        return nullptr;
    }

    wstring gdiDeviceName = findGdiDeviceName(copyWideString(env, devicePath));
    vector<ModeInfo> modes;

    if (!gdiDeviceName.empty()) {
        modes = queryOutputModes(gdiDeviceName);
    }

    // Fill GPU-scaled custom resolutions with the panel rates DXGI omits, capturing the canonical rational per rate
    map<long long, pair<int, int>> canonicalRates;
    addCustomResolutionRefreshRates(modes, canonicalRates);

    vector<ModeInfo> uniqueModes = buildUniqueModes(modes, canonicalRates);

    // Marshal the modes as one flat int array of records, so the JNI boundary stays primitive and each rate exact
    vector<int> records;
    records.reserve(uniqueModes.size() * MODE_FIELD_COUNT);

    for (const ModeInfo &mode : uniqueModes) {
        records.push_back(mode.width);
        records.push_back(mode.height);
        records.push_back(mode.refreshNumerator);
        records.push_back(mode.refreshDenominator);
    }

    return newJavaIntArray(env, records);
}

/**
 * Gets the device path, friendly name, output, Windows Display Settings number, and orientation of each visible display
 * from a single query, so they always describe the same displays.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 *
 * @return An Object[] of a String[] of device paths, a String[] of names, an int[] of outputs, an int[] of numbers,
 *         and an int[] of orientations (1 = Landscape, 2 = Portrait, etc.), in number order, or null on failure
 */
JNIEXPORT jobjectArray JNICALL Java_com_dhk_display_GetDisplay_queryVisibleDisplays(JNIEnv *env, jobject obj) {
    (void) obj;
    vector<wstring> devicePaths;
    vector<wstring> displayNames;
    vector<int> outputs;
    vector<int> numbers;
    vector<int> orientations;

    for (const VisibleDisplay &display : queryVisibleDisplays()) {
        const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo = display.path.targetInfo;

        devicePaths.push_back(display.targetName.monitorDevicePath);
        displayNames.push_back(display.targetName.monitorFriendlyDeviceName);
        numbers.push_back(display.number);
        orientations.push_back((int) targetInfo.rotation);

        // An output is identified by its adapter's LUID and its target ID on that adapter
        outputs.push_back((int) targetInfo.adapterId.LowPart);
        outputs.push_back((int) targetInfo.adapterId.HighPart);
        outputs.push_back((int) targetInfo.id);
    }

    jobjectArray javaDevicePaths = newJavaStringArray(env, devicePaths);
    jobjectArray javaDisplayNames = newJavaStringArray(env, displayNames);

    if (javaDevicePaths == nullptr || javaDisplayNames == nullptr) {
        return nullptr;
    }

    jclass objectClass = env->FindClass("java/lang/Object");

    if (objectClass == nullptr) {
        return nullptr;
    }

    jobjectArray visibleDisplays = env->NewObjectArray(5, objectClass, nullptr);

    if (visibleDisplays == nullptr) {
        return nullptr;
    }

    env->SetObjectArrayElement(visibleDisplays, 0, javaDevicePaths);
    env->SetObjectArrayElement(visibleDisplays, 1, javaDisplayNames);
    env->SetObjectArrayElement(visibleDisplays, 2, newJavaIntArray(env, outputs));
    env->SetObjectArrayElement(visibleDisplays, 3, newJavaIntArray(env, numbers));
    env->SetObjectArrayElement(visibleDisplays, 4, newJavaIntArray(env, orientations));

    return visibleDisplays;
}

/**
 * Computes the DPI scale percentages Windows supports for the given resolution, capping the maximum so the effective
 * resolution stays usable. Derives the set directly so a not-yet-applied resolution can report its scales without a
 * mode change, since Windows reports the live range only for the applied resolution.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 * @param width
 *            - The horizontal resolution to compute supported DPI scale percentages for
 * @param height
 *            - The vertical resolution to compute supported DPI scale percentages for
 *
 * @return An int[] of supported DPI scale percentages (always at least {100}), or null on native failure
 */
JNIEXPORT jintArray JNICALL Java_com_dhk_display_GetDisplay_querySupportedDpiScalePercentages(JNIEnv *env, jobject obj,
                                                                                              jint width, jint height) {
    (void) obj;

    // Compare against the long and short edges so the supported set does not depend on orientation
    int32_t longEdge = (width >= height) ? width : height;
    int32_t shortEdge = (width >= height) ? height : width;

    vector<int> supported;
    supported.reserve(DPI_SCALE_PERCENTAGE_COUNT);

    for (int32_t i = 0; i < DPI_SCALE_PERCENTAGE_COUNT; i++) {
        int32_t percentage = DPI_SCALE_PERCENTAGES[i];
        int32_t effectiveLong = longEdge * 100 / percentage;
        int32_t effectiveShort = shortEdge * 100 / percentage;

        // Index 0 (100%) is always supported and percentages ascend, so stop at the first one that does not fit
        if (i == 0 || (effectiveLong >= MIN_EFFECTIVE_LONG_EDGE && effectiveShort >= MIN_EFFECTIVE_SHORT_EDGE)) {
            supported.push_back(percentage);
        } else {
            break;
        }
    }

    return newJavaIntArray(env, supported);
}

/**
 * Reads the settings currently in effect on each given display from the active configuration in a single pass. Each
 * record holds the display's rotation-adjusted resolution, exact refresh rate, DPI scale percentage, scaling mode,
 * orientation, desktop position, and HDR state, and a display without a visible active path gets a record of zeros.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 * @param devicePaths
 *            - The device paths of the displays to read the active settings of
 *
 * @return An int[] of one active display settings record per given display, in the given order, or null on failure
 */
JNIEXPORT jintArray JNICALL Java_com_dhk_display_GetDisplay_queryActiveDisplaySettings(JNIEnv *env, jobject obj,
                                                                                       jobjectArray devicePaths) {
    (void) obj;
    vector<wstring> requestedPaths = copyWideStrings(env, devicePaths);

    // A display without a visible active path keeps the all-zero settings each entry starts with
    vector<ActiveDisplaySettings> activeSettings(requestedPaths.size());
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (!requestedPaths.empty() && queryActiveDisplayConfig(paths, modes)) {
        // The persisted configuration holds the scaling mode that was set, which the active paths do not report
        DisplayConfig databaseConfig = queryDatabaseDisplayConfig();

        for (const DISPLAYCONFIG_PATH_INFO &path : paths) {
            const DISPLAYCONFIG_SOURCE_MODE *sourceMode = findVisibleSourceMode(path, modes);

            if (sourceMode == nullptr) {
                continue;
            }

            // Read each visible path's device path once and match it to the requested ones, avoiding a read per request
            wstring visiblePath = readTargetName(path.targetInfo).monitorDevicePath;

            for (size_t i = 0; i < requestedPaths.size(); i++) {
                if (requestedPaths[i] == visiblePath) {
                    activeSettings[i] = readActiveDisplaySettings(path, *sourceMode, modes, databaseConfig);
                }
            }
        }
    }

    /*
     * Marshal the settings as one flat int array of records so the JNI boundary stays primitive, and the calling object
     * instance rebuilds the settings objects from these fields in this order
     */
    vector<int> records;
    records.reserve(activeSettings.size() * ACTIVE_DISPLAY_FIELD_COUNT);

    for (const ActiveDisplaySettings &settings : activeSettings) {
        records.push_back(settings.width);
        records.push_back(settings.height);
        records.push_back(settings.refreshNumerator);
        records.push_back(settings.refreshDenominator);
        records.push_back(settings.dpiScalePercentage);
        records.push_back(settings.scalingMode);
        records.push_back(settings.orientation);
        records.push_back(settings.desktopX);
        records.push_back(settings.desktopY);
        records.push_back(settings.hdrState);
    }

    return newJavaIntArray(env, records);
}

/**
 * Copies a string out of the virtual machine.
 *
 * @param env
 *            - The JNI environment pointer
 * @param javaString
 *            - The string to copy
 *
 * @return The copied string, or an empty string when it is null
 */
static wstring copyWideString(JNIEnv *env, jstring javaString) {
    if (javaString == nullptr) {
        return wstring();
    }

    wstring copiedString((size_t) env->GetStringLength(javaString), L'\0');
    env->GetStringRegion(javaString, 0, (jsize) copiedString.size(), reinterpret_cast<jchar *>(copiedString.data()));

    return copiedString;
}

/**
 * Finds the GDI device name (\\.\DISPLAYn) of a display among the active paths, then in the persisted configuration,
 * and last among the GDI devices, so a display that is not on an active path is still found.
 *
 * @param devicePath
 *            - The device path to match
 *
 * @return The display's GDI device name, or an empty string when the display is not found
 */
static wstring findGdiDeviceName(const wstring &devicePath) {
    wstring gdiDeviceName;
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (queryActiveDisplayConfig(paths, modes)) {
        int pathIndex = findActivePathForDisplay(paths, devicePath);

        if (pathIndex >= 0) {
            gdiDeviceName = readGdiDeviceName(paths[pathIndex].sourceInfo);
        }
    }

    if (!gdiDeviceName.empty()) {
        return gdiDeviceName;
    }

    DisplayConfig databaseConfig = queryDatabaseDisplayConfig();
    int databasePathIndex = findPathForDisplay(databaseConfig, devicePath);

    if (databasePathIndex >= 0) {
        gdiDeviceName = readGdiDeviceName(databaseConfig.pathInfoArray[databasePathIndex].sourceInfo);
    }

    if (!gdiDeviceName.empty()) {
        return gdiDeviceName;
    }

    DISPLAY_DEVICEW displayDevice = {};
    displayDevice.cb = sizeof(displayDevice);

    if (EnumDisplayDevicesW(NULL, findEnumDisplayDevicesIndex(devicePath), &displayDevice, 0) &&
        (displayDevice.StateFlags & DISPLAY_DEVICE_ATTACHED_TO_DESKTOP)) {
        gdiDeviceName = displayDevice.DeviceName;
    }

    return gdiDeviceName;
}

/**
 * Finds the index EnumDisplayDevices lists the GDI device of the display with the given device path at.
 *
 * @param devicePath
 *            - The device path to match
 *
 * @return The index of the device, or 0 when the display is not found
 */
static int findEnumDisplayDevicesIndex(const wstring &devicePath) {
    DISPLAY_DEVICEW adapterDevice = {};
    adapterDevice.cb = sizeof(adapterDevice);

    for (int deviceIndex = 0; EnumDisplayDevicesW(NULL, deviceIndex, &adapterDevice, 0); deviceIndex++) {
        DISPLAY_DEVICEW displayDevice = {};
        displayDevice.cb = sizeof(displayDevice);

        if ((adapterDevice.StateFlags & DISPLAY_DEVICE_ATTACHED_TO_DESKTOP) &&
            EnumDisplayDevicesW(adapterDevice.DeviceName, 0, &displayDevice, EDD_GET_DEVICE_INTERFACE_NAME) &&
            devicePath == displayDevice.DeviceID) {
            return deviceIndex;
        }
    }

    return 0;
}

/**
 * Enumerates the supported modes of the display driven by the given GDI device name by matching it to a DXGI output
 * and reading that output's mode list. DXGI supplies the exact rational refresh rate of every mode, so no truncated
 * integer rate is involved.
 *
 * @param gdiDeviceName
 *            - The GDI device name (\\.\DISPLAYn) of the display to enumerate
 *
 * @return The supported modes, or an empty list if no matching output or its modes could be read
 */
static vector<ModeInfo> queryOutputModes(const wstring &gdiDeviceName) {
    vector<ModeInfo> modes;

    IDXGIFactory1 *factory = nullptr;

    if (FAILED(CreateDXGIFactory1(__uuidof(IDXGIFactory1), reinterpret_cast<void **>(&factory))) ||
        factory == nullptr) {
        return modes;
    }

    IDXGIAdapter1 *adapter = nullptr;

    for (UINT adapterIndex = 0; factory->EnumAdapters1(adapterIndex, &adapter) != DXGI_ERROR_NOT_FOUND;
         adapterIndex++) {
        IDXGIOutput *output = nullptr;

        for (UINT outputIndex = 0; adapter->EnumOutputs(outputIndex, &output) != DXGI_ERROR_NOT_FOUND; outputIndex++) {
            DXGI_OUTPUT_DESC desc = {};

            // Match the output to the requested display by its GDI device name (\\.\DISPLAYn)
            if (SUCCEEDED(output->GetDesc(&desc)) && gdiDeviceName == desc.DeviceName) {
                collectOutputModes(output, modes);
                output->Release();
                adapter->Release();
                factory->Release();
                return modes;
            }

            output->Release();
        }

        adapter->Release();
    }

    factory->Release();

    return modes;
}

/**
 * Reads every supported mode of the given DXGI output for the 32-bit desktop format, appending each progressive,
 * non-zero mode as {width, height, exact refresh numerator, exact refresh denominator}.
 *
 * @param output
 *            - The DXGI output to read modes from
 * @param modes
 *            - The mode list to append to
 */
static void collectOutputModes(IDXGIOutput *output, vector<ModeInfo> &modes) {
    // The 32-bit BGRA desktop format, with the scaling flag so GPU-scaled custom resolutions are included
    const DXGI_FORMAT format = DXGI_FORMAT_B8G8R8A8_UNORM;
    const UINT flags = DXGI_ENUM_MODES_SCALING;

    // Every call makes Windows build the whole list, so it is read straight into a roomy buffer without asking its size
    vector<DXGI_MODE_DESC> dxgiModes(INITIAL_MODE_CAPACITY);
    UINT numModes = INITIAL_MODE_CAPACITY;
    HRESULT readResult = output->GetDisplayModeList(format, flags, &numModes, dxgiModes.data());

    // A list that did not fit is read again at its exact size
    if (FAILED(readResult)) {
        numModes = 0;

        if (FAILED(output->GetDisplayModeList(format, flags, &numModes, nullptr)) || numModes == 0) {
            return;
        }

        dxgiModes.resize(numModes);
        readResult = output->GetDisplayModeList(format, flags, &numModes, dxgiModes.data());
    }

    if (FAILED(readResult)) {
        return;
    }

    for (UINT i = 0; i < numModes; i++) {
        const DXGI_MODE_DESC &mode = dxgiModes[i];

        // Skip zero-size and unspecified-rate modes so only real desktop modes are reported
        if (mode.Width == 0 || mode.Height == 0 || mode.RefreshRate.Denominator == 0) {
            continue;
        }

        // Skip interlaced modes so only progressive desktop modes are reported
        if (mode.ScanlineOrdering == DXGI_MODE_SCANLINE_ORDER_UPPER_FIELD_FIRST ||
            mode.ScanlineOrdering == DXGI_MODE_SCANLINE_ORDER_LOWER_FIELD_FIRST) {
            continue;
        }

        modes.push_back({static_cast<int>(mode.Width), static_cast<int>(mode.Height),
                         static_cast<int>(mode.RefreshRate.Numerator), static_cast<int>(mode.RefreshRate.Denominator)});
    }
}

/**
 * Fills GPU-scaled custom resolutions with the panel rates their DXGI mode list omits and reports the canonical
 * rational for each rate. Every panel rate at or below a resolution's own maximum is added, and the richest
 * resolution's rate set is handed back so callers collapse DXGI's representation-variant rationals to one.
 *
 * @param modes
 *            - The mode list to augment in place
 * @param canonicalRates
 *            - Populated with the canonical rational (value) for each rounded rate key (key)
 */
static void addCustomResolutionRefreshRates(vector<ModeInfo> &modes, map<long long, pair<int, int>> &canonicalRates) {
    /*
     * Group every mode by resolution in one pass, mapping each resolution's buildRateKey to a single exact rational
     * (first seen wins, so the representation-variant rationals DXGI reports for one rate collapse to one entry). The
     * raw mode count per resolution then selects the canonical rate set below
     */
    map<pair<int, int>, int> modeCountByResolution;
    map<pair<int, int>, map<long long, pair<int, int>>> ratesByResolution;

    for (const ModeInfo &mode : modes) {
        pair<int, int> resolution = {mode.width, mode.height};
        modeCountByResolution[resolution]++;
        ratesByResolution[resolution].emplace(buildRateKey(mode.refreshNumerator, mode.refreshDenominator),
                                              make_pair(mode.refreshNumerator, mode.refreshDenominator));
    }

    /*
     * The resolution with the most modes carries the fullest rate set and is the canonical source: drawing every fill
     * rate from one resolution yields one clean representation per rate and avoids the cross-resolution duplicates
     */
    pair<int, int> richest = {0, 0};
    int richestCount = -1;

    for (const auto &[resolution, count] : modeCountByResolution) {
        if (count > richestCount) {
            richestCount = count;
            richest = resolution;
        }
    }

    if (richestCount < 0) {
        return;
    }

    // The richest resolution's rate set is the canonical source: one clean rational per rate for callers to match
    canonicalRates = ratesByResolution.at(richest);

    for (const auto &[resolution, rates] : ratesByResolution) {
        long long ceilingKey = rates.rbegin()->first;

        // Add every canonical panel rate at or below this resolution's own ceiling that it is missing
        for (const auto &[key, rate] : canonicalRates) {
            if (key <= ceilingKey && !rates.contains(key)) {
                modes.push_back({resolution.first, resolution.second, rate.first, rate.second});
            }
        }
    }
}

/**
 * Rounds a rational refresh rate to hundredths of a hertz, giving a single key for rationals that render as the same
 * rate. This collapses the timing-variant representations DXGI reports for one rate while keeping genuinely distinct
 * rates apart (for example 23.98 stays separate from 24.00).
 *
 * @param refreshNumerator
 *            - The numerator of the refresh rate
 * @param refreshDenominator
 *            - The denominator of the refresh rate
 *
 * @return The refresh rate rounded to hundredths of a hertz
 */
static long long buildRateKey(int refreshNumerator, int refreshDenominator) {
    if (refreshDenominator == 0) {
        return 0;
    }

    return ((long long) refreshNumerator * 100 + refreshDenominator / 2) / refreshDenominator;
}

/**
 * Builds the list of distinct modes in first-seen order, since a resolution and rate can repeat across an output's
 * scaling variants. Each rate is rewritten to its canonical rational, so one rate reads the same at every resolution.
 *
 * @param modes
 *            - The modes to remove the duplicates of
 * @param canonicalRates
 *            - The canonical rational (value) for each rounded rate key (key)
 *
 * @return The distinct modes, in first-seen order
 */
static vector<ModeInfo> buildUniqueModes(const vector<ModeInfo> &modes,
                                         const map<long long, pair<int, int>> &canonicalRates) {
    unordered_set<uint64_t> seenModes;
    seenModes.reserve(modes.size());
    vector<ModeInfo> uniqueModes;
    uniqueModes.reserve(modes.size());

    for (const ModeInfo &mode : modes) {
        long long rateKey = buildRateKey(mode.refreshNumerator, mode.refreshDenominator);

        // Pack width, height, and the rounded rate key so representation-variant rationals of one rate collapse
        uint64_t modeKey = (static_cast<uint64_t>(static_cast<uint32_t>(mode.width)) << 48) |
                           (static_cast<uint64_t>(static_cast<uint32_t>(mode.height)) << 32) |
                           static_cast<uint64_t>(rateKey);

        if (!seenModes.insert(modeKey).second) {
            continue;
        }

        ModeInfo uniqueMode = mode;
        auto canonicalRate = canonicalRates.find(rateKey);

        if (canonicalRate != canonicalRates.end()) {
            uniqueMode.refreshNumerator = canonicalRate->second.first;
            uniqueMode.refreshDenominator = canonicalRate->second.second;
        }

        uniqueModes.push_back(uniqueMode);
    }

    return uniqueModes;
}

/**
 * Copies values into a new int array for the virtual machine.
 *
 * @param env
 *            - The JNI environment pointer
 * @param values
 *            - The values to copy
 *
 * @return The new int array, or null if it could not be allocated
 */
static jintArray newJavaIntArray(JNIEnv *env, const vector<int> &values) {
    jsize valueCount = (jsize) values.size();
    jintArray javaIntArray = env->NewIntArray(valueCount);

    if (javaIntArray != nullptr && valueCount > 0) {
        env->SetIntArrayRegion(javaIntArray, 0, valueCount, reinterpret_cast<const jint *>(values.data()));
    }

    return javaIntArray;
}

/**
 * Copies strings into a new String array for the virtual machine.
 *
 * @param env
 *            - The JNI environment pointer
 * @param strings
 *            - The strings to copy
 *
 * @return The new String array, or null if it could not be allocated
 */
static jobjectArray newJavaStringArray(JNIEnv *env, const vector<wstring> &strings) {
    jclass stringClass = env->FindClass("java/lang/String");

    if (stringClass == nullptr) {
        return nullptr;
    }

    jobjectArray javaStringArray = env->NewObjectArray((jsize) strings.size(), stringClass, nullptr);
    env->DeleteLocalRef(stringClass);

    if (javaStringArray == nullptr) {
        return nullptr;
    }

    for (jsize i = 0; i < (jsize) strings.size(); i++) {
        jstring javaString =
            env->NewString(reinterpret_cast<const jchar *>(strings[i].c_str()), (jsize) strings[i].size());

        if (javaString == nullptr) {
            env->DeleteLocalRef(javaStringArray);
            return nullptr;
        }

        env->SetObjectArrayElement(javaStringArray, i, javaString);
        env->DeleteLocalRef(javaString);
    }

    return javaStringArray;
}

/**
 * Copies an array of strings from the virtual machine, keeping a null element as an empty string so every copied string
 * stays at the same index as its source.
 *
 * @param env
 *            - The JNI environment pointer
 * @param strings
 *            - The strings to copy, which may be null
 *
 * @return The copied strings, or an empty list when there is nothing to copy
 */
static vector<wstring> copyWideStrings(JNIEnv *env, jobjectArray strings) {
    vector<wstring> copiedStrings;
    jsize stringCount = strings != nullptr ? env->GetArrayLength(strings) : 0;
    copiedStrings.reserve((size_t) stringCount);

    for (jsize i = 0; i < stringCount; i++) {
        jstring element = (jstring) env->GetObjectArrayElement(strings, i);
        copiedStrings.push_back(copyWideString(env, element));

        if (element != nullptr) {
            env->DeleteLocalRef(element);
        }
    }

    return copiedStrings;
}

/**
 * Reads the settings in effect on a visible display from its path and source mode. The refresh rate is the exact
 * rational the path carries, so it is never derived from a truncated integer.
 *
 * @param path
 *            - The active path driving the display
 * @param sourceMode
 *            - The path's source mode
 * @param modes
 *            - The mode array the path indexes into
 * @param databaseConfig
 *            - The persisted display configuration, which holds the scaling mode that was set
 *
 * @return The settings in effect on the display
 */
static ActiveDisplaySettings readActiveDisplaySettings(const DISPLAYCONFIG_PATH_INFO &path,
                                                       const DISPLAYCONFIG_SOURCE_MODE &sourceMode,
                                                       const vector<DISPLAYCONFIG_MODE_INFO> &modes,
                                                       const DisplayConfig &databaseConfig) {
    ActiveDisplaySettings settings = {};
    DISPLAYCONFIG_ROTATION rotation = path.targetInfo.rotation;

    // The source mode is always the unrotated native size, so swap it by the target rotation to get the footprint
    bool rotated = rotation == DISPLAYCONFIG_ROTATION_ROTATE90 || rotation == DISPLAYCONFIG_ROTATION_ROTATE270;

    settings.width = (int) (rotated ? sourceMode.height : sourceMode.width);
    settings.height = (int) (rotated ? sourceMode.width : sourceMode.height);

    DISPLAYCONFIG_RATIONAL refreshRate = readRefreshRate(path, modes.data(), (UINT32) modes.size());

    settings.refreshNumerator = (int) refreshRate.Numerator;
    settings.refreshDenominator = (int) refreshRate.Denominator;
    settings.dpiScalePercentage = readDpiScalePercentage(path.sourceInfo);
    settings.scalingMode = toScalingModeIndex(readPersistedScaling(databaseConfig, path.targetInfo));
    settings.orientation = toOrientationIndex(rotation);
    settings.desktopX = (int) sourceMode.position.x;
    settings.desktopY = (int) sourceMode.position.y;
    settings.hdrState = readHdrState(path.targetInfo);

    return settings;
}

/**
 * Reads the DPI scale percentage currently applied to the given source, converting its relative DPI scale index to an
 * absolute index into DPI_SCALE_PERCENTAGES.
 *
 * @param sourceInfo
 *            - The path source to read the DPI scale of
 *
 * @return The applied DPI scale percentage, or 0 when it could not be read
 */
static jint readDpiScalePercentage(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo) {
    DISPLAYCONFIG_GET_DPI_SCALE_INDICES dpiIndices = {};
    dpiIndices.header.type = (DISPLAYCONFIG_DEVICE_INFO_TYPE) DISPLAYCONFIG_DEVICE_INFO_HEADER_GET_DPI_TYPE;
    dpiIndices.header.size = sizeof(dpiIndices);
    dpiIndices.header.adapterId = sourceInfo.adapterId;
    dpiIndices.header.id = sourceInfo.id;

    if (DisplayConfigGetDeviceInfo(&dpiIndices.header) != ERROR_SUCCESS) {
        return 0;
    }

    /*
     * DPI indices are relative to the display's recommended scale, whose absolute index is the magnitude of the
     * relative minimum (absolute index 0 is the global minimum)
     */
    int32_t recommendedAbsoluteIndex = abs(dpiIndices.relativeMinimumDpiScaleIndex);
    int32_t currentAbsoluteIndex = recommendedAbsoluteIndex + dpiIndices.relativeCurrentDpiScaleIndex;

    if (currentAbsoluteIndex < 0) {
        currentAbsoluteIndex = 0;
    }

    if (currentAbsoluteIndex >= DPI_SCALE_PERCENTAGE_COUNT) {
        currentAbsoluteIndex = DPI_SCALE_PERCENTAGE_COUNT - 1;
    }

    return DPI_SCALE_PERCENTAGES[currentAbsoluteIndex];
}

/**
 * Maps a DISPLAYCONFIG_SCALING value to its scaling mode index, the inverse of the mapping used when applying one.
 *
 * @param scaling
 *            - The DISPLAYCONFIG_SCALING value to map
 *
 * @return The scaling mode index (0 = aspect ratio, 1 = stretched, 2 = centered)
 */
static jint toScalingModeIndex(DISPLAYCONFIG_SCALING scaling) {
    switch (scaling) {
    case DISPLAYCONFIG_SCALING_STRETCHED:
        // Stretch to fill panel
        return 1;
    case DISPLAYCONFIG_SCALING_CENTERED:
        // Centered in panel
        return 2;
    default:
        // Aspect ratio, which also covers identity, preferred, custom, and driver-only modes such as integer scaling
        return 0;
    }
}

/**
 * Maps a DISPLAYCONFIG_ROTATION value to its orientation index, the inverse of the mapping used when applying one.
 *
 * @param rotation
 *            - The DISPLAYCONFIG_ROTATION value to map
 *
 * @return The orientation index (0 = landscape, 1 = portrait, 2 = inverted landscape, 3 = inverted portrait)
 */
static int toOrientationIndex(DISPLAYCONFIG_ROTATION rotation) {
    switch (rotation) {
    case DISPLAYCONFIG_ROTATION_ROTATE90:
        // Portrait mode
        return 1;
    case DISPLAYCONFIG_ROTATION_ROTATE180:
        // Inverted landscape mode
        return 2;
    case DISPLAYCONFIG_ROTATION_ROTATE270:
        // Inverted portrait mode
        return 3;
    default:
        // Landscape mode
        return 0;
    }
}

/**
 * Reads the HDR state of the display on the given path target. The Windows 11 24H2 query runs first because it reports
 * HDR apart from the wide color of an SDR display, and the Windows 10 query answers on earlier versions.
 *
 * @param targetInfo
 *            - The path target of the display to read
 *
 * @return HDR_STATE_ON, HDR_STATE_OFF, or HDR_STATE_UNSUPPORTED when the display has no HDR or the read failed
 */
static int readHdrState(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo) {
    DISPLAYCONFIG_GET_ADVANCED_COLOR_INFO_2 colorInfo = {};
    colorInfo.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_ADVANCED_COLOR_INFO_2;
    colorInfo.header.size = sizeof(colorInfo);
    colorInfo.header.adapterId = targetInfo.adapterId;
    colorInfo.header.id = targetInfo.id;

    if (DisplayConfigGetDeviceInfo(&colorInfo.header) == ERROR_SUCCESS) {
        if (!colorInfo.highDynamicRangeSupported) {
            return HDR_STATE_UNSUPPORTED;
        }

        return colorInfo.highDynamicRangeUserEnabled ? HDR_STATE_ON : HDR_STATE_OFF;
    }

    // Windows versions before 11 24H2 reject the query above, so the Windows 10 query reports the state instead
    DISPLAYCONFIG_GET_ADVANCED_COLOR_INFO legacyColorInfo = {};
    legacyColorInfo.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_ADVANCED_COLOR_INFO;
    legacyColorInfo.header.size = sizeof(legacyColorInfo);
    legacyColorInfo.header.adapterId = targetInfo.adapterId;
    legacyColorInfo.header.id = targetInfo.id;

    if (DisplayConfigGetDeviceInfo(&legacyColorInfo.header) != ERROR_SUCCESS) {
        return HDR_STATE_UNSUPPORTED;
    }

    // Enforced wide color is the advanced color of an SDR display, which never counts as HDR
    if (!legacyColorInfo.advancedColorSupported || legacyColorInfo.wideColorEnforced) {
        return HDR_STATE_UNSUPPORTED;
    }

    return legacyColorInfo.advancedColorEnabled ? HDR_STATE_ON : HDR_STATE_OFF;
}
