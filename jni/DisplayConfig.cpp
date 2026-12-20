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

static vector<string> queryVisibleDisplaysWithFlags(UINT32 flags, bool includeGeometry,
                                                    vector<int> *rotationsOut = nullptr);
static UINT32 readGdiNumber(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo);
static vector<string> queryKnownDisplaysByNumber();

/**
 * Sentinel returned when a source's GDI device number cannot be resolved, so such displays sort after every resolvable
 * one and numbering never regresses.
 */
static constexpr UINT32 GDI_NUMBER_UNRESOLVED = 0xFFFFFFFFu;

/**
 * Queries the full persisted display configuration (QDC_DATABASE_CURRENT), including inactive displays, into an owning
 * DisplayConfig.
 *
 * @return The display paths and modes for the current configuration, or an empty configuration on failure
 */
DisplayConfig queryDatabaseDisplayConfig() {
    DisplayConfig displayConfig = {};
    displayConfig.numPathInfoArrayElements = 0;
    displayConfig.numModeInfoArrayElements = 0;
    displayConfig.pathInfoArray = nullptr;
    displayConfig.modeInfoArray = nullptr;

    UINT32 numPath = 0;
    UINT32 numMode = 0;
    DISPLAYCONFIG_TOPOLOGY_ID topology = {};

    LONG sizeResult = GetDisplayConfigBufferSizes(QDC_DATABASE_CURRENT, &numPath, &numMode);

    if (sizeResult != ERROR_SUCCESS || numPath == 0 || numMode == 0) {
        return displayConfig;
    }

    DISPLAYCONFIG_PATH_INFO *pathArray = new DISPLAYCONFIG_PATH_INFO[numPath];
    DISPLAYCONFIG_MODE_INFO *modeArray = new DISPLAYCONFIG_MODE_INFO[numMode];

    SecureZeroMemory(pathArray, sizeof(DISPLAYCONFIG_PATH_INFO) * numPath);
    SecureZeroMemory(modeArray, sizeof(DISPLAYCONFIG_MODE_INFO) * numMode);

    LONG queryResult = QueryDisplayConfig(QDC_DATABASE_CURRENT, &numPath, pathArray, &numMode, modeArray, &topology);

    if (queryResult != ERROR_SUCCESS) {
        delete[] pathArray;
        delete[] modeArray;
        return displayConfig;
    }

    displayConfig.numPathInfoArrayElements = numPath;
    displayConfig.numModeInfoArrayElements = numMode;
    displayConfig.pathInfoArray = pathArray;
    displayConfig.modeInfoArray = modeArray;

    return displayConfig;
}

/**
 * Gets stable IDs for desktop-attached devices via EnumDisplayDevices.
 *
 * @return Stable display IDs for devices attached to the desktop
 */
vector<string> queryEnumDisplayDevicesIds() {
    DISPLAY_DEVICE displayDevice;
    SecureZeroMemory(&displayDevice, sizeof(DISPLAY_DEVICE));
    displayDevice.cb = sizeof(displayDevice);

    vector<string> displayIds;
    UINT32 index = 0;

    while (EnumDisplayDevices(NULL, index, &displayDevice, 0)) {
        if (displayDevice.StateFlags & DISPLAY_DEVICE_ATTACHED_TO_DESKTOP) {
            WCHAR nameBuf[32];
            lstrcpyW(nameBuf, displayDevice.DeviceName);

            EnumDisplayDevices(nameBuf, 0, &displayDevice, EDD_GET_DEVICE_INTERFACE_NAME);

            displayIds.push_back(buildStableDisplayId(displayDevice.DeviceID));
        }

        index++;
    }

    return displayIds;
}

/**
 * Gets stable IDs for the currently visible displays via QDC_ONLY_ACTIVE_PATHS, falling back to QDC_DATABASE_CURRENT.
 * Displays are ordered by ascending target id, matching how Windows Display Settings orders displays.
 *
 * @return Stable display IDs for the currently visible displays
 */
vector<string> queryVisibleDisplayIds() {
    vector<string> displayIds = queryVisibleDisplaysWithFlags(QDC_ONLY_ACTIVE_PATHS, false);

    if (!displayIds.empty()) {
        return displayIds;
    }

    return queryVisibleDisplaysWithFlags(QDC_DATABASE_CURRENT, false);
}

