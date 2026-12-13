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
package com.dhk.view.button;

import java.awt.Color;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.swing.JButton;

import com.dhk.view.component.LightweightTooltip;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.extras.FlatSVGIcon;

/**
 * Defines an abstract button that implements the icon change action and defines the update methods for a button. Its
 * tooltip is a lightweight tooltip drawn in the window's layered pane, which avoids heavyweight popup windows.
 *
 * @author Jonathan R. Miller
 */
public abstract class AbstractButton extends JButton {

    private ButtonProperties buttonProperties;
    private transient LightweightTooltip lightweightTooltip;

    /**
     * Serialization version of the {@link AbstractButton} class.
     */
    private static final long serialVersionUID = -8040714399831618945L;

    /**
     * Resource URL of each icon path, resolved once because every view rebuild creates its buttons again.
     */
    private static final Map<String, URL> ICON_URLS = new ConcurrentHashMap<>();

    /**
     * Default constructor for the {@link AbstractButton} class.
     */
    public AbstractButton() {
        super();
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
    protected FlatSVGIcon getSvgIcon(String path, float scale, Color lightColor, Color darkColor) {
        // A method reference to the caller-sensitive getResource would spin a hidden class the archive cannot hold
        URL iconUrl = ICON_URLS.get(path);

        if (iconUrl == null) {
            iconUrl = getClass().getResource(path);

            if (iconUrl != null) {
                ICON_URLS.put(path, iconUrl);
            }
        }

        FlatSVGIcon svgIcon = new FlatSVGIcon(iconUrl).derive(scale);
        svgIcon.setColorFilter(new FlatSVGIcon.ColorFilter(_ -> FlatLaf.isLafDark() ? darkColor : lightColor));

        return svgIcon;
    }

    /**
     * Changes the icon based on the state of the button.
     */
    protected void iconChangeAction() {
        if (getModel().isArmed()) {
            updateHeldIcon();
        } else if (getModel().isRollover()) {
            updateHoverIcon();
        } else {
            updateIdleIcon();
        }
    }

    /**
     * Updates the icon when the button is idle.
     */
    public abstract void updateIdleIcon();

    /**
     * Updates the icon when the cursor is hovering over the button.
     */
    public abstract void updateHoverIcon();

    /**
     * Updates the icon when the button is held down.
     */
    public abstract void updateHeldIcon();

    /**
     * Gets the button properties.
     *
     * @return The button properties
     */
    public ButtonProperties getButtonProperties() {
        return buttonProperties;
    }

    /**
     * Sets the button properties.
     *
     * @param buttonProperties
     *            - The button properties to set
     */
    public void setButtonProperties(ButtonProperties buttonProperties) {
        this.buttonProperties = buttonProperties;
    }

    /**
     * Shows the given text in a lightweight tooltip drawn in the window's layered pane instead of the default Swing
     * tooltip, which would open a heavyweight popup window that can persist as a ghost.
     *
     * @param text
     *            - The tooltip text to show for this button, or null to remove the tooltip
     */
    @Override
    public void setToolTipText(String text) {
        super.setToolTipText(null);

        // Created on first use, since a superclass constructor can call this before the fields are initialized
        if (lightweightTooltip == null) {
            lightweightTooltip = new LightweightTooltip(this);
        }

        lightweightTooltip.setText(text);
    }

}
