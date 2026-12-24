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
#include "DisplayConfig.h"

#include <algorithm>
#include <cctype>
#include <string>
#include <utility>
#include <vector>
#include <windows.h>

using namespace std;

static vector<VisibleDisplay> queryOrderedVisibleDisplays();
static vector<VisibleDisplay> queryVisibleDisplays();
static vector<VisibleDisplay> queryVisibleDisplaysWithFlags(UINT32 flags);
static bool queryPathsAndModes(UINT32 flags, vector<DISPLAYCONFIG_PATH_INFO> &paths,
                               vector<DISPLAYCONFIG_MODE_INFO> &modes);
static long long toAdapterKey(const LUID &adapterId);
static vector<DISPLAYCONFIG_PATH_INFO> queryAllPaths();
static bool isNumberedBefore(const DISPLAYCONFIG_PATH_TARGET_INFO &firstTarget,
                             const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget,
                             const vector<DISPLAYCONFIG_PATH_INFO> &allPaths);
static bool hasInternalOutput(long long adapterKey, const vector<DISPLAYCONFIG_PATH_INFO> &allPaths);
static int toOutputPriority(DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology);
static vector<DISPLAYCONFIG_PATH_TARGET_INFO> queryNumberedTargets();
static bool isSameTarget(const DISPLAYCONFIG_PATH_TARGET_INFO &firstTarget,
                         const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget);
static string buildDisplaySignature(const VisibleDisplay &display, const DisplayConfig &databaseConfig,
                                    const vector<DISPLAYCONFIG_PATH_TARGET_INFO> &numberedTargets);

/**
 * Number of connector types that have their own entry in OUTPUT_PRIORITIES.
 */
static constexpr UINT32 OUTPUT_PRIORITY_COUNT = 15;

/**
 * Rank Windows Display Settings gives each connector type when it numbers the displays of one adapter, indexed by the
 * DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY value. A lower rank is numbered first.
 */
static constexpr int OUTPUT_PRIORITIES[OUTPUT_PRIORITY_COUNT] = {9, 12, 15, 10, 6, 5, 3, 99, 13, 8, 4, 1, 7, 2, 14};

/**
 * Rank Windows Display Settings gives a connector type whose value is past the end of OUTPUT_PRIORITIES. Wireless, USB,
 * and virtual displays all share it, so the target ID decides the order among them.
 */
static constexpr int DEFAULT_OUTPUT_PRIORITY = 11;

/**
 * Added to the rank of an output without the internal flag, so a built-in display precedes every external one.
 */
static constexpr int EXTERNAL_OUTPUT_PRIORITY_OFFSET = 20;

/**
 * Desktop coordinate at or below which a source counts as parked offscreen rather than visible.
 */
static constexpr LONG OFFSCREEN_POSITION = -30000;

/**
 * Queries the full persisted display configuration (QDC_DATABASE_CURRENT), including inactive displays, into an owning
 * DisplayConfig.
 *
 * @return The display paths and modes for the current configuration, or an empty configuration on failure
 */
DisplayConfig queryDatabaseDisplayConfig() {
    UINT32 numPath = 0;
    UINT32 numMode = 0;
    DISPLAYCONFIG_TOPOLOGY_ID topology = {};

    if (GetDisplayConfigBufferSizes(QDC_DATABASE_CURRENT, &numPath, &numMode) != ERROR_SUCCESS || numPath == 0 ||
        numMode == 0) {
        return {};
    }

    DISPLAYCONFIG_PATH_INFO *pathArray = new DISPLAYCONFIG_PATH_INFO[numPath]();
    DISPLAYCONFIG_MODE_INFO *modeArray = new DISPLAYCONFIG_MODE_INFO[numMode]();

    if (QueryDisplayConfig(QDC_DATABASE_CURRENT, &numPath, pathArray, &numMode, modeArray, &topology) !=
        ERROR_SUCCESS) {
        delete[] pathArray;
        delete[] modeArray;
        return {};
    }

    return {numPath, numMode, pathArray, modeArray};
}

