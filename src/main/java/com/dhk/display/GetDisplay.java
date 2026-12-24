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

/**
 * Utilizes the GetDisplay JNI library to retrieve the visible displays, their supported display modes, and the settings
 * in effect on them. Every display is identified by its device path.
 *
 * @author Jonathan R. Miller
 */
public class GetDisplay {

    /**
     * Default constructor for the {@link GetDisplay} class.
     */
    public GetDisplay() {
    }

    static {
        try {
            System.loadLibrary("GetDisplay");
        } catch (UnsatisfiedLinkError e) {
            e.printStackTrace();
        }
    }

    /**
     * Defines a JNI function to enumerate the supported display modes for the given display.
     *
     * @param devicePath
     *            - The device path of the display to get the supported display modes for
     *
     * @return A flat int array of {width, height, refreshNumerator, refreshDenominator} per supported mode
     */
    private native int[] queryDisplayModes(String devicePath);

    /**
     * Defines a JNI function to get the device path, friendly name, output, Windows Display Settings number, and
     * orientation of each visible display, read together so they always describe the same displays.
     *
     * @return String arrays of the device paths and names and int arrays of the outputs, numbers, and orientations
     */
    private native Object[] queryVisibleDisplays();

    /**
     * Defines a JNI function to compute the supported DPI scale percentages for the given resolution.
     *
     * @param width
     *            - The horizontal resolution to get the supported DPI scale percentages for
     * @param height
     *            - The vertical resolution to get the supported DPI scale percentages for
     *
     * @return The array of supported DPI scale percentages for the given resolution
     */
    private native int[] querySupportedDpiScalePercentages(int width, int height);

    /**
     * Defines a JNI function to read the settings currently in effect on each given display, as a flat int array of
     * {width, height, refreshNumerator, refreshDenominator, dpiScalePercentage, scalingMode, orientation, desktopX,
     * desktopY, hdrState} records.
     *
     * @param devicePaths
     *            - The device paths of the displays to read the active settings of
     *
     * @return A flat int array of one active display settings record per given display, in the given order
     */
    private native int[] queryActiveDisplaySettings(String[] devicePaths);

    /**
     * Gets the supported display modes for the given display as a flat int array of {width, height, refreshNumerator,
     * refreshDenominator} records. The caller rebuilds the display-mode objects from these fields so the JNI boundary
     * stays primitive and the exact rational refresh rate is preserved.
     *
     * @param devicePath
     *            - The device path of the display to get the supported display mode records for
     *
     * @return A flat int array of {width, height, refreshNumerator, refreshDenominator} per supported mode
     */
    public int[] getDisplayModeRecords(String devicePath) {
        return queryDisplayModes(devicePath);
    }

    /**
     * Gets the device path, friendly name, output, Windows Display Settings number, and orientation of each visible
     * display, read together so they always describe the same displays. An output is three ints, which are the low and
     * high part of its adapter's ID and its target ID, and the numbers carry the gaps of displays that are turned off.
     *
     * @return String arrays of the device paths and names and int arrays of the outputs, numbers, and orientations
     */
    public Object[] getVisibleDisplays() {
        return queryVisibleDisplays();
    }

    /**
     * Gets the supported DPI scale percentages for the given resolution. The supported set matches the percentages
     * Windows would offer for that resolution.
     *
     * @param width
     *            - The horizontal resolution to get the supported DPI scale percentages for
     * @param height
     *            - The vertical resolution to get the supported DPI scale percentages for
     *
     * @return The array of supported DPI scale percentages for the given resolution
     */
    public Integer[] getDpiScalePercentages(int width, int height) {
        int[] supportedDpiScalePercentages = querySupportedDpiScalePercentages(width, height);
        Integer[] dpiScalePercentages = new Integer[supportedDpiScalePercentages.length];

        for (int i = 0; i < supportedDpiScalePercentages.length; i++) {
            dpiScalePercentages[i] = supportedDpiScalePercentages[i];
        }

        return dpiScalePercentages;
    }

    /**
     * Gets the settings currently in effect on each given display as a flat int array of {width, height,
     * refreshNumerator, refreshDenominator, dpiScalePercentage, scalingMode, orientation, desktopX, desktopY, hdrState}
     * records. A display without a visible active path gets a record of zeros, and the caller rebuilds the settings
     * objects.
     *
     * @param devicePaths
     *            - The device paths of the displays to read the active settings of
     *
     * @return A flat int array of one active display settings record per given display, in the given order
     */
    public int[] getActiveDisplaySettingsRecords(String[] devicePaths) {
        return queryActiveDisplaySettings(devicePaths);
    }

}