/**
 * Queries paths with the given flags and returns the stable ID of each visible display, ordered by ascending GDI
 * device number, which is how Windows Display Settings orders displays.
 *
 * @param flags
 *            - The QueryDisplayConfig flags selecting which paths to enumerate
 * @param includeGeometry
 *            - Whether each entry also carries resolution, refresh rate, DPI scale index, scaling mode, rotation, and
 *            position
 * @param rotationsOut
 *            - When non-null, receives each visible display's rotation in lockstep with the returned IDs
 *
 * @return The stable IDs of the visible displays, or their signatures when includeGeometry is set
 */
static vector<string> queryVisibleDisplaysWithFlags(UINT32 flags, bool includeGeometry, vector<int> *rotationsOut) {
    vector<string> visible;
    vector<VisibleDisplay> entries;

    UINT32 numPath = 0;
    UINT32 numMode = 0;
    DISPLAYCONFIG_TOPOLOGY_ID topology = {};

    LONG sizeResult = GetDisplayConfigBufferSizes(flags, &numPath, &numMode);

    if (sizeResult != ERROR_SUCCESS || numPath == 0 || numMode == 0) {
        return visible;
    }

    // Over-allocate to avoid ERROR_INVALID_PARAMETER from drivers that under-report the required sizes
    UINT32 allocPath = numPath + 4;
    UINT32 allocMode = numMode + 8;

    DISPLAYCONFIG_PATH_INFO *pathArray = new DISPLAYCONFIG_PATH_INFO[allocPath];
    DISPLAYCONFIG_MODE_INFO *modeArray = new DISPLAYCONFIG_MODE_INFO[allocMode];

    SecureZeroMemory(pathArray, sizeof(DISPLAYCONFIG_PATH_INFO) * allocPath);
    SecureZeroMemory(modeArray, sizeof(DISPLAYCONFIG_MODE_INFO) * allocMode);

    UINT32 queryPath = allocPath;
    UINT32 queryMode = allocMode;

    /*
     * QueryDisplayConfig requires a null topology pointer unless QDC_DATABASE_CURRENT is requested; passing a non-null
     * pointer with QDC_ONLY_ACTIVE_PATHS fails with ERROR_INVALID_PARAMETER
     */
    DISPLAYCONFIG_TOPOLOGY_ID *topologyOut = (flags == QDC_DATABASE_CURRENT) ? &topology : nullptr;

    LONG queryResult = QueryDisplayConfig(flags, &queryPath, pathArray, &queryMode, modeArray, topologyOut);

    if (queryResult != ERROR_SUCCESS) {
        delete[] pathArray;
        delete[] modeArray;
        return visible;
    }

    /*
     * The active paths report identity scaling while Windows scales through the desktop image, so a signature reads the
     * scaling mode that was set from the persisted configuration, queried once per check rather than once per display
     */
    DisplayConfig databaseConfig = includeGeometry ? queryDatabaseDisplayConfig() : DisplayConfig{};

    for (UINT32 i = 0; i < queryPath; i++) {
        const auto &path = pathArray[i];

        if ((path.flags & DISPLAYCONFIG_PATH_ACTIVE) == 0) {
            continue;
        }

        // Validate mode index
        if (path.sourceInfo.modeInfoIdx == DISPLAYCONFIG_PATH_MODE_IDX_INVALID ||
            path.sourceInfo.modeInfoIdx >= queryMode) {
            continue;
        }

        const auto &mode = modeArray[path.sourceInfo.modeInfoIdx];

        if (mode.infoType != DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE) {
            continue;
        }

        const auto &src = mode.sourceMode;

        // Treat zero-size or offscreen as not visible
        bool zeroSize = (src.width == 0 || src.height == 0);
        bool offscreen = (src.position.x <= -30000 || src.position.y <= -30000);

        if (zeroSize || offscreen) {
            continue;
        }

        string entry = readStableId(path.targetInfo);

        if (entry.empty()) {
            continue;
        }

        if (includeGeometry) {
            // Resolution so a mode change is reflected in the signature
            entry += "|" + to_string(src.width) + "x" + to_string(src.height);

            // Exact refresh rate rational so a refresh-rate-only change is reflected in the signature
            DISPLAYCONFIG_RATIONAL refreshRate = readRefreshRate(path, modeArray, queryMode);
            entry += "|f" + to_string(refreshRate.Numerator) + "/" + to_string(refreshRate.Denominator);

            // Relative current DPI scale index so a DPI scale change is reflected in the signature
            DISPLAYCONFIG_GET_DPI_SCALE_INDICES dpiIndices = {};
            dpiIndices.header.type = (DISPLAYCONFIG_DEVICE_INFO_TYPE) DISPLAYCONFIG_DEVICE_INFO_HEADER_GET_DPI_TYPE;
            dpiIndices.header.size = sizeof(dpiIndices);
            dpiIndices.header.adapterId = path.sourceInfo.adapterId;
            dpiIndices.header.id = path.sourceInfo.id;

            if (DisplayConfigGetDeviceInfo(&dpiIndices.header) == ERROR_SUCCESS) {
                entry += "|d" + to_string(dpiIndices.relativeCurrentDpiScaleIndex);
            }

            // Persisted scaling mode so a scaling-only change is reflected in the signature
            entry += "|s" + to_string((int) readPersistedScaling(databaseConfig, path.targetInfo));

            // Rotation and desktop position so an orientation or arrangement change is reflected in the signature
            entry += "|r" + to_string((int) path.targetInfo.rotation) + "|" + to_string(src.position.x) + "," +
                     to_string(src.position.y);
        }

        entries.push_back({readGdiNumber(path.sourceInfo), entry, (int) path.targetInfo.rotation});
    }

    delete[] pathArray;
    delete[] modeArray;

    // Order by ascending GDI device number to match how Windows Display Settings orders displays across all adapters
    stable_sort(entries.begin(), entries.end(),
                [](const VisibleDisplay &a, const VisibleDisplay &b) { return a.gdiNumber < b.gdiNumber; });

    visible.reserve(entries.size());

    if (rotationsOut != nullptr) {
        rotationsOut->reserve(entries.size());
    }

    for (const VisibleDisplay &display : entries) {
        visible.push_back(display.descriptor);

        // Emit the rotation in lockstep so callers can align orientation to the visible ID at the same index
        if (rotationsOut != nullptr) {
            rotationsOut->push_back(display.rotation);
        }
    }

    return visible;
}

