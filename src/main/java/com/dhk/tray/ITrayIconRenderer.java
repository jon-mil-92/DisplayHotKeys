/*
 * Display Hot Keys
 * Copyright © 2024-2027 Jonathan R. Miller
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
package com.dhk.tray;

/**
 * Renders the notification area icon at whatever size is asked for. The icon is drawn on demand rather than handed over
 * once, so each size comes from the artwork itself instead of being resampled from another size.
 *
 * @author Jonathan R. Miller
 */
public interface ITrayIconRenderer {

    /**
     * Renders the icon at the given size.
     *
     * @param iconWidth
     *            - The icon width in pixels
     * @param iconHeight
     *            - The icon height in pixels
     *
     * @return The rendered icon pixels in packed ARGB order, row by row from the top
     */
    int[] renderIconPixels(int iconWidth, int iconHeight);

}
