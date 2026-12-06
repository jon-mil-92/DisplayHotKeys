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
package com.dhk.theme;

import java.awt.Color;

/**
 * Holds the colors the button icons are painted in. Every icon asset is drawn in black, and each button state recolors
 * it to the color it is given for the light and the dark theme.
 *
 * @author Jonathan R. Miller
 */
public final class IconColors {

    /**
     * Color of every idle icon in the light theme, and of an idle toggle that is off, matching IntelliJ's text color.
     */
    public static final Color LIGHT_IDLE = new Color(0x000000);

    /**
     * Color of every idle icon in the dark theme, and of an idle toggle that is off, matching the gray Darcula paints
     * its action icons in.
     */
    public static final Color DARK_IDLE = new Color(0xafb1b3);

    /**
     * Hover and held color of the menu and link icons in the light theme, which the light theme file also gives the
     * title bar, the combo box selection, the tray menu hover, the sliders, and the switched-on toggle switches as
     * {@code @dhkAccentColor}.
     */
    public static final Color LIGHT_ACCENT = new Color(0x236db2);

    /**
     * Hover and held color of the menu, link, and moon icons in the dark theme, which the dark theme file also gives
     * the title bar, the combo box selection, the tray menu hover, the sliders, and the switched-on toggle switches as
     * {@code @dhkAccentColor}.
     */
    public static final Color DARK_ACCENT = new Color(0x4b6eaf);

    /**
     * Hover and held color of the Apply Slot icon, and the idle color of a toggle that is on, in both themes, which the
     * theme files also give the title bar's Minimize button hover as {@code @dhkApplyColor}.
     */
    public static final Color APPLY = new Color(0x1f9240);

    /**
     * Hover and held color of the Clear All, Clear Slot, and Clear Hot Key icons in both themes, which the theme files
     * also give the title bar's Close button hover as {@code @dhkClearColor}.
     */
    public static final Color CLEAR = new Color(0xd53833);

    /**
     * Hover and held color of the sun icon, which only shows in the light theme.
     */
    public static final Color SUN = new Color(0xffaf00);

    /**
     * Default constructor for the {@link IconColors} class.
     */
    private IconColors() {
    }

}
