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
#pragma once

#include <Windows.h>
#include <cstdint>
#include <string>
#include <vector>

/**
 * Number of entries in DPI_SCALE_PERCENTAGES.
 */
static constexpr int32_t DPI_SCALE_PERCENTAGE_COUNT = 12;

/**
 * Supported DPI scale percentages, in ascending order, that Windows can apply.
 */
static constexpr int32_t DPI_SCALE_PERCENTAGES[DPI_SCALE_PERCENTAGE_COUNT] = {100, 125, 150, 175, 200, 225,
                                                                              250, 300, 350, 400, 450, 500};

/**
 * DisplayConfigGetDeviceInfo type value for reading the relative DPI scale indices. Undocumented but identical and
 * stable on Windows 10 and 11; callers must check ERROR_SUCCESS and degrade gracefully.
 */
static const int32_t DISPLAYCONFIG_DEVICE_INFO_HEADER_GET_DPI_TYPE = -3;

/**
 * DisplayConfigSetDeviceInfo type value for setting the relative DPI scale index. Undocumented but identical and
 * stable on Windows 10 and 11; callers must check the result and degrade gracefully.
 */
static const int32_t DISPLAYCONFIG_DEVICE_INFO_HEADER_SET_DPI_TYPE = -4;

/**
 * Minimum effective (logical) long-edge resolution kept usable when capping the max DPI scale, so a higher scale is
 * offered only while the raw long edge divided by that scale stays at or above this floor.
 */
static const int32_t MIN_EFFECTIVE_LONG_EDGE = 800;

/**
 * Minimum effective (logical) short-edge resolution kept usable when capping the max DPI scale, applied together with
 * MIN_EFFECTIVE_LONG_EDGE so the offered scale set is orientation-independent.
 */
static const int32_t MIN_EFFECTIVE_SHORT_EDGE = 600;

/**
 * Relative DPI scale indices (minimum, current, maximum) from the recommended scale.
 */
struct DISPLAYCONFIG_GET_DPI_SCALE_INDICES {
    /**
     * Standard device-info header identifying the source adapter and ID.
     */
    DISPLAYCONFIG_DEVICE_INFO_HEADER header;

    /**
     * Minimum DPI scale index relative to the recommended scale.
     */
    int32_t relativeMinimumDpiScaleIndex;

    /**
     * Current DPI scale index relative to the recommended scale.
     */
    int32_t relativeCurrentDpiScaleIndex;

    /**
     * Maximum DPI scale index relative to the recommended scale.
     */
    int32_t relativeMaximumDpiScaleIndex;
};

/**
 * Relative index of the DPI scale percentage to set.
 */
struct DISPLAYCONFIG_SET_DPI_SCALE_INDEX {
    /**
     * Standard device-info header identifying the source adapter and ID.
     */
    DISPLAYCONFIG_DEVICE_INFO_HEADER header;

    /**
     * DPI scale index to apply, relative to the recommended scale.
     */
    int32_t relativeDpiScaleIndex;
};

/**
 * Owns the path/mode arrays returned by QueryDisplayConfig and frees them on destruction.
 */
struct DisplayConfig {
    /**
     * Number of elements in pathInfoArray.
     */
    UINT32 numPathInfoArrayElements;

    /**
     * Number of elements in modeInfoArray.
     */
    UINT32 numModeInfoArrayElements;

    /**
     * Owned array of display paths from QueryDisplayConfig.
     */
    DISPLAYCONFIG_PATH_INFO *pathInfoArray;

    /**
     * Owned array of display modes from QueryDisplayConfig.
     */
    DISPLAYCONFIG_MODE_INFO *modeInfoArray;

    ~DisplayConfig() {
        delete[] pathInfoArray;
        delete[] modeInfoArray;
    }
};

/**
 * A display that is turned on and shows part of the desktop, with the parts of its configuration that identify it,
 * place it in the Windows display order, and make up its signature.
 */
struct VisibleDisplay {
    /**
     * The path that drives the display.
     */
    DISPLAYCONFIG_PATH_INFO path;

    /**
     * The path's source mode, which holds the unrotated resolution and the desktop position.
     */
    DISPLAYCONFIG_SOURCE_MODE sourceMode;

    /**
     * The exact refresh rate the path drives the display at.
     */
    DISPLAYCONFIG_RATIONAL refreshRate;

    /**
     * The device name of the path's target, which holds the display's device path and friendly name.
     */
    DISPLAYCONFIG_TARGET_DEVICE_NAME targetName;

    /**
     * The number Windows Display Settings shows for the display.
     */
    int number;
};

/**
 * The outputs of one display adapter, collected to number their displays the way Windows Display Settings does.
 */
struct AdapterTargets {
    /**
     * The adapter's LUID, packed so it compares in the order Windows sorts adapter LUIDs.
     */
    long long adapterKey;

    /**
     * Whether the adapter has an output for a built-in display, whether or not that display is turned on.
     */
    bool internalOutputFound;

    /**
     * The first path to each of the adapter's targets, including targets with nothing connected.
     */
    std::vector<DISPLAYCONFIG_PATH_INFO> targetPaths;
};

/**
 * A single supported display mode collected during enumeration.
 */
struct ModeInfo {
    /**
     * Horizontal resolution in pixels.
     */
    int width;

    /**
     * Vertical resolution in pixels.
     */
    int height;

    /**
     * Numerator of the exact refresh rate as a rational, where Hz = refreshNumerator / refreshDenominator.
     */
    int refreshNumerator;

    /**
     * Denominator of the exact refresh rate as a rational, where Hz = refreshNumerator / refreshDenominator.
     */
    int refreshDenominator;
};

/**
 * The items, colors, font, and layout of the notification area icon's menu, captured up front so showing the menu
 * never has to call back for any of it. Every metric is in unscaled pixels and is scaled for the display it opens on.
 */
