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
package com.dhk.display;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

import com.dhk.model.ActiveDisplaySettings;
import com.dhk.model.DisplayMode;
import com.dhk.model.HdrState;

/**
 * Gets the current information for the connected displays, including display IDs, supported display modes, and
 * orientation-aware landscape/portrait mode mappings. Uses visible display IDs to reflect the current desktop
 * configuration.
 *
 * @author Jonathan R. Miller
 */
public class DisplayConfig {

    private GetDisplay getDisplay;
    private String[] devicePaths;
    private String[] displayIds;
    private StableDisplayId stableDisplayId;
    private int[] displayNumbers;
    private int[] displayOrientations;
    private int numOfConnectedDisplays;
    private Map<String, DisplayMode[]> landscapeDisplayModesMap;
    private Map<String, DisplayMode[]> portraitDisplayModesMap;
    private Map<Long, Integer[]> supportedDpiScalePercentages;

    /**
     * Orders display modes from the largest resolution and refresh rate to the smallest.
     */
    private static final Comparator<DisplayMode> DISPLAY_MODE_COMPARATOR = Comparator.comparingInt(DisplayMode::width)
            .thenComparingInt(DisplayMode::height).thenComparingDouble(DisplayMode::getRefreshRateHz).reversed();

    /**
     * Number of fields in a mode record, which holds the width, height, refresh numerator, and refresh denominator.
     */
    private static final int FIELDS_PER_MODE = 4;

    /**
     * Number of fields in an active display record, which holds the width, height, refresh numerator, refresh
     * denominator, DPI scale percentage, scaling mode, orientation, desktop x, desktop y, and HDR state.
     */
    private static final int FIELDS_PER_ACTIVE_DISPLAY = 10;

    /**
     * Constructor for the {@link DisplayConfig} class.
     */
    public DisplayConfig() {
        getDisplay = new GetDisplay();
        stableDisplayId = new StableDisplayId();
        landscapeDisplayModesMap = new HashMap<>();
        portraitDisplayModesMap = new HashMap<>();
        supportedDpiScalePercentages = new HashMap<>();
    }

    /**
     * Updates the IDs, device paths, Windows Display Settings numbers, and orientations of the connected (visible)
     * displays, which are aligned index-for-index.
     *
     * @param savedDevicePaths
     *            - The device path each display was last seen on, by its ID
     */
    public void updateConnectedDisplays(Map<String, String> savedDevicePaths) {
        Object[] visibleDisplays = getDisplay.getVisibleDisplays();

        devicePaths = (String[]) visibleDisplays[0];
        displayIds = stableDisplayId.getStableIds(devicePaths, (String[]) visibleDisplays[1],
                (int[]) visibleDisplays[2], savedDevicePaths);
        displayNumbers = (int[]) visibleDisplays[3];
        displayOrientations = (int[]) visibleDisplays[4];
        numOfConnectedDisplays = displayIds.length;
    }

    /**
     * Updates the landscape and portrait display modes of each connected (visible) display.
     */
    public void updateDisplayModes() {
        landscapeDisplayModesMap = HashMap.newHashMap(numOfConnectedDisplays);
        portraitDisplayModesMap = HashMap.newHashMap(numOfConnectedDisplays);

        for (int displayIndex = 0; displayIndex < numOfConnectedDisplays; displayIndex++) {
            String displayId = displayIds[displayIndex];
            int orientation = displayOrientations[displayIndex];
            boolean landscapeOrientation = (orientation == 1 || orientation == 3);

            int[] modeRecords = getDisplay.getDisplayModeRecords(devicePaths[displayIndex]);
            DisplayMode[] displayModes = buildDisplayModes(modeRecords != null ? modeRecords : new int[0]);
            Arrays.sort(displayModes, DISPLAY_MODE_COMPARATOR);
            DisplayMode[] invertedDisplayModes = DisplayModeInverter.invertDisplayModes(displayModes);

            landscapeDisplayModesMap.put(displayId, landscapeOrientation ? displayModes : invertedDisplayModes);
            portraitDisplayModesMap.put(displayId, landscapeOrientation ? invertedDisplayModes : displayModes);
        }
    }

    /**
     * Builds the display mode array from the flat record array returned by the native enumeration, where each mode is
     * four consecutive ints: width, height, refresh numerator, and refresh denominator.
     *
     * @param modeRecords
     *            - The flat int array of {width, height, refreshNumerator, refreshDenominator} records
     *
     * @return The display modes rebuilt from the records
     */
    private DisplayMode[] buildDisplayModes(int[] modeRecords) {
        int modeCount = modeRecords.length / FIELDS_PER_MODE;
        DisplayMode[] displayModes = new DisplayMode[modeCount];

        for (int i = 0; i < modeCount; i++) {
            int offset = i * FIELDS_PER_MODE;
            displayModes[i] = new DisplayMode(modeRecords[offset], modeRecords[offset + 1], modeRecords[offset + 2],
                    modeRecords[offset + 3]);
        }

        return displayModes;
    }

    /**
     * Gets the array of display IDs.
     *
     * @return The array of display IDs
     */
    public String[] getDisplayIds() {
        return displayIds;
    }

