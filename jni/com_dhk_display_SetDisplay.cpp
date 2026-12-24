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
#include "com_dhk_display_SetDisplay.h"
#include "ArrangeDisplay.h"
#include "DisplayConfig.h"

#include <algorithm>
#include <jni.h>
#include <string>
#include <vector>
#include <windows.h>

using namespace std;

static vector<DisplaySettingsRequest> copyDisplaySettingsRequests(JNIEnv *env, jobjectArray displayIds,
                                                                  jintArray displaySettings);
static string copyStableId(JNIEnv *env, jstring displayId);
static int resolveDisplayIndex(const string &stableId);
static bool applyMergedDisplaySettings(const vector<DisplaySettingsRequest> &requests,
                                       const vector<DisplayRect> &savedRects);
static DISPLAYCONFIG_ROTATION toRotationValue(UINT32 orientation);
static bool updateCcdSourceMode(vector<DISPLAYCONFIG_PATH_INFO> &paths, vector<DISPLAYCONFIG_MODE_INFO> &modes,
                                int pathIndex, UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate);
static DISPLAYCONFIG_SCALING toScalingValue(UINT32 scalingMode);
static void setDisplayOrientation(UINT32 displayIndex, UINT32 orientation);
static LONG submitDisplayConfig(const DisplayConfig &config);
static bool setDisplayMode(const DisplaySettingsRequest &request);
static bool applyCcdSourceMode(const DisplaySettingsRequest &request);
static LONG submitCcdSourceMode(vector<DISPLAYCONFIG_PATH_INFO> paths, vector<DISPLAYCONFIG_MODE_INFO> modes,
                                int pathIndex, UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate,
                                UINT32 flags);
static bool applyLargestSelectableMode(const WCHAR *gdiDeviceName, UINT32 excludeWidth, UINT32 excludeHeight);
static void waitForCcdSourceModeResolution(UINT32 displayIndex, UINT32 width, UINT32 height);
static bool hasSourceModeResolution(const DisplayConfig &config, UINT32 displayIndex, UINT32 width, UINT32 height);
static void setDisplayScalingMode(UINT32 displayIndex, UINT32 scalingMode);
static void setDpiScalePercentage(UINT32 displayIndex, int32_t dpiScalePercentage);
static int32_t findDpiScaleIndex(int32_t dpiScalePercentage);
static bool readDpiScaleIndices(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo,
                                DISPLAYCONFIG_GET_DPI_SCALE_INDICES &scaleIndices);
static bool setRelativeDpiScaleIndex(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo, int32_t relativeDpiScaleIndex);
static void setHdrState(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo, bool enableHdr);

/**
 * Number of values in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_COUNT = com_dhk_display_SetDisplay_DISPLAY_SETTING_COUNT;

/**
 * Index of the horizontal resolution in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_WIDTH = com_dhk_display_SetDisplay_DISPLAY_SETTING_WIDTH;

/**
 * Index of the vertical resolution in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_HEIGHT = com_dhk_display_SetDisplay_DISPLAY_SETTING_HEIGHT;

/**
 * Index of the refresh rate's numerator in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_REFRESH_NUMERATOR = com_dhk_display_SetDisplay_DISPLAY_SETTING_REFRESH_NUMERATOR;

/**
 * Index of the refresh rate's denominator in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_REFRESH_DENOMINATOR =
    com_dhk_display_SetDisplay_DISPLAY_SETTING_REFRESH_DENOMINATOR;

/**
 * Index of the DPI scale percentage in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_DPI_SCALE_PERCENTAGE =
    com_dhk_display_SetDisplay_DISPLAY_SETTING_DPI_SCALE_PERCENTAGE;

/**
 * Index of the scaling mode in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_SCALING_MODE = com_dhk_display_SetDisplay_DISPLAY_SETTING_SCALING_MODE;

/**
 * Index of the orientation in each display's settings record.
 */
static constexpr int DISPLAY_SETTING_ORIENTATION = com_dhk_display_SetDisplay_DISPLAY_SETTING_ORIENTATION;

/**
 * Flags for applying a supplied CCD configuration and persisting it to the Windows display database.
 */
static const UINT32 SDC_SUPPLIED_APPLY_FLAGS = SDC_APPLY | SDC_USE_SUPPLIED_DISPLAY_CONFIG | SDC_SAVE_TO_DATABASE;

/**
 * Applies display settings (orientation, resolution, refresh rate, scaling mode, and DPI scale percentage) to one or
 * more displays, preserving their arrangement. Their modes and positions are applied in one reconfiguration when
 * Windows accepts it, and one display at a time otherwise.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 * @param displayIds
 *            - The stable display IDs of the displays to modify
 * @param displaySettings
 *            - The settings of each display, DISPLAY_SETTING_COUNT values per display in displayIds order
 */