/**
 * Reads the GDI device number of a path's source: the trailing integer of its \\.\DISPLAYn name. Windows Display
 * Settings orders and numbers displays by this value, and it resolves even for inactive retained displays, making it
 * the correct ordering key where target ids do not follow the on-screen order (for example a virtual-display adapter).
 *
 * @param sourceInfo
 *            - The path source to resolve
 *
 * @return The GDI device number, or GDI_NUMBER_UNRESOLVED if the name is unavailable
 */
static UINT32 readGdiNumber(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo) {
    DISPLAYCONFIG_SOURCE_DEVICE_NAME sourceName = {};
    sourceName.header.adapterId = sourceInfo.adapterId;
    sourceName.header.id = sourceInfo.id;
    sourceName.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_SOURCE_NAME;
    sourceName.header.size = sizeof(sourceName);

    if (DisplayConfigGetDeviceInfo(&sourceName.header) != ERROR_SUCCESS) {
        return GDI_NUMBER_UNRESOLVED;
    }

    // Walk to the end of the name, then back over its trailing digits to isolate the \\.\DISPLAYn index
    const wchar_t *name = sourceName.viewGdiDeviceName;
    size_t end = 0;

    while (name[end] != L'\0') {
        end++;
    }

    size_t start = end;

    while (start > 0 && name[start - 1] >= L'0' && name[start - 1] <= L'9') {
        start--;
    }

    if (start == end) {
        return GDI_NUMBER_UNRESOLVED;
    }

    UINT32 number = 0;

    for (size_t i = start; i < end; i++) {
        number = number * 10 + (UINT32) (name[i] - L'0');
    }

    return number;
}