/**
 * Gets stable IDs for the currently visible displays via QDC_ONLY_ACTIVE_PATHS, falling back to QDC_DATABASE_CURRENT.
 * Displays are ordered the way Windows Display Settings numbers them.
 *
 * @return Stable display IDs for the currently visible displays
 */
vector<string> queryVisibleDisplayIds() {
    vector<string> displayIds;

    for (const VisibleDisplay &display : queryOrderedVisibleDisplays()) {
        displayIds.push_back(display.stableId);
    }

    return displayIds;
}

/**
 * Queries the visible displays in the order Windows Display Settings numbers them.
 *
 * @return The visible displays, in Windows number order
 */
static vector<VisibleDisplay> queryOrderedVisibleDisplays() {
    vector<VisibleDisplay> displays = queryVisibleDisplays();
    vector<DISPLAYCONFIG_PATH_INFO> allPaths;

    // Only comparing displays on different adapters needs every path, so a single adapter skips that slower query
    for (const VisibleDisplay &display : displays) {
        if (toAdapterKey(display.path.targetInfo.adapterId) != toAdapterKey(displays[0].path.targetInfo.adapterId)) {
            allPaths = queryAllPaths();
            break;
        }
    }

    sort(displays.begin(), displays.end(), [&allPaths](const VisibleDisplay &first, const VisibleDisplay &second) {
        return isNumberedBefore(first.path.targetInfo, second.path.targetInfo, allPaths);
    });

    return displays;
}

/**
 * Queries the visible displays via QDC_ONLY_ACTIVE_PATHS, falling back to QDC_DATABASE_CURRENT when none are found.
 *
 * @return The visible displays, in no particular order
 */
static vector<VisibleDisplay> queryVisibleDisplays() {
    vector<VisibleDisplay> displays = queryVisibleDisplaysWithFlags(QDC_ONLY_ACTIVE_PATHS);

    if (displays.empty()) {
        displays = queryVisibleDisplaysWithFlags(QDC_DATABASE_CURRENT);
    }

    return displays;
}

/**
 * Queries the paths selected by the given flags and collects the visible display that each one drives.
 *
 * @param flags
 *            - The QueryDisplayConfig flags selecting which paths to query
 *
 * @return The visible displays, in no particular order
 */
static vector<VisibleDisplay> queryVisibleDisplaysWithFlags(UINT32 flags) {
    vector<VisibleDisplay> displays;
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (!queryPathsAndModes(flags, paths, modes)) {
        return displays;
    }

    for (const DISPLAYCONFIG_PATH_INFO &path : paths) {
        const DISPLAYCONFIG_SOURCE_MODE *sourceMode = findVisibleSourceMode(path, modes);

        if (sourceMode == nullptr) {
            continue;
        }

        string stableId = readStableId(path.targetInfo);

        if (!stableId.empty()) {
            DISPLAYCONFIG_RATIONAL refreshRate = readRefreshRate(path, modes.data(), (UINT32) modes.size());
            displays.push_back({path, *sourceMode, refreshRate, stableId});
        }
    }

    return displays;
}

/**
 * Queries the display paths and modes selected by the given flags into the given vectors.
 *
 * @param flags
 *            - The QueryDisplayConfig flags selecting which paths to query
 * @param paths
 *            - Receives the path array
 * @param modes
 *            - Receives the mode array
 *
 * @return Whether the query succeeded with at least one path
 */