JNIEXPORT void JNICALL Java_com_dhk_display_SetDisplay_setDisplays(JNIEnv *env, jobject obj, jobjectArray displayIds,
                                                                   jintArray displaySettings) {
    (void) obj;

    // Capture the arrangement before any change, so it can be reflowed around every display's new size
    vector<DisplayRect> savedRects = captureDisplayRects();

    vector<DisplaySettingsRequest> requests = copyDisplaySettingsRequests(env, displayIds, displaySettings);

    bool settingsMerged = applyMergedDisplaySettings(requests, savedRects);

    // Without a merged apply, every display is rotated first, so each mode is applied to its new orientation
    if (!settingsMerged) {
        for (const DisplaySettingsRequest &request : requests) {
            setDisplayOrientation(request.displayIndex, request.orientation);
        }
    }

    for (const DisplaySettingsRequest &request : requests) {
        // Without a merged apply, each display's mode is applied on its own
        bool modeApplied = settingsMerged || setDisplayMode(request);

        // Settle, so the scaling re-apply does not revert the resolution with a stale source mode
        if (modeApplied) {
            waitForCcdSourceModeResolution(request.displayIndex, request.width, request.height);
        }

        /*
         * The scaling mode is applied before the DPI scale percentage, because the scaling re-apply submits a full
         * display configuration and the DPI scale must be set last against the settled resolution
         */
        setDisplayScalingMode(request.displayIndex, request.scalingMode);

        setDpiScalePercentage(request.displayIndex, request.dpiScalePercentage);
    }

    // Reflow once more last, which submits nothing unless Windows or a later step moved a display out of place
    preserveArrangement(savedRects);
}

/**
 * Turns the Windows "Use HDR" setting of the given display on or off, leaving every other setting untouched. A display
 * without HDR is left alone.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 * @param displayId
 *            - The stable display ID of the display to modify
 * @param enableHdr
 *            - Whether to turn HDR on
 */
JNIEXPORT void JNICALL Java_com_dhk_display_SetDisplay_setHdr(JNIEnv *env, jobject obj, jstring displayId,
                                                              jboolean enableHdr) {
    (void) obj;
    string stableId = copyStableId(env, displayId);
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    // HDR belongs to the target an active path drives, so the display is found among the active paths
    if (stableId.empty() || !queryActiveDisplayConfig(paths, modes)) {
        return;
    }

    int pathIndex = findActivePathForDisplay(paths, stableId);

    // A display that disappeared since the caller checked is skipped, never resolved to another display
    if (pathIndex < 0) {
        return;
    }

    setHdrState(paths[pathIndex].targetInfo, enableHdr == JNI_TRUE);
}

/**
 * Sets only the DPI scale percentage of the given display, leaving its mode, scaling mode, and orientation untouched.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 * @param displayId
 *            - The stable display ID of the display to modify
 * @param dpiScalePercentage
 *            - The DPI scale percentage to apply
 */
JNIEXPORT void JNICALL Java_com_dhk_display_SetDisplay_setDpiScale(JNIEnv *env, jobject obj, jstring displayId,
                                                                   jint dpiScalePercentage) {
    (void) obj;
    string stableId = copyStableId(env, displayId);

    if (stableId.empty()) {
        return;
    }

    int displayIndex = resolveDisplayIndex(stableId);

    // A display that disappeared since the caller checked is skipped, never resolved to another display
    if (displayIndex < 0) {
        return;
    }

    setDpiScalePercentage((UINT32) displayIndex, (int32_t) dpiScalePercentage);
}

/**
 * Reads the requested settings of each display from the display IDs and their flat settings records, skipping a display
 * that is no longer in the persisted configuration.
 *
 * @param env
 *            - The JNI environment pointer
 * @param displayIds
 *            - The stable display IDs of the displays to modify
 * @param displaySettings
 *            - The settings of each display, DISPLAY_SETTING_COUNT values per display in displayIds order
 *
 * @return The requested settings of each display that can be modified, in displayIds order
 */
