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
 * Lists the DPI scale hot keys of each display, in the order the Additional Hot Keys dialog shows them. Each one moves
 * the display's DPI scale through the percentages a slot offers for the applied resolution.
 *
 * @author Jonathan R. Miller
 */
public enum DpiScaleStep {

    /**
     * Moves the DPI scale to the next larger percentage.
     */
    INCREASE(1),

    /**
     * Moves the DPI scale to the next smaller percentage.
     */
    DECREASE(-1);

    private int stepCount;

    /**
     * Constructor for the {@link DpiScaleStep} enum.
     *
     * @param stepCount
     *            - The number of percentages the step moves the DPI scale by, negative toward smaller percentages
     */
    DpiScaleStep(int stepCount) {
        this.stepCount = stepCount;
    }

    /**
     * Gets the number of percentages the step moves the DPI scale by, negative toward smaller percentages.
     *
     * @return The number of percentages the step moves the DPI scale by
     */
    public int getStepCount() {
        return stepCount;
    }

}
