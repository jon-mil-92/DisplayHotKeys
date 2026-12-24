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

import java.util.Map;

/**
 * Utilizes the StableDisplayId JNI library to assign the ID that a display's settings are saved under, which tells
 * identical displays apart and stays the same when a display changes ports or reconnects.
 *
 * @author Jonathan R. Miller
 */
public class StableDisplayId {

    /**
     * Default constructor for the {@link StableDisplayId} class.
     */
    public StableDisplayId() {
    }

    static {
        try {
            System.loadLibrary("StableDisplayId");
        } catch (UnsatisfiedLinkError e) {
            e.printStackTrace();
        }
    }

    /**
     * Defines a JNI function to resolve the stable ID of each given display.
     *
     * @param devicePaths
     *            - The device path of each display
     * @param displayNames
     *            - The friendly name of each display, in devicePaths order
     * @param outputs
     *            - The output of each display, as adapter ID low part, adapter ID high part, and target ID
     * @param savedStableIds
     *            - The stable ID of each display seen so far
     * @param savedDevicePaths
     *            - The device path each of those displays was last seen on, in savedStableIds order
     *
     * @return The stable ID of each display, in devicePaths order
     */
    private native String[] resolveStableIds(String[] devicePaths, String[] displayNames, int[] outputs,
            String[] savedStableIds, String[] savedDevicePaths);

    /**
     * Gets the stable ID of each given display. The device path of every returned ID has to be saved for the next call,
     * since it is all that tells displays apart that report the same model, name, and serial number.
     *
     * @param devicePaths
     *            - The device path of each display
     * @param displayNames
     *            - The friendly name of each display, in devicePaths order
     * @param outputs
     *            - The output of each display, as {@link GetDisplay#getVisibleDisplays} returns them
     * @param savedDevicePaths
     *            - The device path each display was last seen on, by its stable ID
     *
     * @return The stable ID of each display, in devicePaths order
     */
    public String[] getStableIds(String[] devicePaths, String[] displayNames, int[] outputs,
            Map<String, String> savedDevicePaths) {
        return resolveStableIds(devicePaths, displayNames, outputs, savedDevicePaths.keySet().toArray(new String[0]),
                savedDevicePaths.values().toArray(new String[0]));
    }

}