static vector<DisplaySettingsRequest> copyDisplaySettingsRequests(JNIEnv *env, jobjectArray displayIds,
                                                                  jintArray displaySettings) {
    vector<DisplaySettingsRequest> requests;

    if (displayIds == nullptr || displaySettings == nullptr) {
        return requests;
    }

    jsize displayCount = env->GetArrayLength(displayIds);

    if (env->GetArrayLength(displaySettings) != displayCount * DISPLAY_SETTING_COUNT) {
        return requests;
    }

    vector<jint> settings((size_t) displayCount * DISPLAY_SETTING_COUNT);
    env->GetIntArrayRegion(displaySettings, 0, (jsize) settings.size(), settings.data());

    for (jsize requestIndex = 0; requestIndex < displayCount; requestIndex++) {
        jstring displayId = (jstring) env->GetObjectArrayElement(displayIds, requestIndex);
        string stableId = copyStableId(env, displayId);

        if (displayId != nullptr) {
            env->DeleteLocalRef(displayId);
        }

        if (stableId.empty()) {
            continue;
        }

        int displayIndex = resolveDisplayIndex(stableId);

        // A display that disappeared since the caller checked is skipped, never resolved to another display
        if (displayIndex < 0) {
            continue;
        }

        const jint *record = settings.data() + (size_t) requestIndex * DISPLAY_SETTING_COUNT;

        DisplaySettingsRequest request = {};
        request.stableId = stableId;
        request.displayIndex = (UINT32) displayIndex;
        request.width = (UINT32) record[DISPLAY_SETTING_WIDTH];
        request.height = (UINT32) record[DISPLAY_SETTING_HEIGHT];
        request.refreshRate.Numerator = (UINT32) record[DISPLAY_SETTING_REFRESH_NUMERATOR];
        request.refreshRate.Denominator = (UINT32) record[DISPLAY_SETTING_REFRESH_DENOMINATOR];
        request.dpiScalePercentage = (int32_t) record[DISPLAY_SETTING_DPI_SCALE_PERCENTAGE];
        request.scalingMode = (UINT32) record[DISPLAY_SETTING_SCALING_MODE];
        request.orientation = (UINT32) record[DISPLAY_SETTING_ORIENTATION];

        requests.push_back(request);
    }

    return requests;
}

/**
 * Copies a stable display ID out of the virtual machine, releasing the string's characters before returning.
 *
 * @param env
 *            - The JNI environment pointer
 * @param displayId
 *            - The stable display ID to copy
 *
 * @return The stable display ID, or an empty string when the ID is null or its characters cannot be read
 */
static string copyStableId(JNIEnv *env, jstring displayId) {
    if (displayId == nullptr) {
        return "";
    }

    const char *displayIdChars = env->GetStringUTFChars(displayId, nullptr);

    if (displayIdChars == nullptr) {
        return "";
    }

    string stableId = displayIdChars;
    env->ReleaseStringUTFChars(displayId, displayIdChars);

    return stableId;
}

/**
 * Resolves a stable display ID to the index of its path in the persisted configuration (QDC_DATABASE_CURRENT), which
 * the orientation, settle wait, scaling, and DPI steps index into.
 *
 * @param stableId
 *            - The stable display ID to resolve
 *
 * @return The path index, or -1 if the display is not in the persisted configuration
 */
static int resolveDisplayIndex(const string &stableId) {
    return findPathForDisplay(queryDatabaseDisplayConfig(), stableId);
}

/**
 * Applies every display's orientation, mode, scaling, and arranged position in one strict reconfiguration, sparing the
 * separate rotation, a reconfiguration per display, the scaling re-apply, and the separate arrangement. Every other
 * display keeps its persisted scaling, and displays that cannot be merged are left to the per-display apply.
 *
 * @param requests
 *            - The requested settings of each display
 * @param savedRects
 *            - The desktop rectangle of every active display before the change, whose arrangement is preserved
 *
 * @return Whether every display's orientation and mode were applied
 */
static bool applyMergedDisplaySettings(const vector<DisplaySettingsRequest> &requests,
                                       const vector<DisplayRect> &savedRects) {
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (requests.empty() || !queryActiveDisplayConfig(paths, modes)) {
        return false;
    }

    // Every display keeps its persisted scaling, since the active paths report the scaling Windows is effectively doing
    restorePersistedScaling(paths, queryDatabaseDisplayConfig());

    vector<UINT32> requestedSourceModeIndices;

    for (const DisplaySettingsRequest &request : requests) {
        int pathIndex = findActivePathForDisplay(paths, request.stableId);

        if (pathIndex < 0) {
            return false;
        }

        UINT32 sourceModeIndex = paths[pathIndex].sourceInfo.modeInfoIdx;

        // Displays sharing a source would all take the last resolution, so they are applied one display at a time
        for (UINT32 requestedSourceModeIndex : requestedSourceModeIndices) {
            if (requestedSourceModeIndex == sourceModeIndex) {
                return false;
            }
        }

        requestedSourceModeIndices.push_back(sourceModeIndex);

        // Rotate the path before its resolution is set, since the source mode takes the resolution in its rotation
        paths[pathIndex].targetInfo.rotation = toRotationValue(request.orientation);

        if (!updateCcdSourceMode(paths, modes, pathIndex, request.width, request.height, request.refreshRate)) {
            return false;
        }

        paths[pathIndex].targetInfo.scaling = toScalingValue(request.scalingMode);
    }

    // Arrange a copy of the modes, so a rejected arrangement still leaves the plain merge to apply
    vector<DISPLAYCONFIG_MODE_INFO> arrangedModes = modes;

    if (updateDisplayArrangement(savedRects, paths, arrangedModes) &&
        SetDisplayConfig((UINT32) paths.size(), paths.data(), (UINT32) arrangedModes.size(), arrangedModes.data(),
                         SDC_SUPPLIED_APPLY_FLAGS) == ERROR_SUCCESS) {
        return true;
    }

    // Only a strict apply merges, so Windows never adjusts more of the configuration than the per-display apply allows
    return SetDisplayConfig((UINT32) paths.size(), paths.data(), (UINT32) modes.size(), modes.data(),
                            SDC_SUPPLIED_APPLY_FLAGS) == ERROR_SUCCESS;
}

