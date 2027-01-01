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
package com.dhk.view.button;

import java.awt.Color;

import javax.swing.Icon;
import javax.swing.event.ChangeListener;

import com.dhk.theme.IconLoader;

/**
 * Defines a toggle button whose idle, hover, and held icons are colored by its on state.
 *
 * @author Jonathan R. Miller
 */
public class ToggleButton extends Button {

    private boolean on;
    private Icon onIdleIcon;
    private Icon offIdleIcon;
    private Icon onHoverIcon;
    private Icon offHoverIcon;
    private Icon onHeldIcon;
    private Icon offHeldIcon;

    /**
     * Serialization version of the {@link ToggleButton} class.
     */
    private static final long serialVersionUID = -6579393126960989482L;

    /**
     * Constructor for the {@link ToggleButton} class.
     *
     * @param iconPath
     *            - The resource path for the black icon
     * @param onIdleColor
     *            - The color of the idle icon in the on state in the light theme
     * @param offIdleColor
     *            - The color of the idle icon in the off state in the light theme
     * @param onHoverColor
     *            - The color of the hover and held icons in the on state in the light theme
     * @param offHoverColor
     *            - The color of the hover and held icons in the off state in the light theme
     * @param darkOnIdleColor
     *            - The color of the idle icon in the on state in the dark theme
     * @param darkOffIdleColor
     *            - The color of the idle icon in the off state in the dark theme
     * @param darkOnHoverColor
     *            - The color of the hover and held icons in the on state in the dark theme
     * @param darkOffHoverColor
     *            - The color of the hover and held icons in the off state in the dark theme
     * @param properties
     *            - The properties of the button
     * @param enabled
     *            - The initial enabled state of the button
     * @param on
     *            - The initial on state of the button
     */
    public ToggleButton(String iconPath, Color onIdleColor, Color offIdleColor, Color onHoverColor, Color offHoverColor,
            Color darkOnIdleColor, Color darkOffIdleColor, Color darkOnHoverColor, Color darkOffHoverColor,
            ButtonProperties properties, boolean enabled, boolean on) {
        super(iconPath, onIdleColor, onHoverColor, darkOnIdleColor, darkOnHoverColor, properties, enabled);
        setButtonProperties(properties);

        this.onIdleIcon = IconLoader.getSvgIcon(iconPath, properties.getIdleScale(), onIdleColor, darkOnIdleColor);
        this.offIdleIcon = IconLoader.getSvgIcon(iconPath, properties.getIdleScale(), offIdleColor, darkOffIdleColor);

        this.onHoverIcon = IconLoader.getSvgIcon(iconPath, properties.getIdleScale(), onHoverColor, darkOnHoverColor);
        this.offHoverIcon = IconLoader.getSvgIcon(iconPath, properties.getIdleScale(), offHoverColor,
                darkOffHoverColor);

        this.onHeldIcon = IconLoader.getSvgIcon(iconPath, properties.getHeldScale(), onHoverColor, darkOnHoverColor);
        this.offHeldIcon = IconLoader.getSvgIcon(iconPath, properties.getHeldScale(), offHoverColor, darkOffHoverColor);

        this.on = on;

        updateIdleIcon();

        // Remove the change listeners from the parent button
        for (ChangeListener changeListener : super.getChangeListeners()) {
            super.removeChangeListener(changeListener);
        }

        addChangeListener(_ -> super.iconChangeAction());
    }

    /**
     * Sets the on state of the button.
     *
     * @param on
     *            - The on state of the button.
     */
    public void setOn(boolean on) {
        this.on = on;
    }

    @Override
    public void updateIdleIcon() {
        setIdleIcon(on ? onIdleIcon : offIdleIcon);

        super.updateIdleIcon();
    }

    @Override
    public void updateHoverIcon() {
        setHoverIcon(on ? onHoverIcon : offHoverIcon);

        super.updateHoverIcon();
    }

    @Override
    public void updateHeldIcon() {
        setHeldIcon(on ? onHeldIcon : offHeldIcon);

        super.updateHeldIcon();
    }

}
