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
import java.awt.Insets;

import javax.swing.Icon;

import com.dhk.theme.IconLoader;

/**
 * Defines a button with an idle, hover, and held icon.
 *
 * @author Jonathan R. Miller
 */
public class Button extends AbstractButton {

    private Icon idleIcon;
    private Icon hoverIcon;
    private Icon heldIcon;

    /**
     * Serialization version of the {@link Button} class.
     */
    private static final long serialVersionUID = 7244979033277293460L;

    /**
     * Constructor for the {@link Button} class.
     *
     * @param iconPath
     *            - The resource path for the black icon
     * @param idleColor
     *            - The color of the idle icon in the light theme
     * @param hoverColor
     *            - The color of the hover and held icons in the light theme
     * @param darkIdleColor
     *            - The color of the idle icon in the dark theme
     * @param darkHoverColor
     *            - The color of the hover and held icons in the dark theme
     * @param properties
     *            - The properties of the button
     * @param enabled
     *            - The initial enabled state of the button
     */
    public Button(String iconPath, Color idleColor, Color hoverColor, Color darkIdleColor, Color darkHoverColor,
            ButtonProperties properties, boolean enabled) {
        setButtonProperties(properties);
        this.idleIcon = IconLoader.getSvgIcon(iconPath, properties.getIdleScale(), idleColor, darkIdleColor);
        this.hoverIcon = IconLoader.getSvgIcon(iconPath, properties.getIdleScale(), hoverColor, darkHoverColor);
        this.heldIcon = IconLoader.getSvgIcon(iconPath, properties.getHeldScale(), hoverColor, darkHoverColor);

        updateIdleIcon();
        getInputMap().clear();
        setBorderPainted(false);
        setContentAreaFilled(false);
        setFocusPainted(false);
        setMargin(new Insets(0, 0, 0, 0));
        setToolTipText(properties.getTooltip());
        setPreferredSize(properties.getSize());
        setEnabled(enabled);

        addChangeListener(_ -> super.iconChangeAction());
    }

    /**
     * Gets the icon when the button is idle.
     *
     * @return The idle icon
     */
    public Icon getIdleIcon() {
        return idleIcon;
    }

    /**
     * Sets the icon when the button is idle.
     *
     * @param idleIcon
     *            - The icon when the button is idle
     */
    public void setIdleIcon(Icon idleIcon) {
        this.idleIcon = idleIcon;
    }

    /**
     * Gets the icon when the cursor is hovering over the button.
     *
     * @return The hover icon
     */
    public Icon getHoverIcon() {
        return hoverIcon;
    }

    /**
     * Sets the icon when the cursor is hovering over the button.
     *
     * @param hoverIcon
     *            - The icon when the cursor is hovering over the button
     */
    public void setHoverIcon(Icon hoverIcon) {
        this.hoverIcon = hoverIcon;
    }

    /**
     * Gets the icon when the button is held down.
     *
     * @return The held down icon
     */
    public Icon getHeldIcon() {
        return heldIcon;
    }

    /**
     * Sets the icon when the button is held down.
     *
     * @param heldIcon
     *            - The icon when the button is held down.
     */
    public void setHeldIcon(Icon heldIcon) {
        this.heldIcon = heldIcon;
    }

    @Override
    public void updateIdleIcon() {
        setIcon(idleIcon);
    }

    @Override
    public void updateHoverIcon() {
        setIcon(hoverIcon);
    }

    @Override
    public void updateHeldIcon() {
        setIcon(heldIcon);
    }

}