static bool queryPathsAndModes(UINT32 flags, vector<DISPLAYCONFIG_PATH_INFO> &paths,
                               vector<DISPLAYCONFIG_MODE_INFO> &modes) {
    UINT32 numPath = 0;
    UINT32 numMode = 0;

    if (GetDisplayConfigBufferSizes(flags, &numPath, &numMode) != ERROR_SUCCESS || numPath == 0) {
        return false;
    }

    // Over-allocate to avoid ERROR_INVALID_PARAMETER from drivers that under-report the required sizes
    numPath += 4;
    numMode += 8;

    paths.assign(numPath, DISPLAYCONFIG_PATH_INFO{});
    modes.assign(numMode, DISPLAYCONFIG_MODE_INFO{});

    // Windows requires a topology pointer with QDC_DATABASE_CURRENT and rejects one with any other flag
    DISPLAYCONFIG_TOPOLOGY_ID topology = {};
    DISPLAYCONFIG_TOPOLOGY_ID *topologyOut = flags == QDC_DATABASE_CURRENT ? &topology : nullptr;

    if (QueryDisplayConfig(flags, &numPath, paths.data(), &numMode, modes.data(), topologyOut) != ERROR_SUCCESS) {
        return false;
    }

    paths.resize(numPath);
    modes.resize(numMode);

    return true;
}

/**
 * Packs an adapter LUID into one integer that compares in the order Windows sorts adapter LUIDs.
 *
 * @param adapterId
 *            - The adapter LUID to pack
 *
 * @return The packed adapter LUID
 */
static long long toAdapterKey(const LUID &adapterId) {
    return ((long long) adapterId.HighPart << 32) | (unsigned long) adapterId.LowPart;
}

/**
 * Queries every possible display path (QDC_ALL_PATHS), including those of connected displays that are turned off and of
 * outputs with nothing connected.
 *
 * @return Every possible display path, or an empty list on failure
 */
static vector<DISPLAYCONFIG_PATH_INFO> queryAllPaths() {
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (!queryPathsAndModes(QDC_ALL_PATHS, paths, modes)) {
        return {};
    }

    return paths;
}

/**
 * Checks whether Windows Display Settings numbers one target before another. An adapter with an output for a built-in
 * display comes first, then adapters go by LUID, and the targets of one adapter go by connector type, then by ID.
 *
 * @param firstTarget
 *            - The target to check
 * @param secondTarget
 *            - The target to compare it with
 * @param allPaths
 *            - Every possible display path, which is only read when the targets are on different adapters
 *
 * @return Whether the first target is numbered before the second
 */
static bool isNumberedBefore(const DISPLAYCONFIG_PATH_TARGET_INFO &firstTarget,
                             const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget,
                             const vector<DISPLAYCONFIG_PATH_INFO> &allPaths) {
    long long firstAdapterKey = toAdapterKey(firstTarget.adapterId);
    long long secondAdapterKey = toAdapterKey(secondTarget.adapterId);

    if (firstAdapterKey != secondAdapterKey) {
        bool firstInternal = hasInternalOutput(firstAdapterKey, allPaths);
        bool secondInternal = hasInternalOutput(secondAdapterKey, allPaths);

        return firstInternal != secondInternal ? firstInternal : firstAdapterKey < secondAdapterKey;
    }

    int firstPriority = toOutputPriority(firstTarget.outputTechnology);
    int secondPriority = toOutputPriority(secondTarget.outputTechnology);

    return firstPriority != secondPriority ? firstPriority < secondPriority : firstTarget.id < secondTarget.id;
}

/**
 * Checks whether an adapter has an output for a built-in display, whether or not that display is turned on.
 *
 * @param adapterKey
 *            - The packed LUID of the adapter, from toAdapterKey
 * @param allPaths
 *            - Every possible display path, from queryAllPaths
 *
 * @return Whether the adapter has an output for a built-in display
 */
static bool hasInternalOutput(long long adapterKey, const vector<DISPLAYCONFIG_PATH_INFO> &allPaths) {
    for (const DISPLAYCONFIG_PATH_INFO &path : allPaths) {
        DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology = path.targetInfo.outputTechnology;

        // These are the only connector types Windows Display Settings counts as built in, which leaves out LVDS
        bool internalOutput = outputTechnology == DISPLAYCONFIG_OUTPUT_TECHNOLOGY_INTERNAL ||
                              outputTechnology == DISPLAYCONFIG_OUTPUT_TECHNOLOGY_DISPLAYPORT_EMBEDDED ||
                              outputTechnology == DISPLAYCONFIG_OUTPUT_TECHNOLOGY_UDI_EMBEDDED;

        if (internalOutput && toAdapterKey(path.targetInfo.adapterId) == adapterKey) {
            return true;
        }
    }

    return false;
}