struct TrayMenuDefinition {
    /**
     * Text of each item, in the order the items are shown and reported.
     */
    std::vector<std::wstring> itemTexts;

    /**
     * Index of the item with a notification dot, or an index no item has when none shows one.
     */
    int notificationItemIndex;

    /**
     * Color filling the menu and every item that is not highlighted.
     */
    COLORREF backgroundColor;

    /**
     * Color of the text of an item that is not highlighted.
     */
    COLORREF foregroundColor;

    /**
     * Color filling the highlighted item.
     */
    COLORREF selectionBackgroundColor;

    /**
     * Color of the text of the highlighted item.
     */
    COLORREF selectionForegroundColor;

    /**
     * Color of the line drawn around the menu, where the system supports coloring it.
     */
    COLORREF borderColor;

    /**
     * Color of the notification dot.
     */
    COLORREF notificationColor;

    /**
     * Family of the installed font the items are drawn in.
     */
    std::wstring fontFamily;

    /**
     * Height of the item font's em square.
     */
    int fontSize;

    /**
     * Distance from the end of an item's text to its trailing edge.
     */
    int trailingInset;

    /**
     * Height of every item.
     */
    int itemHeight;

    /**
     * Distance from an item's leading edge to the start of its text.
     */
    int textInset;

    /**
     * Diameter of the notification dot, which is centered in the space before an item's text.
     */
    int notificationDiameter;
};

/**
 * The settings to apply to one display, resolved to the display's path in the persisted configuration.
 */
struct DisplaySettingsRequest {
    /**
     * The device path of the display to modify.
     */
    std::wstring devicePath;

    /**
     * The index of the display's path in the persisted configuration (QDC_DATABASE_CURRENT).
     */
    UINT32 displayIndex;

    /**
     * The horizontal resolution to apply.
     */
    UINT32 width;

    /**
     * The vertical resolution to apply.
     */
    UINT32 height;

    /**
     * The exact refresh rate to apply, as the rational stored for the mode.
     */
    DISPLAYCONFIG_RATIONAL refreshRate;

    /**
     * The DPI scale percentage to apply (e.g. 100, 125, 150).
     */
    int32_t dpiScalePercentage;

    /**
     * The scaling mode to apply (0 = aspect ratio, 1 = stretched, 2 = centered).
     */
    UINT32 scalingMode;

    /**
     * The orientation to apply (0 = landscape, 1 = portrait, 2 = inverted landscape, 3 = inverted portrait).
     */
    UINT32 orientation;
};

/**
 * Queries the full persisted display configuration (QDC_DATABASE_CURRENT), including inactive displays.
 *
 * @return The display paths and modes for the current configuration
 */
DisplayConfig queryDatabaseDisplayConfig();

/**
 * Queries the visible displays with their Windows Display Settings numbers, which rank every connected display whether
 * or not it is turned on. The visible displays are numbered from 1 without gaps when Windows leaves one unranked.
 *
 * @return The currently visible displays, in Windows number order
 */
std::vector<VisibleDisplay> queryVisibleDisplays();

/**
 * Queries the targets that Windows Display Settings numbers, which are those with a connected display whether or not it
 * is turned on. A target's 1-based position is the number shown for its display.
 *
 * @return The target of each connected display, in Windows number order
 */
std::vector<DISPLAYCONFIG_PATH_TARGET_INFO> queryNumberedTargets();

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
                  const DISPLAYCONFIG_PATH_TARGET_INFO &secondTarget);

/**
 * Gets a per-display signature (device path and name plus source resolution, refresh rate, DPI scale index, persisted
 * scaling mode, rotation, position, and Windows display number) for each visible display, so a change to any of them is
 * detectable even when the visible set is unchanged.
 *
 * @return Signatures for the currently visible displays, in no particular order
 */
std::vector<std::string> queryVisibleDisplaySignatures();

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
                                                       const std::vector<DISPLAYCONFIG_MODE_INFO> &modes);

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
int findPathForDisplay(const DisplayConfig &displayConfig, const std::wstring &devicePath);

/**
 * Reads the device path and the friendly name of the display on a path target.
 *
 * @param targetInfo
 *            - The path target to read
 *
 * @return The target's device name, whose device path and friendly name are empty when they could not be read
 */
DISPLAYCONFIG_TARGET_DEVICE_NAME readTargetName(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo);

/**
 * Converts a UTF-16 wide string to UTF-8.
 *
 * @param wideString
 *            - The wide string to convert
 *
 * @return The UTF-8 string, or empty on failure
 */
std::string toUtf8String(const std::wstring &wideString);

/**
 * Resolves a path source to its GDI device name (e.g. \\.\DISPLAY1) for the legacy EnumDisplaySettings/
 * ChangeDisplaySettings APIs, centralizing the DisplayConfigGetDeviceInfo(GET_SOURCE_NAME) sequence.
 *
 * @param sourceInfo
 *            - The path source to resolve
 *
 * @return The GDI device name, or empty if it could not be resolved
 */
std::wstring readGdiDeviceName(const DISPLAYCONFIG_PATH_SOURCE_INFO &sourceInfo);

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
                                       UINT32 numModes);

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
                                           const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo);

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
bool restorePersistedScaling(std::vector<DISPLAYCONFIG_PATH_INFO> &paths, const DisplayConfig &databaseConfig);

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
bool queryActiveDisplayConfig(std::vector<DISPLAYCONFIG_PATH_INFO> &paths, std::vector<DISPLAYCONFIG_MODE_INFO> &modes);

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
int findActivePathForDisplay(const std::vector<DISPLAYCONFIG_PATH_INFO> &paths, const std::wstring &devicePath);