/**
 * Gets each visible display's orientation, in the same order and with the same visibility filtering as
 * queryVisibleDisplayIds, so the returned rotation at a given index belongs to that same visible display.
 *
 * @return The rotation of each visible display, aligned index-for-index with queryVisibleDisplayIds
 */
vector<int> queryVisibleDisplayOrientations() {
    vector<int> rotations;
    queryVisibleDisplaysWithFlags(QDC_ONLY_ACTIVE_PATHS, false, &rotations);

    if (!rotations.empty()) {
        return rotations;
    }

    rotations.clear();
    queryVisibleDisplaysWithFlags(QDC_DATABASE_CURRENT, false, &rotations);

    return rotations;
}

/**
 * Gets the Windows Display Settings number of each given visible display. Each number is the display's rank among the
 * displays Windows still knows (active or retained after a disconnect). Taking the visible IDs as input avoids
 * re-querying them and keeps the result aligned with the caller's list. Falls back to a compact 1..N whenever a visible
 * display is missing from the ranking, so numbering never regresses.
 *
 * @param visibleIds
 *            - The visible display IDs to number, typically from queryVisibleDisplayIds
 *
 * @return The Windows display number of each given visible display, index-for-index with visibleIds
 */
vector<int> queryVisibleDisplayNumbers(const vector<string> &visibleIds) {
    vector<string> ranking = queryKnownDisplaysByNumber();
    vector<int> numbers(visibleIds.size(), 0);
    bool complete = !ranking.empty();

    for (size_t i = 0; i < visibleIds.size(); i++) {
        for (size_t rank = 0; rank < ranking.size(); rank++) {
            if (ranking[rank] == visibleIds[i]) {
                numbers[i] = (int) rank + 1;
                break;
            }
        }

        if (numbers[i] == 0) {
            complete = false;
        }
    }

    if (!complete) {
        for (size_t i = 0; i < numbers.size(); i++) {
            numbers[i] = (int) i + 1;
        }
    }

    return numbers;
}

/**
 * Ranks the displays Windows still knows by ascending GDI device number, returning their stable IDs in that order. A
 * display's 1-based position here is the number Windows Display Settings shows for it.
 *
 * @return The stable IDs of the known displays, ordered by ascending GDI device number
 */
static vector<string> queryKnownDisplaysByNumber() {
    vector<string> ordered;

    // QDC_ALL_PATHS keeps a disconnected display as an inactive path, so its retained slot preserves Windows' gaps
    UINT32 numPath = 0;
    UINT32 numMode = 0;

    if (GetDisplayConfigBufferSizes(QDC_ALL_PATHS, &numPath, &numMode) != ERROR_SUCCESS || numPath == 0) {
        return ordered;
    }

    // Over-allocate to avoid ERROR_INVALID_PARAMETER from drivers that under-report the required sizes
    UINT32 allocPath = numPath + 4;
    UINT32 allocMode = numMode + 8;

    DISPLAYCONFIG_PATH_INFO *pathArray = new DISPLAYCONFIG_PATH_INFO[allocPath];
    DISPLAYCONFIG_MODE_INFO *modeArray = new DISPLAYCONFIG_MODE_INFO[allocMode];

    SecureZeroMemory(pathArray, sizeof(DISPLAYCONFIG_PATH_INFO) * allocPath);
    SecureZeroMemory(modeArray, sizeof(DISPLAYCONFIG_MODE_INFO) * allocMode);

    UINT32 queryPath = allocPath;
    UINT32 queryMode = allocMode;

    if (QueryDisplayConfig(QDC_ALL_PATHS, &queryPath, pathArray, &queryMode, modeArray, nullptr) != ERROR_SUCCESS) {
        delete[] pathArray;
        delete[] modeArray;
        return ordered;
    }

    // Each known display's stable ID paired with the GDI device number that ranks it
    vector<pair<string, UINT32>> known;

    // Adapter+target keys already resolved, so the repeated QDC_ALL_PATHS paths for one target hit only one name lookup
    vector<pair<long long, UINT32>> seenTargets;

    for (UINT32 i = 0; i < queryPath; i++) {
        const auto &target = pathArray[i].targetInfo;

        // Pack the adapter LUID into one integer so targets dedup by a numeric compare, not a per-path string
        long long adapterKey = ((long long) target.adapterId.HighPart << 32) | (unsigned long) target.adapterId.LowPart;
        bool seenTarget = false;

        for (const pair<long long, UINT32> &key : seenTargets) {
            if (key.first == adapterKey && key.second == target.id) {
                seenTarget = true;
                break;
            }
        }

        if (seenTarget) {
            continue;
        }

        seenTargets.push_back({adapterKey, target.id});

        // A target Windows no longer keeps a name for is a stale spare slot, not a known display, so skip it
        string displayId = readStableId(target);

        UINT32 gdiNumber = readGdiNumber(pathArray[i].sourceInfo);

        if (displayId.empty()) {
            continue;
        }

        bool merged = false;

        for (pair<string, UINT32> &display : known) {
            if (display.first == displayId) {
                // The same display can appear under several targets, so rank it by its smallest GDI device number
                if (gdiNumber < display.second) {
                    display.second = gdiNumber;
                }

                merged = true;
                break;
            }
        }

        if (!merged) {
            known.push_back({displayId, gdiNumber});
        }
    }

    delete[] pathArray;
    delete[] modeArray;

    stable_sort(known.begin(), known.end(),
                [](const pair<string, UINT32> &a, const pair<string, UINT32> &b) { return a.second < b.second; });

    ordered.reserve(known.size());

    for (const pair<string, UINT32> &display : known) {
        ordered.push_back(display.first);
    }

    return ordered;
}