/**
 * Converts a connector type to the rank Windows Display Settings gives it among the displays of one adapter.
 *
 * @param outputTechnology
 *            - The connector type to rank
 *
 * @return The rank of the connector type, where a lower rank is numbered first
 */
static int toOutputPriority(DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology) {
    // The internal flag is the top bit, and the connector type is held in the bits that remain
    UINT32 internalFlag = (UINT32) DISPLAYCONFIG_OUTPUT_TECHNOLOGY_INTERNAL;
    UINT32 connectorType = (UINT32) outputTechnology & ~internalFlag;
    bool external = ((UINT32) outputTechnology & internalFlag) == 0;
    int priority = connectorType < OUTPUT_PRIORITY_COUNT ? OUTPUT_PRIORITIES[connectorType] : DEFAULT_OUTPUT_PRIORITY;

    return external ? priority + EXTERNAL_OUTPUT_PRIORITY_OFFSET : priority;
}

/**
 * Gets each visible display's orientation, in the same order and with the same visibility filtering as
 * queryVisibleDisplayIds, so the returned rotation at a given index belongs to that same visible display.
 *
 * @return The rotation of each visible display, aligned index-for-index with queryVisibleDisplayIds
 */
vector<int> queryVisibleDisplayOrientations() {
    vector<int> rotations;

    for (const VisibleDisplay &display : queryOrderedVisibleDisplays()) {
        rotations.push_back((int) display.path.targetInfo.rotation);
    }

    return rotations;
}

/**
 * Gets the Windows Display Settings number of each given visible display, which is its rank among the connected
 * displays whether or not they are turned on. The caller passes the visible IDs so they are not queried again. Falls
 * back to a compact 1..N whenever a visible display is missing from the ranking.
 *
 * @param visibleIds
 *            - The visible display IDs to number, typically from queryVisibleDisplayIds
 *
 * @return The Windows display number of each given visible display, index-for-index with visibleIds
 */
vector<int> queryVisibleDisplayNumbers(const vector<string> &visibleIds) {
    vector<DISPLAYCONFIG_PATH_TARGET_INFO> numberedTargets = queryNumberedTargets();
    vector<int> numbers(visibleIds.size(), 0);
    size_t numberedCount = 0;

    // Stop as soon as every display has its number, so the remaining targets cost no ID lookup
    for (size_t rank = 0; rank < numberedTargets.size() && numberedCount < visibleIds.size(); rank++) {
        string stableId = readStableId(numberedTargets[rank]);

        for (size_t displayIndex = 0; displayIndex < visibleIds.size(); displayIndex++) {
            if (numbers[displayIndex] == 0 && visibleIds[displayIndex] == stableId) {
                numbers[displayIndex] = (int) rank + 1;
                numberedCount++;
            }
        }
    }

    if (numberedCount < visibleIds.size()) {
        for (size_t displayIndex = 0; displayIndex < numbers.size(); displayIndex++) {
            numbers[displayIndex] = (int) displayIndex + 1;
        }
    }

    return numbers;
}

/**
 * Queries the targets that Windows Display Settings numbers, which are those with a connected display whether or not it
 * is turned on. A target's 1-based position is the number shown for its display.
 *
 * @return The target of each connected display, in Windows number order
 */
