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
package com.dhk.model;

/**
 * Lists the states of a display's Windows "Use HDR" setting, each with the code the native display query reports for
 * it.
 *
 * @author Jonathan R. Miller
 */
public enum HdrState {

    /**
     * The display has no HDR, or its HDR state could not be read, so its "Use HDR" setting cannot be turned on or off.
     */
    UNSUPPORTED(-1),

    /**
     * The display supports HDR and its "Use HDR" setting is off.
     */
    OFF(0),

    /**
     * The display supports HDR and its "Use HDR" setting is on.
     */
    ON(1);

    private final int nativeState;

    /**
     * Constructor for the {@link HdrState} enum.
     *
     * @param nativeState
     *            - The code the native display query reports for the state
     */
    HdrState(int nativeState) {
        this.nativeState = nativeState;
    }

    /**
     * Gets the HDR state the native display query reports with the given code.
     *
     * @param nativeState
     *            - The code the native display query reports
     *
     * @return The HDR state with the given code, or {@link #UNSUPPORTED} for an unknown code
     */
    public static HdrState fromNativeState(int nativeState) {
        HdrState[] hdrStates = values();

        for (int stateIndex = 0; stateIndex < hdrStates.length; stateIndex++) {
            if (hdrStates[stateIndex].nativeState == nativeState) {
                return hdrStates[stateIndex];
            }
        }

        // An unknown code is treated as no HDR, so a display is never toggled from a state that could not be read
        return UNSUPPORTED;
    }

}
