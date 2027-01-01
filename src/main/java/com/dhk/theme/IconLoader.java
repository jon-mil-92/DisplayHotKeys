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
package com.dhk.theme;

import java.awt.Color;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.extras.FlatSVGIcon;

/**
 * Loads the black icon resources and paints them in the colors of the applied theme.
 *
 * @author Jonathan R. Miller
 */
public final class IconLoader {

    /**
     * Resource URL of each icon path, resolved once because every view rebuild creates its buttons again.
     */
    private static final Map<String, URL> ICON_URLS = new ConcurrentHashMap<>();

    /**
     * Default constructor for the {@link IconLoader} class.
     */
    private IconLoader() {
    }

    /**
     * Gets an SVG icon for the black icon resource at the given path, scaled by the given percentage and painted in the
     * given color of whichever theme is applied when it paints, so a theme change recolors it on the next repaint.
     *
     * @param path
     *            - The path to the black icon resource
     * @param scale
     *            - The image scale percentage
     * @param lightColor
     *            - The color the icon is painted in while the light theme is applied
     * @param darkColor
     *            - The color the icon is painted in while the dark theme is applied
     *
     * @return The SVG icon for the resource at the given path with the given image scale percentage and colors
     */
    public static FlatSVGIcon getSvgIcon(String path, float scale, Color lightColor, Color darkColor) {
        // A method reference to the caller-sensitive getResource would spin a hidden class the archive cannot hold
        URL iconUrl = ICON_URLS.get(path);

        if (iconUrl == null) {
            iconUrl = IconLoader.class.getResource(path);

            if (iconUrl != null) {
                ICON_URLS.put(path, iconUrl);
            }
        }

        FlatSVGIcon svgIcon = new FlatSVGIcon(iconUrl).derive(scale);
        svgIcon.setColorFilter(new FlatSVGIcon.ColorFilter(_ -> FlatLaf.isLafDark() ? darkColor : lightColor));

        return svgIcon;
    }

}