/**
 * Gets per-display mode signatures for the visible displays, using the same active-then-database fallback as
 * queryVisibleDisplayIds, then appends each display's Windows display number. Including the display number lets the
 * change notifier catch a numbering shift even when the active set is unchanged and a display is in the "Disconnect
 * this display" state.
 *
 * @return Signatures for the currently visible displays, each suffixed with its Windows display number
 */
vector<string> queryVisibleDisplaySignatures() {
    vector<string> signatures = queryVisibleDisplaysWithFlags(QDC_ONLY_ACTIVE_PATHS, true);

    if (signatures.empty()) {
        signatures = queryVisibleDisplaysWithFlags(QDC_DATABASE_CURRENT, true);
    }

    vector<string> ranking = queryKnownDisplaysByNumber();

    for (string &signature : signatures) {
        // The signature starts with the stable ID (no '|' in it), so match it against the known-display ranking
        string displayId = signature.substr(0, signature.find('|'));
        int number = 0;

        for (size_t rank = 0; rank < ranking.size(); rank++) {
            if (ranking[rank] == displayId) {
                number = (int) rank + 1;
                break;
            }
        }

        signature += "|n" + to_string(number);
    }

    return signatures;
}

/**
 * Gets the index of the given stable ID in the EnumDisplayDevices ID list.
 *
 * @param displayId
 *            - The stable display ID to locate
 *
 * @return The index, or 0 if not found
 */