    /**
     * Gets the device path of the given display, which {@link GetDisplay} and {@link SetDisplay} find the display by.
     *
     * @param displayId
     *            - The ID of the display to get the device path of
     *
     * @return The device path of the display, or an empty string when it is not connected (visible)
     */
    public String getDevicePath(String displayId) {
        for (int displayIndex = 0; displayIndex < numOfConnectedDisplays; displayIndex++) {
            if (displayIds[displayIndex].equals(displayId)) {
                return devicePaths[displayIndex];
            }
        }

        return "";
    }

    /**
     * Gets the Windows Display Settings number of each connected (visible) display, aligned index-for-index with
     * getDisplayIds. The numbers can skip values, matching the gaps Windows leaves for disconnected displays.
     *
     * @return The Windows display number of each connected display, in getDisplayIds order
     */
    public int[] getDisplayNumbers() {
        return displayNumbers;
    }

    /**
     * Gets the array of supported landscape display modes for the given display ID.
     *
     * @param displayId
     *            - The ID of the display to get the supported landscape display modes for
     *
     * @return The array of supported landscape display modes for the given display ID
     */
    public DisplayMode[] getLandscapeDisplayModes(String displayId) {
        return landscapeDisplayModesMap.get(displayId);
    }

    /**
     * Gets the array of supported portrait display modes for the given display ID.
     *
     * @param displayId
     *            - The ID of the display to get the supported portrait display modes for
     *
     * @return The array of supported portrait display modes for the given display ID
     */
    public DisplayMode[] getPortraitDisplayModes(String displayId) {
        return portraitDisplayModesMap.get(displayId);
    }

    /**
     * Gets the number of connected (visible) displays.
     *
     * @return The number of connected (visible) displays
     */
    public int getNumOfConnectedDisplays() {
        return numOfConnectedDisplays;
    }

    /**
     * Gets the array of supported DPI scale percentages for the given resolution. The supported set for a slot reflects
     * the DPI scale percentages Windows would offer for its selected resolution. The result is orientation-independent.
     *
     * @param width
     *            - The horizontal resolution to get the supported DPI scale percentages for
     * @param height
     *            - The vertical resolution to get the supported DPI scale percentages for
     *
     * @return The array of supported DPI scale percentages for the given resolution
     */
    public Integer[] getSupportedDpiScalePercentages(int width, int height) {
        // The supported set is a pure function of the resolution, so cache it to avoid repeated native queries
        long cacheKey = ((long) width << 32) | (height & 0xffffffffL);
        Integer[] cachedPercentages = supportedDpiScalePercentages.get(cacheKey);

        if (cachedPercentages != null) {
            return cachedPercentages.clone();
        }

        Integer[] supportedPercentages = getDisplay.getDpiScalePercentages(width, height);
        supportedDpiScalePercentages.put(cacheKey, supportedPercentages);

        return supportedPercentages.clone();
    }

    /**
     * Gets the settings currently in effect on each given display, rebuilt from the flat records the native query
     * returns. A display without a visible active path, or one the query could not read, gets a null entry.
     *
     * @param displayIds
     *            - The IDs of the displays to read the active settings of
     *
     * @return The active settings of each given display, in the given order, with null for a display not shown
     */
    public ActiveDisplaySettings[] getActiveDisplaySettings(String[] displayIds) {
        String[] requestedPaths = new String[displayIds.length];

        for (int displayIndex = 0; displayIndex < displayIds.length; displayIndex++) {
            requestedPaths[displayIndex] = getDevicePath(displayIds[displayIndex]);
        }

        int[] records = getDisplay.getActiveDisplaySettingsRecords(requestedPaths);

        return buildActiveDisplaySettings(records != null ? records : new int[0], displayIds.length);
    }

    /**
     * Builds the active display settings from the flat record array returned by the native query, where each display is
     * ten consecutive ints: width, height, refresh numerator, refresh denominator, DPI scale percentage, scaling mode,
     * orientation, the desktop x and y of its top-left corner, and HDR state.
     *
     * @param records
     *            - The flat int array of active display settings records
     * @param displayCount
     *            - The number of displays the records were requested for
     *
     * @return The active settings rebuilt from the records, with null for a display without a record or a visible path
     */
    private ActiveDisplaySettings[] buildActiveDisplaySettings(int[] records, int displayCount) {
        ActiveDisplaySettings[] activeDisplaySettings = new ActiveDisplaySettings[displayCount];

        for (int i = 0; i < displayCount; i++) {
            int offset = i * FIELDS_PER_ACTIVE_DISPLAY;

            // A short result or a zero width marks a display that has nothing to report
            if (offset + FIELDS_PER_ACTIVE_DISPLAY > records.length || records[offset] <= 0) {
                continue;
            }

            DisplayMode displayMode = new DisplayMode(records[offset], records[offset + 1], records[offset + 2],
                    records[offset + 3]);
            HdrState hdrState = HdrState.fromNativeState(records[offset + 9]);
            activeDisplaySettings[i] = new ActiveDisplaySettings(displayMode, records[offset + 4], records[offset + 5],
                    records[offset + 6], records[offset + 7], records[offset + 8], hdrState);
        }

        return activeDisplaySettings;
    }

}