/**
 * Maps an app orientation to its DISPLAYCONFIG_ROTATION value.
 *
 * @param orientation
 *            - The orientation to map (0 = landscape, 1 = portrait, 2 = inverted landscape, 3 = inverted portrait)
 *
 * @return The DISPLAYCONFIG_ROTATION value, defaulting to landscape for unknown orientations
 */
static DISPLAYCONFIG_ROTATION toRotationValue(UINT32 orientation) {
    switch (orientation) {
    case 0:
        // Landscape mode
        return DISPLAYCONFIG_ROTATION_IDENTITY;
    case 1:
        // Portrait mode
        return DISPLAYCONFIG_ROTATION_ROTATE90;
    case 2:
        // Inverted landscape mode
        return DISPLAYCONFIG_ROTATION_ROTATE180;
    case 3:
        // Inverted portrait mode
        return DISPLAYCONFIG_ROTATION_ROTATE270;
    default:
        // Landscape mode
        return DISPLAYCONFIG_ROTATION_IDENTITY;
    }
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
static bool updateCcdSourceMode(vector<DISPLAYCONFIG_PATH_INFO> &paths, vector<DISPLAYCONFIG_MODE_INFO> &modes,
                                int pathIndex, UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate) {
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
 * Maps an app scaling mode to its DISPLAYCONFIG_SCALING value.
 *
 * @param scalingMode
 *            - The scaling mode to map (0 = aspect ratio, 1 = stretched, 2 = centered)
 *
 * @return The DISPLAYCONFIG_SCALING value, defaulting to aspect ratio for unknown modes
 */
static DISPLAYCONFIG_SCALING toScalingValue(UINT32 scalingMode) {
    switch (scalingMode) {
    case 1:
        // Stretch to fill panel
        return DISPLAYCONFIG_SCALING_STRETCHED;
    case 2:
        // Centered in panel
        return DISPLAYCONFIG_SCALING_CENTERED;
    default:
        // Preserve aspect ratio
        return DISPLAYCONFIG_SCALING_ASPECTRATIOCENTEREDMAX;
    }
}

/**
 * Sets the orientation for the given display.
 *
 * @param displayIndex
 *            - The QueryDisplayConfig index of the display to modify
 * @param orientation
 *            - The orientation (0 = landscape, 1 = portrait, 2 = inverted landscape, 3 = inverted portrait)
 */
static void setDisplayOrientation(UINT32 displayIndex, UINT32 orientation) {
    DISPLAYCONFIG_ROTATION rotation = toRotationValue(orientation);
    DisplayConfig displayConfig = queryDatabaseDisplayConfig();

    if (displayIndex >= displayConfig.numPathInfoArrayElements) {
        return;
    }

    // Skip the reconfiguration when the display is already in the requested orientation
    if (displayConfig.pathInfoArray[displayIndex].targetInfo.rotation == rotation) {
        return;
    }

    displayConfig.pathInfoArray[displayIndex].targetInfo.rotation = rotation;

    submitDisplayConfig(displayConfig);
}

/**
 * Applies a supplied display configuration through SetDisplayConfig using the standard apply-and-persist flags.
 *
 * @param config
 *            - The display configuration to apply
 *
 * @return The SetDisplayConfig result code
 */
static LONG submitDisplayConfig(const DisplayConfig &config) {
    return SetDisplayConfig(config.numPathInfoArrayElements, config.pathInfoArray, config.numModeInfoArrayElements,
                            config.modeInfoArray, SDC_SUPPLIED_APPLY_FLAGS);
}

/**
 * Sets a display's resolution and exact refresh rate through the CCD API, so an existing mode is selected and Windows
 * never creates one. A driver-virtualized (DSR/VSR) resolution can need a larger current mode to be selectable, so a
 * failed apply is retried from the largest one, and the original mode is restored if the retry fails too.
 *
 * @param request
 *            - The requested settings of the display to modify
 *
 * @return Whether the resolution was applied
 */
static bool setDisplayMode(const DisplaySettingsRequest &request) {
    if (applyCcdSourceMode(request)) {
        return true;
    }

    DisplayConfig displayConfig = queryDatabaseDisplayConfig();

    if (request.displayIndex >= displayConfig.numPathInfoArrayElements) {
        return false;
    }

    wstring gdiDeviceName = readGdiDeviceName(displayConfig.pathInfoArray[request.displayIndex].sourceInfo);

    if (gdiDeviceName.empty()) {
        return false;
    }

    // Capture the current (still original) mode before stepping so it can be restored if the retry also fails
    DEVMODEW originalMode = {};
    originalMode.dmSize = sizeof(originalMode);
    bool originalModeRead = EnumDisplaySettingsW(gdiDeviceName.c_str(), ENUM_CURRENT_SETTINGS, &originalMode);

    if (!applyLargestSelectableMode(gdiDeviceName.c_str(), request.width, request.height)) {
        return false;
    }

    // Let the driver re-enumerate the resolutions available from the intermediate mode before retrying
    Sleep(100);

    if (applyCcdSourceMode(request)) {
        return true;
    }

    // The target still would not apply, so restore the original mode rather than leaving the intermediate one
    if (originalModeRead) {
        originalMode.dmFields = DM_PELSWIDTH | DM_PELSHEIGHT | DM_BITSPERPEL | DM_DISPLAYFREQUENCY;
        ChangeDisplaySettingsExW(gdiDeviceName.c_str(), &originalMode, NULL, CDS_UPDATEREGISTRY, NULL);
    }

    return false;
}

/**
 * Applies a display's requested resolution and exact refresh rate to the active configuration the way Windows Advanced
 * Display Settings does, which accepts combinations the legacy API rejects, such as a GPU-scaled custom resolution at
 * an alternate rate.
 *
 * @param request
 *            - The requested settings of the display to modify
 *
 * @return Whether the mode was applied
 */
static bool applyCcdSourceMode(const DisplaySettingsRequest &request) {
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (!queryActiveDisplayConfig(paths, modes)) {
        return false;
    }

    int pathIndex = findActivePathForDisplay(paths, request.stableId);

    if (pathIndex < 0) {
        return false;
    }

    // Strict apply first, so an existing mode is selected without disturbing the rest of the configuration
    if (submitCcdSourceMode(paths, modes, pathIndex, request.width, request.height, request.refreshRate,
                            SDC_SUPPLIED_APPLY_FLAGS) == ERROR_SUCCESS) {
        return true;
    }

    // Then retry letting Windows adjust the remainder of the configuration around the requested mode
    return submitCcdSourceMode(paths, modes, pathIndex, request.width, request.height, request.refreshRate,
                               SDC_SUPPLIED_APPLY_FLAGS | SDC_ALLOW_CHANGES) == ERROR_SUCCESS;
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
static LONG submitCcdSourceMode(vector<DISPLAYCONFIG_PATH_INFO> paths, vector<DISPLAYCONFIG_MODE_INFO> modes,
                                int pathIndex, UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate,
                                UINT32 flags) {
    if (!updateCcdSourceMode(paths, modes, pathIndex, width, height, refreshRate)) {
        return ERROR_INVALID_PARAMETER;
    }

    return SetDisplayConfig((UINT32) paths.size(), paths.data(), (UINT32) modes.size(), modes.data(), flags);
}

/**
 * Applies the largest currently selectable display mode, excluding the given resolution. Driver-virtualized (DSR/VSR)
 * resolutions are only offered when the current mode is large enough, so stepping through the largest real mode makes a
 * high virtualized resolution selectable from a small current mode.
 *
 * @param gdiDeviceName
 *            - The GDI device name of the display to modify
 * @param excludeWidth
 *            - A horizontal resolution to skip (the eventual target)
 * @param excludeHeight
 *            - A vertical resolution to skip (the eventual target)
 *
 * @return Whether an intermediate mode was applied
 */
static bool applyLargestSelectableMode(const WCHAR *gdiDeviceName, UINT32 excludeWidth, UINT32 excludeHeight) {
    vector<SIZE> resolutions;

    for (DWORD modeIndex = 0;; modeIndex++) {
        DEVMODEW mode = {};
        mode.dmSize = sizeof(mode);

        if (!EnumDisplaySettingsW(gdiDeviceName, modeIndex, &mode)) {
            break;
        }

        bool excluded = mode.dmPelsWidth == excludeWidth && mode.dmPelsHeight == excludeHeight;

        if (!excluded && mode.dmPelsWidth > 0 && mode.dmPelsHeight > 0) {
            resolutions.push_back({(LONG) mode.dmPelsWidth, (LONG) mode.dmPelsHeight});
        }
    }

    // Each test is slow, so the largest resolutions come first and the first one the display accepts ends the search
    stable_sort(resolutions.begin(), resolutions.end(), [](const SIZE &first, const SIZE &second) {
        return (long long) first.cx * first.cy > (long long) second.cx * second.cy;
    });

    for (const SIZE &resolution : resolutions) {
        DEVMODEW candidate = {};
        candidate.dmSize = sizeof(candidate);
        candidate.dmPelsWidth = (DWORD) resolution.cx;
        candidate.dmPelsHeight = (DWORD) resolution.cy;
        candidate.dmFields = DM_PELSWIDTH | DM_PELSHEIGHT;

        if (ChangeDisplaySettingsExW(gdiDeviceName, &candidate, NULL, CDS_TEST, NULL) == DISP_CHANGE_SUCCESSFUL) {
            return ChangeDisplaySettingsExW(gdiDeviceName, &candidate, NULL, CDS_UPDATEREGISTRY, NULL) ==
                   DISP_CHANGE_SUCCESSFUL;
        }
    }

    return false;
}

/**
 * Waits a bounded time until the CCD database reports the given resolution for the display. The database can lag behind
 * a large change, and setDisplayScalingMode submits the configuration it reads from there, so submitting a stale one
 * would revert the resolution.
 *
 * @param displayIndex
 *            - The QueryDisplayConfig index of the display to check
 * @param width
 *            - The horizontal resolution to wait for, as the display shows it in its rotation
 * @param height
 *            - The vertical resolution to wait for, as the display shows it in its rotation
 */
static void waitForCcdSourceModeResolution(UINT32 displayIndex, UINT32 width, UINT32 height) {
    const int MAX_ATTEMPTS = 20;
    const DWORD RETRY_DELAY_MS = 50;

    for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
        if (hasSourceModeResolution(queryDatabaseDisplayConfig(), displayIndex, width, height)) {
            return;
        }

        Sleep(RETRY_DELAY_MS);
    }
}

/**
 * Reports whether the given configuration holds the given resolution for a display.
 *
 * @param config
 *            - The display configuration to check
 * @param displayIndex
 *            - The index of the display's path in the configuration
 * @param width
 *            - The horizontal resolution to match, as the display shows it in its rotation
 * @param height
 *            - The vertical resolution to match, as the display shows it in its rotation
 *
 * @return Whether the display's source mode has the resolution
 */
static bool hasSourceModeResolution(const DisplayConfig &config, UINT32 displayIndex, UINT32 width, UINT32 height) {
    if (displayIndex >= config.numPathInfoArrayElements) {
        return false;
    }

    const DISPLAYCONFIG_PATH_INFO &path = config.pathInfoArray[displayIndex];
    UINT32 sourceModeIndex = path.sourceInfo.modeInfoIdx;

    if (sourceModeIndex == DISPLAYCONFIG_PATH_MODE_IDX_INVALID || sourceModeIndex >= config.numModeInfoArrayElements ||
        config.modeInfoArray[sourceModeIndex].infoType != DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE) {
        return false;
    }

    const DISPLAYCONFIG_SOURCE_MODE &sourceMode = config.modeInfoArray[sourceModeIndex].sourceMode;
    DISPLAYCONFIG_ROTATION rotation = path.targetInfo.rotation;

    // The source mode holds the unrotated size, so its sides are swapped to match what a rotated display shows
    if (rotation == DISPLAYCONFIG_ROTATION_ROTATE90 || rotation == DISPLAYCONFIG_ROTATION_ROTATE270) {
        return sourceMode.height == width && sourceMode.width == height;
    }

    return sourceMode.width == width && sourceMode.height == height;
}

/**
 * Sets the scaling mode for the given display.
 *
 * @param displayIndex
 *            - The QueryDisplayConfig index of the display to modify
 * @param scalingMode
 *            - The scaling mode to apply (0 = aspect ratio, 1 = stretched, 2 = centered)
 */
static void setDisplayScalingMode(UINT32 displayIndex, UINT32 scalingMode) {
    DisplayConfig displayConfig = queryDatabaseDisplayConfig();

    if (displayIndex >= displayConfig.numPathInfoArrayElements) {
        return;
    }

    DISPLAYCONFIG_SCALING scaling = toScalingValue(scalingMode);

    // Skip the reconfiguration when the display already uses the requested scaling mode
    if (displayConfig.pathInfoArray[displayIndex].targetInfo.scaling == scaling) {
        return;
    }

    displayConfig.pathInfoArray[displayIndex].targetInfo.scaling = scaling;

    submitDisplayConfig(displayConfig);
}

/**
 * Sets the DPI scale percentage for the given display.
 *
 * @param displayIndex
 *            - The QueryDisplayConfig index of the display to modify
 * @param dpiScalePercentage
 *            - The DPI scale percentage to apply (e.g. 100, 125, 150)
 */
static void setDpiScalePercentage(UINT32 displayIndex, int32_t dpiScalePercentage) {
    int32_t targetAbsoluteIndex = findDpiScaleIndex(dpiScalePercentage);

    // Ignore unsupported percentages rather than applying a wrong value
    if (targetAbsoluteIndex < 0) {
        return;
    }

    /*
     * Applying a DPI scale right after a resolution change is racy, since Windows may still be recomputing the
     * resolution-dependent baseline and can transiently report a low maximum or fail the query/set. Each attempt
     * therefore re-queries the baseline from a fresh configuration and verifies the applied scale, retrying briefly
     */
    const int MAX_ATTEMPTS = 8;
    const DWORD RETRY_DELAY_MS = 40;
    bool primed = false;

    for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
        DisplayConfig displayConfig = queryDatabaseDisplayConfig();

        if (displayIndex >= displayConfig.numPathInfoArrayElements) {
            return;
        }

        const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo = displayConfig.pathInfoArray[displayIndex].sourceInfo;
        DISPLAYCONFIG_GET_DPI_SCALE_INDICES scaleIndices = {};

        // Acting on a zeroed baseline would apply a wrong value, so wait briefly and retry on failure
        if (!readDpiScaleIndices(sourceInfo, scaleIndices)) {
            Sleep(RETRY_DELAY_MS);
            continue;
        }

        /*
         * DPI indices are relative to the display's recommended scale, whose absolute index is the magnitude of the
         * relative minimum (absolute index 0 is the global minimum). Work in absolute indices so the math does not
         * depend on which scale is currently recommended
         */
        int32_t recommendedAbsoluteIndex = abs(scaleIndices.relativeMinimumDpiScaleIndex);
        int32_t maxAbsoluteIndex = recommendedAbsoluteIndex + scaleIndices.relativeMaximumDpiScaleIndex;
        int32_t currentAbsoluteIndex = recommendedAbsoluteIndex + scaleIndices.relativeCurrentDpiScaleIndex;

        /*
         * On the first apply of a new resolution the reported maximum can be too low to include the target, so commit a
         * valid in-range scale once to make Windows finalize the baseline, then re-query on the next attempt. On the
         * final attempt fall through and apply the best available scale rather than nothing
         */
        if (targetAbsoluteIndex > maxAbsoluteIndex && attempt < MAX_ATTEMPTS - 1) {
            if (!primed) {
                int32_t primeAbsoluteIndex = (currentAbsoluteIndex == maxAbsoluteIndex) ? 0 : maxAbsoluteIndex;
                setRelativeDpiScaleIndex(sourceInfo, primeAbsoluteIndex - recommendedAbsoluteIndex);
                primed = true;
            }

            Sleep(RETRY_DELAY_MS);
            continue;
        }

        // Clamp to the range this display actually supports, otherwise the set is silently rejected
        int32_t desiredAbsoluteIndex =
            (targetAbsoluteIndex > maxAbsoluteIndex) ? maxAbsoluteIndex : targetAbsoluteIndex;

        // Already at the desired scale; nothing to do
        if (currentAbsoluteIndex == desiredAbsoluteIndex) {
            return;
        }

        // On failure, wait briefly and retry against a freshly queried configuration
        if (!setRelativeDpiScaleIndex(sourceInfo, desiredAbsoluteIndex - recommendedAbsoluteIndex)) {
            Sleep(RETRY_DELAY_MS);
            continue;
        }

        /*
         * Verify against the absolute scale actually in effect. If the baseline was still stale when this attempt
         * computed the relative index, the applied absolute scale will not match, so re-query (which also lets the
         * reconfiguration settle) and try again
         */
        DISPLAYCONFIG_GET_DPI_SCALE_INDICES appliedIndices = {};

        if (readDpiScaleIndices(sourceInfo, appliedIndices)) {
            int32_t appliedAbsoluteIndex =
                abs(appliedIndices.relativeMinimumDpiScaleIndex) + appliedIndices.relativeCurrentDpiScaleIndex;

            if (appliedAbsoluteIndex == desiredAbsoluteIndex) {
                return;
            }
        }

        // Not yet applied; let the reconfiguration settle and try again
        Sleep(RETRY_DELAY_MS);
    }
}

/**
 * Finds the absolute index of a DPI scale percentage among the scales Windows can apply.
 *
 * @param dpiScalePercentage
 *            - The DPI scale percentage to find (e.g. 100, 125, 150)
 *
 * @return The index into DPI_SCALE_PERCENTAGES, or -1 when Windows has no such scale
 */
static int32_t findDpiScaleIndex(int32_t dpiScalePercentage) {
    for (int32_t scaleIndex = 0; scaleIndex < DPI_SCALE_PERCENTAGE_COUNT; scaleIndex++) {
        if (DPI_SCALE_PERCENTAGES[scaleIndex] == dpiScalePercentage) {
            return scaleIndex;
        }
    }

    return -1;
}

/**
 * Reads the DPI scale indices of the display on the given path source, relative to its recommended scale.
 *
 * @param sourceInfo
 *            - The path source of the display to read
 * @param scaleIndices
 *            - Receives the relative minimum, current, and maximum DPI scale indices
 *
 * @return Whether the indices were read
 */
static bool readDpiScaleIndices(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo,
                                DISPLAYCONFIG_GET_DPI_SCALE_INDICES &scaleIndices) {
    scaleIndices.header.type = (DISPLAYCONFIG_DEVICE_INFO_TYPE) DISPLAYCONFIG_DEVICE_INFO_HEADER_GET_DPI_TYPE;
    scaleIndices.header.size = sizeof(scaleIndices);
    scaleIndices.header.adapterId = sourceInfo.adapterId;
    scaleIndices.header.id = sourceInfo.id;

    return DisplayConfigGetDeviceInfo(&scaleIndices.header) == ERROR_SUCCESS;
}

/**
 * Sets the DPI scale of the display on the given path source.
 *
 * @param sourceInfo
 *            - The path source of the display to modify
 * @param relativeDpiScaleIndex
 *            - The DPI scale index to apply, relative to the display's recommended scale
 *
 * @return Whether Windows accepted the scale
 */
static bool setRelativeDpiScaleIndex(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo, int32_t relativeDpiScaleIndex) {
    DISPLAYCONFIG_SET_DPI_SCALE_INDEX scaleIndex = {};
    scaleIndex.header.type = (DISPLAYCONFIG_DEVICE_INFO_TYPE) DISPLAYCONFIG_DEVICE_INFO_HEADER_SET_DPI_TYPE;
    scaleIndex.header.size = sizeof(scaleIndex);
    scaleIndex.header.adapterId = sourceInfo.adapterId;
    scaleIndex.header.id = sourceInfo.id;
    scaleIndex.relativeDpiScaleIndex = relativeDpiScaleIndex;

    return DisplayConfigSetDeviceInfo(&scaleIndex.header) == ERROR_SUCCESS;
}

/**
 * Turns the Windows "Use HDR" setting of the display on the given path target on or off, through the API family that
 * reports its HDR support, so a display without HDR is never switched into another color mode.
 *
 * @param targetInfo
 *            - The path target of the display to change
 * @param enableHdr
 *            - Whether to turn HDR on
 */
static void setHdrState(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo, bool enableHdr) {
    DISPLAYCONFIG_GET_ADVANCED_COLOR_INFO_2 colorInfo = {};
    colorInfo.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_ADVANCED_COLOR_INFO_2;
    colorInfo.header.size = sizeof(colorInfo);
    colorInfo.header.adapterId = targetInfo.adapterId;
    colorInfo.header.id = targetInfo.id;

    // Windows 11 24H2 answers this query and sets HDR through its own call, skipping a display without HDR
    if (DisplayConfigGetDeviceInfo(&colorInfo.header) == ERROR_SUCCESS) {
        if (!colorInfo.highDynamicRangeSupported) {
            return;
        }

        DISPLAYCONFIG_SET_HDR_STATE hdrState = {};
        hdrState.header.type = DISPLAYCONFIG_DEVICE_INFO_SET_HDR_STATE;
        hdrState.header.size = sizeof(hdrState);
        hdrState.header.adapterId = targetInfo.adapterId;
        hdrState.header.id = targetInfo.id;
        hdrState.enableHdr = enableHdr;

        DisplayConfigSetDeviceInfo(&hdrState.header);
        return;
    }

    // Windows versions before 11 24H2 reject the query above, so the Windows 10 query and call are used instead
    DISPLAYCONFIG_GET_ADVANCED_COLOR_INFO legacyColorInfo = {};
    legacyColorInfo.header.type = DISPLAYCONFIG_DEVICE_INFO_GET_ADVANCED_COLOR_INFO;
    legacyColorInfo.header.size = sizeof(legacyColorInfo);
    legacyColorInfo.header.adapterId = targetInfo.adapterId;
    legacyColorInfo.header.id = targetInfo.id;

    if (DisplayConfigGetDeviceInfo(&legacyColorInfo.header) != ERROR_SUCCESS) {
        return;
    }

    // The Windows 10 call would switch the wide color of an SDR display, so a display without HDR is left alone
    if (!legacyColorInfo.advancedColorSupported || legacyColorInfo.wideColorEnforced) {
        return;
    }

    DISPLAYCONFIG_SET_ADVANCED_COLOR_STATE colorState = {};
    colorState.header.type = DISPLAYCONFIG_DEVICE_INFO_SET_ADVANCED_COLOR_STATE;
    colorState.header.size = sizeof(colorState);
    colorState.header.adapterId = targetInfo.adapterId;
    colorState.header.id = targetInfo.id;
    colorState.enableAdvancedColor = enableHdr;

    DisplayConfigSetDeviceInfo(&colorState.header);
}