static vector<DISPLAYCONFIG_PATH_TARGET_INFO> queryNumberedTargets() {
    vector<DISPLAYCONFIG_PATH_INFO> allPaths = queryAllPaths();
    vector<DISPLAYCONFIG_PATH_TARGET_INFO> numberedTargets;

    for (const DISPLAYCONFIG_PATH_INFO &path : allPaths) {
        const DISPLAYCONFIG_PATH_TARGET_INFO &target = path.targetInfo;

        if (!target.targetAvailable && (path.flags & DISPLAYCONFIG_PATH_ACTIVE) == 0) {
            continue;
        }

        // Every source has its own path to a target, so keep each target only once
        bool alreadyAdded =
            any_of(numberedTargets.begin(), numberedTargets.end(),
                   [&target](const DISPLAYCONFIG_PATH_TARGET_INFO &added) { return isSameTarget(added, target); });

        if (!alreadyAdded) {
            numberedTargets.push_back(target);
        }
    }

    sort(numberedTargets.begin(), numberedTargets.end(),
         [&allPaths](const DISPLAYCONFIG_PATH_TARGET_INFO &first, const DISPLAYCONFIG_PATH_TARGET_INFO &second) {
             return isNumberedBefore(first, second, allPaths);
         });

    return numberedTargets;
}

/**
 * Checks whether two targets are the same output, which is identified by its adapter and its ID on that adapter.
 *
 * @param firstTarget
 *            - The target to check
 * @param secondTarget
 *            - The target to compare it with
 *
 * @return Whether both are the same output
 */
static bool isSameTarget(const DISPLAYCONFIG_PATH_TARGET_INFO &firstTarget,
                         const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget) {
    return firstTarget.id == secondTarget.id &&
           toAdapterKey(firstTarget.adapterId) == toAdapterKey(secondTarget.adapterId);
}

/**
 * Gets a per-display signature (stable ID plus source resolution, refresh rate, DPI scale index, persisted scaling
 * mode, rotation, position, and Windows display number) for each visible display, so a change to any of them is
 * detectable even when the visible set is unchanged.
 *
 * @return Signatures for the currently visible displays, in no particular order
 */
vector<string> queryVisibleDisplaySignatures() {
    vector<VisibleDisplay> displays = queryVisibleDisplays();
    DisplayConfig databaseConfig = queryDatabaseDisplayConfig();
    vector<DISPLAYCONFIG_PATH_TARGET_INFO> numberedTargets = queryNumberedTargets();
    vector<string> signatures;

    for (const VisibleDisplay &display : displays) {
        signatures.push_back(buildDisplaySignature(display, databaseConfig, numberedTargets));
    }

    return signatures;
}

/**
 * Builds the signature of a visible display, which starts with its stable ID and differs whenever one of its settings,
 * its position, or its Windows display number does.
 *
 * @param display
 *            - The visible display to describe
 * @param databaseConfig
 *            - The persisted display configuration, which holds the scaling mode that was set
 * @param numberedTargets
 *            - The target of each connected display in Windows number order, from queryNumberedTargets
 *
 * @return The signature of the display
 */
static string buildDisplaySignature(const VisibleDisplay &display, const DisplayConfig &databaseConfig,
                                    const vector<DISPLAYCONFIG_PATH_TARGET_INFO> &numberedTargets) {
    const DISPLAYCONFIG_PATH_SOURCE_INFO &source = display.path.sourceInfo;
    const DISPLAYCONFIG_PATH_TARGET_INFO &target = display.path.targetInfo;
    const DISPLAYCONFIG_SOURCE_MODE &sourceMode = display.sourceMode;

    string signature = display.stableId;
    signature += "|" + to_string(sourceMode.width) + "x" + to_string(sourceMode.height);
    signature += "|f" + to_string(display.refreshRate.Numerator) + "/" + to_string(display.refreshRate.Denominator);

    DISPLAYCONFIG_GET_DPI_SCALE_INDICES dpiIndices = {};
    dpiIndices.header.type = (DISPLAYCONFIG_DEVICE_INFO_TYPE) DISPLAYCONFIG_DEVICE_INFO_HEADER_GET_DPI_TYPE;
    dpiIndices.header.size = sizeof(dpiIndices);
    dpiIndices.header.adapterId = source.adapterId;
    dpiIndices.header.id = source.id;

    if (DisplayConfigGetDeviceInfo(&dpiIndices.header) == ERROR_SUCCESS) {
        signature += "|d" + to_string(dpiIndices.relativeCurrentDpiScaleIndex);
    }

    signature += "|s" + to_string((int) readPersistedScaling(databaseConfig, target));
    signature += "|r" + to_string((int) target.rotation);
    signature += "|" + to_string(sourceMode.position.x) + "," + to_string(sourceMode.position.y);

    // Connecting or unplugging a display that is turned off can renumber this one without changing anything else
    size_t rank = 0;

    while (rank < numberedTargets.size() && !isSameTarget(numberedTargets[rank], target)) {
        rank++;
    }

    signature += "|n" + to_string(rank < numberedTargets.size() ? rank + 1 : 0);

    return signature;
}