int findEnumDisplayDevicesIndex(const string &displayId) {
    vector<string> displayIds = queryEnumDisplayDevicesIds();

    for (int i = 0; i < (int) displayIds.size(); i++) {
        const string &coreId = displayIds[i];

        // EnumDisplayDevices IDs carry no friendly-name suffix, so match the core that precedes it
        if (displayId.rfind(coreId, 0) == 0 && (displayId.size() == coreId.size() || displayId[coreId.size()] == '#')) {
            return i;
        }
    }

    return 0;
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
    auto trim = [](string &s) {
        while (!s.empty() && isspace(static_cast<unsigned char>(s.front()))) {
            s.erase(s.begin());
        }

        while (!s.empty() && isspace(static_cast<unsigned char>(s.back()))) {
            s.pop_back();
        }
    };

    trim(path);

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

        // A target is identified by its adapter and its ID on that adapter
        if (databaseTarget.id == targetInfo.id && databaseTarget.adapterId.LowPart == targetInfo.adapterId.LowPart &&
            databaseTarget.adapterId.HighPart == targetInfo.adapterId.HighPart) {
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
    UINT32 numPath = 0;
    UINT32 numMode = 0;

    if (GetDisplayConfigBufferSizes(QDC_ONLY_ACTIVE_PATHS, &numPath, &numMode) != ERROR_SUCCESS) {
        return false;
    }

    paths.assign(numPath, DISPLAYCONFIG_PATH_INFO{});
    modes.assign(numMode, DISPLAYCONFIG_MODE_INFO{});

    if (QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS, &numPath, paths.data(), &numMode, modes.data(), nullptr) !=
        ERROR_SUCCESS) {
        return false;
    }

    paths.resize(numPath);
    modes.resize(numMode);

    return true;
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

/**
 * Sets the source resolution and target refresh rate on the chosen path of the given arrays, clearing the target mode
 * so Windows recomputes the target timing for the new mode. The resolution is given as the display shows it in the
 * path's rotation.
 *
 * @param paths
 *            - The path array to update
 * @param modes
 *            - The mode array to update
 * @param pathIndex
 *            - Index of the path to reconfigure
 * @param width
 *            - Horizontal resolution to set, as the display shows it in the path's rotation
 * @param height
 *            - Vertical resolution to set, as the display shows it in the path's rotation
 * @param refreshRate
 *            - Target refresh rate (rational) to set
 *
 * @return Whether the path has a valid source mode to set
 */
bool updateCcdSourceMode(vector<DISPLAYCONFIG_PATH_INFO> &paths, vector<DISPLAYCONFIG_MODE_INFO> &modes, int pathIndex,
                         UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate) {
    DISPLAYCONFIG_PATH_INFO &path = paths[pathIndex];
    UINT32 sourceModeIdx = path.sourceInfo.modeInfoIdx;

    if (sourceModeIdx == DISPLAYCONFIG_PATH_MODE_IDX_INVALID || sourceModeIdx >= modes.size() ||
        modes[sourceModeIdx].infoType != DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE) {
        return false;
    }

    // The source mode holds the unrotated size, so a display turned to portrait takes the resolution's sides swapped
    DISPLAYCONFIG_ROTATION rotation = path.targetInfo.rotation;
    bool rotated = rotation == DISPLAYCONFIG_ROTATION_ROTATE90 || rotation == DISPLAYCONFIG_ROTATION_ROTATE270;
    modes[sourceModeIdx].sourceMode.width = rotated ? height : width;
    modes[sourceModeIdx].sourceMode.height = rotated ? width : height;

    // Request the refresh rate and clear the target mode index so Windows recomputes the target timing
    path.targetInfo.refreshRate = refreshRate;
    path.targetInfo.scanLineOrdering = DISPLAYCONFIG_SCANLINE_ORDERING_PROGRESSIVE;
    path.targetInfo.modeInfoIdx = DISPLAYCONFIG_PATH_MODE_IDX_INVALID;

    return true;
}

/**
 * Sets the source resolution and refresh rate on the chosen path of copies of the base arrays, then submits them to
 * SetDisplayConfig with the given flags. Taking the arrays by value keeps the caller's base config reusable.
 *
 * @param paths
 *            - A copy of the active path array (modified locally)
 * @param modes
 *            - A copy of the active mode array (modified locally)
 * @param pathIndex
 *            - Index of the path to reconfigure
 * @param width
 *            - Horizontal resolution to set, as the display shows it in the path's rotation
 * @param height
 *            - Vertical resolution to set, as the display shows it in the path's rotation
 * @param refreshRate
 *            - Target refresh rate (rational) to set
 * @param flags
 *            - SetDisplayConfig flags (e.g. SDC_VALIDATE or SDC_APPLY variants)
 *
 * @return The SetDisplayConfig result code
 */
LONG submitCcdSourceMode(vector<DISPLAYCONFIG_PATH_INFO> paths, vector<DISPLAYCONFIG_MODE_INFO> modes, int pathIndex,
                         UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate, UINT32 flags) {
    if (!updateCcdSourceMode(paths, modes, pathIndex, width, height, refreshRate)) {
        return ERROR_INVALID_PARAMETER;
    }

    return SetDisplayConfig((UINT32) paths.size(), paths.data(), (UINT32) modes.size(), modes.data(), flags);
}
