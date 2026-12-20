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
 * Lists the actions a hot key performs on one display, or through a global hot key on every display, in the order the
 * Additional Hot Keys and Global Settings dialogs show them.
 *
 * @author Jonathan R. Miller
 */
public enum DisplayAction {

    /**
     * Turns the Windows "Use HDR" setting on or off, which leaves the DPI scale unchanged.
     */
    TOGGLE_HDR(0),

    /**
     * Moves the DPI scale to the next larger percentage a slot offers for the applied resolution.
     */
    INCREASE_DPI_SCALE(1),

    /**
     * Moves the DPI scale to the next smaller percentage a slot offers for the applied resolution.
     */
    DECREASE_DPI_SCALE(-1);

    private int dpiScaleStepCount;

    /**
     * Constructor for the {@link DisplayAction} enum.
     *
     * @param dpiScaleStepCount
     *            - The number of percentages the action moves the DPI scale by, negative toward smaller percentages
     */
    DisplayAction(int dpiScaleStepCount) {
        this.dpiScaleStepCount = dpiScaleStepCount;
    }

    /**
     * Gets the number of percentages the action moves the DPI scale by, negative toward smaller percentages.
     *
     * @return The number of percentages the action moves the DPI scale by
     */
    public int getDpiScaleStepCount() {
        return dpiScaleStepCount;
    }

}