/**
 * Gets the source mode of a path when the path drives a visible display, which takes an active path with a valid source
 * mode, a non-zero size, and an on-screen position.
 *
 * @param path
 *            - The path to check
 * @param modes
 *            - The mode array the path indexes into
 *
 * @return The path's source mode, or null when the path does not drive a visible display
 */
const DISPLAYCONFIG_SOURCE_MODE *findVisibleSourceMode(const DISPLAYCONFIG_PATH_INFO &path,
                                                       const vector<DISPLAYCONFIG_MODE_INFO> &modes) {
    UINT32 sourceModeIndex = path.sourceInfo.modeInfoIdx;

    if ((path.flags & DISPLAYCONFIG_PATH_ACTIVE) == 0 || sourceModeIndex == DISPLAYCONFIG_PATH_MODE_IDX_INVALID ||
        sourceModeIndex >= modes.size() || modes[sourceModeIndex].infoType != DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE) {
        return nullptr;
    }

    const DISPLAYCONFIG_SOURCE_MODE &sourceMode = modes[sourceModeIndex].sourceMode;

    // Treat a zero-size or offscreen source as not visible
    if (sourceMode.width == 0 || sourceMode.height == 0 || sourceMode.position.x <= OFFSCREEN_POSITION ||
        sourceMode.position.y <= OFFSCREEN_POSITION) {
        return nullptr;
    }

    return &sourceMode;
}

/**
 * Finds the path that drives the display with the given stable ID in a queried display configuration, so the index is
 * valid for that configuration's own path array.
 *
 * @param displayConfig
 *            - The display configuration to search
 * @param stableId
 *            - The stable display ID to match
 *
 * @return The index of the first matching path, or -1 if no path drives the display
 */
int findPathForDisplay(const DisplayConfig &displayConfig, const string &stableId) {
    for (UINT32 i = 0; i < displayConfig.numPathInfoArrayElements; i++) {
        if (readStableId(displayConfig.pathInfoArray[i].targetInfo) == stableId) {
            return (int) i;
        }
    }

    return -1;
}

/**
 * Builds a compact, stable display ID from a display's device path and its friendly name. Strips the constant
 * device-interface boilerplate, the volatile connection UID, and the trailing GUID so the ID survives instance
 * changes, then appends the sanitized friendly name so displays sharing a device-path prefix stay distinct.
 *
 * @param monitorDevicePath
 *            - The raw device path from DisplayConfigGetDeviceInfo
 * @param friendlyName
 *            - The display/client name from DISPLAYCONFIG_TARGET_DEVICE_NAME, or empty when unavailable
 *
 * @return A normalized, stable display ID
 */
