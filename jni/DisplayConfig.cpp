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
#include <string>
#include <utility>
#include <vector>
#include <windows.h>

using namespace std;

static vector<VisibleDisplay> queryVisibleDisplaysWithFlags(UINT32 flags);
static bool queryPathsAndModes(UINT32 flags, vector<DISPLAYCONFIG_PATH_INFO> &paths,
                               vector<DISPLAYCONFIG_MODE_INFO> &modes);
static vector<AdapterTargets> queryAdapterTargets();
static long long toAdapterKey(const LUID &adapterId);
static bool isInternalOutput(DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology);
static void sortTargetPaths(vector<DISPLAYCONFIG_PATH_INFO> &targetPaths, size_t startIndex, size_t pathCount);
static bool isNumberedBefore(const DISPLAYCONFIG_PATH_TARGET_INFO &firstTarget,
                             const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget);
static int toOutputPriority(DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology);
static UINT32 toConnectorType(DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology);
static int findTargetNumber(const vector<DISPLAYCONFIG_PATH_TARGET_INFO> &numberedTargets,
                            const DISPLAYCONFIG_PATH_TARGET_INFO &target);
static string buildDisplaySignature(const VisibleDisplay &display, const DisplayConfig &databaseConfig);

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
 * and virtual displays all share it, so the order among them also depends on how Windows sorts.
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
 * Queries the visible displays with their Windows Display Settings numbers, which rank every connected display whether
 * or not it is turned on. The visible displays are numbered from 1 without gaps when Windows leaves one unranked.
 *
 * @return The currently visible displays, in Windows number order
 */
