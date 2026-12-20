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
 * Supported DPI scale percentages, in ascending order, that Windows can apply.
 */
static const std::vector<int32_t> DPI_SCALE_PERCENTAGES = {100, 125, 150, 175, 200, 225, 250, 300, 350, 400, 450, 500};

/**
 * Number of entries in DPI_SCALE_PERCENTAGES.
 */
static const int32_t DPI_SCALE_PERCENTAGE_COUNT = 12;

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
 * A single visible display collected during enumeration, carrying its GDI device number so the list can be ordered to
 * match how Windows Display Settings numbers displays before the descriptor is emitted.
 */
struct VisibleDisplay {
    /**
     * The GDI device number (the trailing integer of \\.\DISPLAYn). Windows Display Settings orders and numbers
     * displays by this value across all adapters, so it is the correct ordering key even when a virtual-display
     * adapter hands out target ids that do not follow the on-screen order.
     */
    UINT32 gdiNumber;

    /**
     * The stable display ID, or the geometry signature when geometry is included.
     */
    std::string descriptor;

    /**
     * The display's rotation, emitted in lockstep with the descriptor when the caller requests rotations.
     */
    int rotation;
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
};

/**
 * The settings to apply to one display, resolved to the display's path in the persisted configuration.
 */
struct DisplaySettingsRequest {
    /**
     * The stable display ID of the display to modify.
     */
    std::string stableId;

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
 * Gets stable display IDs for all desktop-attached devices via EnumDisplayDevices.
 *
 * @return Stable display IDs for devices attached to the desktop
 */
std::vector<std::string> queryEnumDisplayDevicesIds();

/**
 * Gets stable IDs for currently visible displays (active path, non-zero source resolution, on-screen position),
 * ordered by ascending GDI device number, matching the order Windows Display Settings numbers displays in.
 *
 * @return Stable display IDs for the currently visible displays
 */
std::vector<std::string> queryVisibleDisplayIds();

/**
 * Gets each visible display's orientation, aligned index-for-index with queryVisibleDisplayIds so callers can map a
 * visible display to its rotation without an index-space mismatch.
 *
 * @return The rotation of each visible display, in queryVisibleDisplayIds order
 */
std::vector<int> queryVisibleDisplayOrientations();

/**
 * Gets the Windows Display Settings number of each given visible display. The number is the display's rank by ascending
 * target id among the displays Windows still knows (active or retained after a disconnect). Taking the visible IDs as
 * input avoids re-querying them and keeps the result aligned with the caller's list.
 *
 * @param visibleIds
 *            - The visible display IDs to number, typically from queryVisibleDisplayIds
 *
 * @return The Windows display number of each given visible display, index-for-index with visibleIds
 */
std::vector<int> queryVisibleDisplayNumbers(const std::vector<std::string> &visibleIds);

/**
 * Gets a per-display signature (stable ID plus source resolution, refresh rate, DPI scale index, persisted scaling
 * mode, rotation, position, and Windows display number) for each visible display, so a change to any of them is
 * detectable even when the visible set is unchanged.
 *
 * @return Signatures for the currently visible displays
 */
std::vector<std::string> queryVisibleDisplaySignatures();

/**
 * Gets the index of the given stable ID in the EnumDisplayDevices ID list.
 *
 * @param displayId
 *            - The stable display ID to locate
 *
 * @return The index, or 0 if not found
 */
int findEnumDisplayDevicesIndex(const std::string &displayId);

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
int findPathForDisplay(const DisplayConfig &displayConfig, const std::string &stableId);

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
std::string buildStableDisplayId(const std::wstring &monitorDevicePath, const std::wstring &friendlyName = L"");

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
 * Resolves a path target's device path to a stable display ID, centralizing the
 * DisplayConfigGetDeviceInfo(GET_TARGET_NAME) then buildStableDisplayId sequence.
 *
 * @param targetInfo
 *            - The path target to resolve
 *
 * @return The stable display ID, or empty if it could not be resolved
 */
std::string readStableId(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo);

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
 * Shared CCD (Connecting and Configuring Displays) helpers that query the active configuration and submit a supplied
 * source-mode config to SetDisplayConfig, decoupling desktop resolution from refresh rate via GPU scaling the way
 * Windows Advanced Display Settings does. GetDisplay uses them to validate modes and SetDisplay to apply them.
 */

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
 * Finds the active path index that drives the display with the given stable ID.
 *
 * @param paths
 *            - The active path array to search
 * @param stableId
 *            - The stable display ID to match
 *
 * @return The matching path index, or -1 if not found
 */
int findActivePathForDisplay(const std::vector<DISPLAYCONFIG_PATH_INFO> &paths, const std::string &stableId);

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
bool updateCcdSourceMode(std::vector<DISPLAYCONFIG_PATH_INFO> &paths, std::vector<DISPLAYCONFIG_MODE_INFO> &modes,
                         int pathIndex, UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate);

/**
 * Sets the source resolution and target refresh rate on the chosen path of copies of the base arrays, then submits them
 * to SetDisplayConfig with the given flags. Taking the arrays by value keeps the caller's base config reusable.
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
LONG submitCcdSourceMode(std::vector<DISPLAYCONFIG_PATH_INFO> paths, std::vector<DISPLAYCONFIG_MODE_INFO> modes,
                         int pathIndex, UINT32 width, UINT32 height, DISPLAYCONFIG_RATIONAL refreshRate, UINT32 flags);