string buildStableDisplayId(const wstring &monitorDevicePath, const wstring &friendlyName) {
    string path = toUtf8String(monitorDevicePath);

    // Drop the constant \\?\DISPLAY# boilerplate so the ID keeps only distinguishing parts and stays readable
    if (path.rfind("\\\\?\\", 0) == 0) {
        size_t branchEnd = path.find('#');

        if (branchEnd != string::npos) {
            path.erase(0, branchEnd + 1);
        }
    }

    // Strip trailing GUID (#{...})
    size_t guidPos = path.find("#{");

    if (guidPos != string::npos) {
        path.erase(guidPos);
    }

    // Remove the volatile &UID#### segment so a display re-created with a new connection UID keeps the same ID
    size_t uidPos = path.find("&UID");

    if (uidPos != string::npos) {
        size_t endPos = uidPos + 4;

        while (endPos < path.size() && isdigit(static_cast<unsigned char>(path[endPos]))) {
            endPos++;
        }

        path.erase(uidPos, endPos - uidPos);
    }

    // Trim whitespace
    while (!path.empty() && isspace(static_cast<unsigned char>(path.front()))) {
        path.erase(path.begin());
    }

    while (!path.empty() && isspace(static_cast<unsigned char>(path.back()))) {
        path.pop_back();
    }

    // Normalize case
    transform(path.begin(), path.end(), path.begin(), [](unsigned char c) { return static_cast<char>(tolower(c)); });

    // Append the sanitized friendly name ([a-z0-9]) so clients sharing one device-path prefix stay distinct
    string nameToken;
    nameToken.reserve(friendlyName.size());

    for (wchar_t wc : friendlyName) {
        if (wc < 128 && isalnum((unsigned char) wc)) {
            nameToken.push_back((char) tolower((unsigned char) wc));
        }
    }

    if (!nameToken.empty()) {
        path += "#" + nameToken;
    }

    return path;
}

/**
 * Converts a UTF-16 wide string to UTF-8.
 *
 * @param wideString
 *            - The wide string to convert
 *
 * @return The UTF-8 string, or empty on failure
 */
string toUtf8String(const wstring &wideString) {
    if (wideString.empty()) {
        return string();
    }

    int sizeNeeded = WideCharToMultiByte(CP_UTF8, 0, wideString.c_str(), -1, NULL, 0, NULL, NULL);

    if (sizeNeeded <= 0) {
        return string();
    }

    string result(sizeNeeded - 1, '\0');
    WideCharToMultiByte(CP_UTF8, 0, wideString.c_str(), -1, &result[0], sizeNeeded, NULL, NULL);

    return result;
}

/**
 * Resolves a path target's device path to a stable display ID, centralizing the
 * DisplayConfigGetDeviceInfo(GET_TARGET_NAME) then buildStableDisplayId sequence.
 *
 * @param targetInfo
 *            - The path target to resolve
 *
 * @return The stable display ID, or empty if it could not be resolved
 */
string readStableId(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo) {
    DISPLAYCONFIG_TARGET_DEVICE_NAME target = {};
    target.header.adapterId = targetInfo.adapterId;
    target.header.id = targetInfo.id;
    target.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_TARGET_NAME;
    target.header.size = sizeof(target);

    if (DisplayConfigGetDeviceInfo(&target.header) != ERROR_SUCCESS) {
        return string();
    }

    return buildStableDisplayId(target.monitorDevicePath, target.monitorFriendlyDeviceName);
}

/**
 * Resolves a path source to its GDI device name (e.g. \\.\DISPLAY1) for the legacy EnumDisplaySettings/
 * ChangeDisplaySettings APIs, centralizing the DisplayConfigGetDeviceInfo(GET_SOURCE_NAME) sequence.
 *
 * @param sourceInfo
 *            - The path source to resolve
 *
 * @return The GDI device name, or empty if it could not be resolved
 */
wstring readGdiDeviceName(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo) {
    DISPLAYCONFIG_SOURCE_DEVICE_NAME sourceName = {};
    sourceName.header.adapterId = sourceInfo.adapterId;
    sourceName.header.id = sourceInfo.id;
    sourceName.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_SOURCE_NAME;
    sourceName.header.size = sizeof(sourceName);

    if (DisplayConfigGetDeviceInfo(&sourceName.header) != ERROR_SUCCESS) {
        return wstring();
    }

    return wstring(sourceName.viewGdiDeviceName);
}

/**
 * Reads the exact refresh rate a path drives its display at, so it is never derived from a truncated integer.
 *
 * @param path
 *            - The path to read the refresh rate of
 * @param modes
 *            - The mode array the path indexes into
 * @param numModes
 *            - Number of elements in the mode array
 *
 * @return The path's refresh rate, or the target mode's vertical sync frequency when the path leaves it unspecified
 */