vector<VisibleDisplay> queryVisibleDisplays() {
    vector<VisibleDisplay> displays = queryVisibleDisplaysWithFlags(QDC_ONLY_ACTIVE_PATHS);

    if (displays.empty()) {
        displays = queryVisibleDisplaysWithFlags(QDC_DATABASE_CURRENT);
    }

    vector<DISPLAYCONFIG_PATH_TARGET_INFO> numberedTargets = queryNumberedTargets();
    bool everyDisplayNumbered = true;

    for (VisibleDisplay &display : displays) {
        display.number = findTargetNumber(numberedTargets, display.path.targetInfo);
        everyDisplayNumbered &= display.number != 0;
    }

    if (everyDisplayNumbered) {
        sort(displays.begin(), displays.end(),
             [](const VisibleDisplay &first, const VisibleDisplay &second) { return first.number < second.number; });

        return displays;
    }

    // Without a complete ranking, the displays can only be compared with each other
    stable_sort(displays.begin(), displays.end(), [](const VisibleDisplay &first, const VisibleDisplay &second) {
        return isNumberedBefore(first.path.targetInfo, second.path.targetInfo);
    });

    for (size_t displayIndex = 0; displayIndex < displays.size(); displayIndex++) {
        displays[displayIndex].number = (int) displayIndex + 1;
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

        DISPLAYCONFIG_TARGET_DEVICE_NAME targetName = readTargetName(path.targetInfo);

        // A display that Windows reports neither a device path nor a name for cannot be told apart from any other
        if (targetName.monitorDevicePath[0] == L'\0' && targetName.monitorFriendlyDeviceName[0] == L'\0') {
            continue;
        }

        DISPLAYCONFIG_RATIONAL refreshRate = readRefreshRate(path, modes.data(), (UINT32) modes.size());
        displays.push_back({path, *sourceMode, refreshRate, targetName, 0});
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
 * Queries the targets that Windows Display Settings numbers, which are those with a connected display whether or not it
 * is turned on. A target's 1-based position is the number shown for its display.
 *
 * @return The target of each connected display, in Windows number order
 */
vector<DISPLAYCONFIG_PATH_TARGET_INFO> queryNumberedTargets() {
    vector<DISPLAYCONFIG_PATH_TARGET_INFO> numberedTargets;

    for (AdapterTargets &adapter : queryAdapterTargets()) {
        // Targets with nothing connected are sorted too, since they can affect the order of the others
        sortTargetPaths(adapter.targetPaths, 0, adapter.targetPaths.size());

        for (const DISPLAYCONFIG_PATH_INFO &path : adapter.targetPaths) {
            if (path.targetInfo.targetAvailable || (path.flags & DISPLAYCONFIG_PATH_ACTIVE) != 0) {
                numberedTargets.push_back(path.targetInfo);
            }
        }
    }

    return numberedTargets;
}

/**
 * Queries every target of every adapter (QDC_ALL_PATHS). Adapters with an output for a built-in display come first,
 * then adapters go by LUID, which is the order Windows Display Settings numbers them in.
 *
 * @return The targets of each adapter in the order Windows reports them, or an empty list on failure
 */
static vector<AdapterTargets> queryAdapterTargets() {
    vector<AdapterTargets> adapters;
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (!queryPathsAndModes(QDC_ALL_PATHS, paths, modes)) {
        return adapters;
    }

    for (const DISPLAYCONFIG_PATH_INFO &path : paths) {
        const DISPLAYCONFIG_PATH_TARGET_INFO &target = path.targetInfo;
        long long adapterKey = toAdapterKey(target.adapterId);
        auto adapter = find_if(adapters.begin(), adapters.end(),
                               [adapterKey](const AdapterTargets &added) { return added.adapterKey == adapterKey; });

        if (adapter == adapters.end()) {
            adapter = adapters.insert(adapters.end(), {adapterKey, false, {}});
        }

        // Every source has its own path to a target, so keep only the first path to each one
        bool alreadyAdded =
            any_of(adapter->targetPaths.begin(), adapter->targetPaths.end(),
                   [&target](const DISPLAYCONFIG_PATH_INFO &added) { return added.targetInfo.id == target.id; });

        if (!alreadyAdded) {
            adapter->targetPaths.push_back(path);
            adapter->internalOutputFound |= isInternalOutput(target.outputTechnology);
        }
    }

    sort(adapters.begin(), adapters.end(), [](const AdapterTargets &first, const AdapterTargets &second) {
        return first.internalOutputFound != second.internalOutputFound ? first.internalOutputFound
                                                                       : first.adapterKey < second.adapterKey;
    });

    return adapters;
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
 * Checks whether an output is one that Windows Display Settings counts as built in, which leaves out LVDS.
 *
 * @param outputTechnology
 *            - The output technology to check
 *
 * @return Whether the output is for a built-in display
 */
static bool isInternalOutput(DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology) {
    return outputTechnology == DISPLAYCONFIG_OUTPUT_TECHNOLOGY_INTERNAL ||
           outputTechnology == DISPLAYCONFIG_OUTPUT_TECHNOLOGY_DISPLAYPORT_EMBEDDED ||
           outputTechnology == DISPLAYCONFIG_OUTPUT_TECHNOLOGY_UDI_EMBEDDED;
}

/**
 * Sorts a range of one adapter's targets with the same merge sort as Windows Display Settings. The steps must match,
 * because different connector types that share a rank compare inconsistently and end up wherever the steps leave them.
 *
 * @param targetPaths
 *            - The paths to the adapter's targets, sorted in place
 * @param startIndex
 *            - The index of the first path to sort
 * @param pathCount
 *            - The number of paths to sort
 */
static void sortTargetPaths(vector<DISPLAYCONFIG_PATH_INFO> &targetPaths, size_t startIndex, size_t pathCount) {
    if (pathCount < 2) {
        return;
    }

    // An odd path goes to the right half
    size_t leftCount = pathCount / 2;
    size_t rightIndex = startIndex + leftCount;
    size_t endIndex = startIndex + pathCount;

    sortTargetPaths(targetPaths, startIndex, leftCount);
    sortTargetPaths(targetPaths, rightIndex, pathCount - leftCount);

    vector<DISPLAYCONFIG_PATH_INFO> leftPaths(targetPaths.begin() + startIndex, targetPaths.begin() + rightIndex);
    size_t mergedIndex = startIndex;

    // The right path goes first unless the left one compares as before it, and leftover right paths are in place
    for (size_t leftIndex = 0; leftIndex < leftCount; mergedIndex++) {
        if (rightIndex == endIndex ||
            isNumberedBefore(leftPaths[leftIndex].targetInfo, targetPaths[rightIndex].targetInfo)) {
            targetPaths[mergedIndex] = leftPaths[leftIndex];
            leftIndex++;
        } else {
            targetPaths[mergedIndex] = targetPaths[rightIndex];
            rightIndex++;
        }
    }
}

/**
 * Compares two targets of one adapter the way Windows Display Settings does, by connector rank and then by ID. Two
 * different connector types that share a rank are never before each other, so only sortTargetPaths may order those.
 *
 * @param firstTarget
 *            - The target to check
 * @param secondTarget
 *            - The target to compare it with
 *
 * @return Whether the first target compares as numbered before the second
 */
static bool isNumberedBefore(const DISPLAYCONFIG_PATH_TARGET_INFO &firstTarget,
                             const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget) {
    if (firstTarget.outputTechnology == secondTarget.outputTechnology) {
        return firstTarget.id < secondTarget.id;
    }

    return toOutputPriority(firstTarget.outputTechnology) < toOutputPriority(secondTarget.outputTechnology);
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
    UINT32 connectorType = toConnectorType(outputTechnology);
    bool external = connectorType == (UINT32) outputTechnology;
    int priority = connectorType < OUTPUT_PRIORITY_COUNT ? OUTPUT_PRIORITIES[connectorType] : DEFAULT_OUTPUT_PRIORITY;

    return external ? priority + EXTERNAL_OUTPUT_PRIORITY_OFFSET : priority;
}

/**
 * Converts an output technology to its connector type, which is the value without the internal flag in its top bit.
 *
 * @param outputTechnology
 *            - The output technology to convert
 *
 * @return The connector type
 */
static UINT32 toConnectorType(DISPLAYCONFIG_VIDEO_OUTPUT_TECHNOLOGY outputTechnology) {
    return (UINT32) outputTechnology & ~(UINT32) DISPLAYCONFIG_OUTPUT_TECHNOLOGY_INTERNAL;
}

/**
 * Finds the number Windows Display Settings shows for the display on the given target.
 *
 * @param numberedTargets
 *            - The target of each connected display in Windows number order, from queryNumberedTargets
 * @param target
 *            - The target to find
 *
 * @return The 1-based display number, or 0 when the target has none
 */
static int findTargetNumber(const vector<DISPLAYCONFIG_PATH_TARGET_INFO> &numberedTargets,
                            const DISPLAYCONFIG_PATH_TARGET_INFO &target) {
    for (size_t rank = 0; rank < numberedTargets.size(); rank++) {
        if (isSameTarget(numberedTargets[rank], target)) {
            return (int) rank + 1;
        }
    }

    return 0;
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
bool isSameTarget(const DISPLAYCONFIG_PATH_TARGET_INFO &firstTarget,
                  const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget) {
    return firstTarget.id == secondTarget.id &&
           toAdapterKey(firstTarget.adapterId) == toAdapterKey(secondTarget.adapterId);
}

/**
 * Gets a per-display signature (device path and name plus source resolution, refresh rate, DPI scale index, persisted
 * scaling mode, rotation, position, and Windows display number) for each visible display, so a change to any of them is
 * detectable even when the visible set is unchanged.
 *
 * @return Signatures for the currently visible displays, in no particular order
 */
vector<string> queryVisibleDisplaySignatures() {
    DisplayConfig databaseConfig = queryDatabaseDisplayConfig();
    vector<string> signatures;

    for (const VisibleDisplay &display : queryVisibleDisplays()) {
        signatures.push_back(buildDisplaySignature(display, databaseConfig));
    }

    return signatures;
}

/**
 * Builds the signature of a visible display, which starts with its device path and name and differs whenever one of
 * its settings, its position, or its Windows display number does.
 *
 * @param display
 *            - The visible display to describe
 * @param databaseConfig
 *            - The persisted display configuration, which holds the scaling mode that was set
 *
 * @return The signature of the display
 */
static string buildDisplaySignature(const VisibleDisplay &display, const DisplayConfig &databaseConfig) {
    const DISPLAYCONFIG_PATH_SOURCE_INFO &source = display.path.sourceInfo;
    const DISPLAYCONFIG_PATH_TARGET_INFO &target = display.path.targetInfo;
    const DISPLAYCONFIG_SOURCE_MODE &sourceMode = display.sourceMode;

    string signature = toUtf8String(display.targetName.monitorDevicePath);
    signature += "|" + toUtf8String(display.targetName.monitorFriendlyDeviceName);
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
    signature += "|n" + to_string(display.number);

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
 * Finds the path that drives the display with the given device path in a queried display configuration, so the index is
 * valid for that configuration's own path array.
 *
 * @param displayConfig
 *            - The display configuration to search
 * @param devicePath
 *            - The device path to match
 *
 * @return The index of the first matching path, or -1 if no path drives the display
 */
int findPathForDisplay(const DisplayConfig &displayConfig, const wstring &devicePath) {
    for (UINT32 i = 0; i < displayConfig.numPathInfoArrayElements; i++) {
        if (devicePath == readTargetName(displayConfig.pathInfoArray[i].targetInfo).monitorDevicePath) {
            return (int) i;
        }
    }

    return -1;
}

/**
 * Reads the device path and the friendly name of the display on a path target.
 *
 * @param targetInfo
 *            - The path target to read
 *
 * @return The target's device name, whose device path and friendly name are empty when they could not be read
 */
DISPLAYCONFIG_TARGET_DEVICE_NAME readTargetName(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo) {
    DISPLAYCONFIG_TARGET_DEVICE_NAME targetName = {};
    targetName.header.adapterId = targetInfo.adapterId;
    targetName.header.id = targetInfo.id;
    targetName.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_TARGET_NAME;
    targetName.header.size = sizeof(targetName);

    if (DisplayConfigGetDeviceInfo(&targetName.header) != ERROR_SUCCESS) {
        return {};
    }

    return targetName;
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
 * Finds the active path index that drives the display with the given device path.
 *
 * @param paths
 *            - The active path array to search
 * @param devicePath
 *            - The device path to match
 *
 * @return The matching path index, or -1 if not found
 */
int findActivePathForDisplay(const vector<DISPLAYCONFIG_PATH_INFO> &paths, const wstring &devicePath) {
    for (size_t i = 0; i < paths.size(); i++) {
        const DISPLAYCONFIG_PATH_INFO &path = paths[i];

        if ((path.flags & DISPLAYCONFIG_PATH_ACTIVE) == 0) {
            continue;
        }

        if (devicePath == readTargetName(path.targetInfo).monitorDevicePath) {
            return (int) i;
        }
    }

    return -1;
}
