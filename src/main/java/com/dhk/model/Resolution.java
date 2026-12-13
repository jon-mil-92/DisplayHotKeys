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
 * An immutable pixel resolution (width by height). It is the resolution half of a {@link DisplayMode}, letting the view
 * present resolution and refresh rate as separate selections that recombine into a display mode.
 *
 * @param width
 *            - The horizontal resolution in pixels
 * @param height
 *            - The vertical resolution in pixels
 *
 * @author Jonathan R. Miller
 */
public record Resolution(int width, int height) {

    @Override
    public boolean equals(Object object) {
        return object instanceof Resolution other && width == other.width && height == other.height;
    }

    @Override
    public int hashCode() {
        return 31 * (31 + width) + height;
    }

    @Override
    public String toString() {
        return width + " x " + height;
    }

}