DISPLAYCONFIG_RATIONAL readRefreshRate(const DISPLAYCONFIG_PATH_INFO &path, const DISPLAYCONFIG_MODE_INFO *modes,
                                       UINT32 numModes) {
    DISPLAYCONFIG_RATIONAL refreshRate = path.targetInfo.refreshRate;
    UINT32 targetModeIndex = path.targetInfo.modeInfoIdx;

    // Fall back to the target mode's vertical sync frequency when the path leaves its refresh rate unspecified
    if (refreshRate.Denominator == 0 && targetModeIndex != DISPLAYCONFIG_PATH_MODE_IDX_INVALID &&
        targetModeIndex < numModes && modes[targetModeIndex].infoType == DISPLAYCONFIG_MODE_INFO_TYPE_TARGET) {
        refreshRate = modes[targetModeIndex].targetMode.targetVideoSignalInfo.vSyncFreq;
    }

    return refreshRate;
}

/**
 * Gets the scaling mode persisted for the display driven by the given target. The active paths report the scaling
 * Windows is effectively doing (identity even while a lower resolution is centered), so the set mode is read instead.
 *
 * @param databaseConfig
 *            - The persisted display configuration to search
 * @param targetInfo
 *            - The active path target of the display
 *
 * @return The persisted scaling mode, or the active path's scaling when the display has none persisted
 */
DISPLAYCONFIG_SCALING readPersistedScaling(const DisplayConfig &databaseConfig,
                                           const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo) {
    for (UINT32 i = 0; i < databaseConfig.numPathInfoArrayElements; i++) {
        const DISPLAYCONFIG_PATH_TARGET_INFO &databaseTarget = databaseConfig.pathInfoArray[i].targetInfo;

        if (isSameTarget(databaseTarget, targetInfo)) {
            return databaseTarget.scaling;
        }
    }

    return targetInfo.scaling;
}

/**
 * Sets every active path's scaling to the scaling persisted for its display. Applying active paths as queried would
 * persist the scaling Windows is effectively doing in place of the scaling that was set.
 *
 * @param paths
 *            - The active path array to update
 * @param databaseConfig
 *            - The persisted display configuration to read each display's scaling from
 *
 * @return Whether any path's scaling changed
 */
bool restorePersistedScaling(vector<DISPLAYCONFIG_PATH_INFO> &paths, const DisplayConfig &databaseConfig) {
    bool changed = false;

    for (DISPLAYCONFIG_PATH_INFO &path : paths) {
        DISPLAYCONFIG_SCALING scaling = readPersistedScaling(databaseConfig, path.targetInfo);

        if (path.targetInfo.scaling != scaling) {
            path.targetInfo.scaling = scaling;
            changed = true;
        }
    }

    return changed;
}

/**
 * Queries the active display configuration (QDC_ONLY_ACTIVE_PATHS) into the given vectors.
 *
 * @param paths
 *            - Receives the active path array
 * @param modes
 *            - Receives the active mode array
 *
 * @return Whether the query succeeded
 */
bool queryActiveDisplayConfig(vector<DISPLAYCONFIG_PATH_INFO> &paths, vector<DISPLAYCONFIG_MODE_INFO> &modes) {
    return queryPathsAndModes(QDC_ONLY_ACTIVE_PATHS, paths, modes);
}

/**
 * Finds the active path index that drives the display with the given stable ID.
 *
 * @param paths
 *            - The active path array to search
 * @param stableId
 *            - The stable display ID to match
 *
 * @return The matching path index, or -1 if not found
 */
int findActivePathForDisplay(const vector<DISPLAYCONFIG_PATH_INFO> &paths, const string &stableId) {
    for (size_t i = 0; i < paths.size(); i++) {
        const DISPLAYCONFIG_PATH_INFO &path = paths[i];

        if ((path.flags & DISPLAYCONFIG_PATH_ACTIVE) == 0) {
            continue;
        }

        if (readStableId(path.targetInfo) == stableId) {
            return (int) i;
        }
    }

    return -1;
}
