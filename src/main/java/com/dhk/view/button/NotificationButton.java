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
import java.awt.Graphics;
import java.awt.Graphics2D;

import javax.swing.Icon;

import com.dhk.theme.IconLoader;
import com.dhk.view.component.NotificationDot;

/**
 * Defines a menu button that can show a notification dot in the top-right corner of its icon.
 *
 * @author Jonathan R. Miller
 */
public class NotificationButton extends Button {

    private Icon notificationIdleIcon;
    private Icon notificationHoverIcon;
    private Icon notificationHeldIcon;
    private boolean notificationShown;

    /**
     * Serialization version of the {@link NotificationButton} class.
     */
    private static final long serialVersionUID = 4127750938816204375L;

    /**
     * Width and height of the canvas every menu icon is drawn on, which the dot's position and size are given in.
     */
    private static final double ICON_CANVAS_SIZE = 48;

    /**
     * Horizontal center of the dot on the icon's canvas.
     */
    private static final double DOT_CENTER_X = 39;

    /**
     * Vertical center of the dot on the icon's canvas.
     */
    private static final double DOT_CENTER_Y = 9;

    /**
     * Diameter of the dot on the icon's canvas, which keeps it inside the button at every display scale.
     */
    private static final double DOT_DIAMETER = 10;

    /**
     * Constructor for the {@link NotificationButton} class.
     *
     * @param iconPath
     *            - The resource path for the black icon
     * @param notificationIconPath
     *            - The resource path for the black icon that leaves room for the dot, shown while the dot is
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
    public NotificationButton(String iconPath, String notificationIconPath, Color idleColor, Color hoverColor,
            Color darkIdleColor, Color darkHoverColor, ButtonProperties properties, boolean enabled) {
        super(iconPath, idleColor, hoverColor, darkIdleColor, darkHoverColor, properties, enabled);

        this.notificationIdleIcon = IconLoader.getSvgIcon(notificationIconPath, properties.getIdleScale(), idleColor,
                darkIdleColor);
        this.notificationHoverIcon = IconLoader.getSvgIcon(notificationIconPath, properties.getIdleScale(), hoverColor,
                darkHoverColor);
        this.notificationHeldIcon = IconLoader.getSvgIcon(notificationIconPath, properties.getHeldScale(), hoverColor,
                darkHoverColor);
    }

    /**
     * Shows or hides the notification dot.
     *
     * @param notificationShown
     *            - Whether to show the notification dot
     */
    public void setNotificationShown(boolean notificationShown) {
        if (this.notificationShown == notificationShown) {
            return;
        }

        this.notificationShown = notificationShown;

        iconChangeAction();
    }

    @Override
    public void updateIdleIcon() {
        if (notificationShown) {
            setIcon(notificationIdleIcon);
        } else {
            super.updateIdleIcon();
        }
    }

    @Override
    public void updateHoverIcon() {
        if (notificationShown) {
            setIcon(notificationHoverIcon);
        } else {
            super.updateHoverIcon();
        }
    }

    @Override
    public void updateHeldIcon() {
        if (notificationShown) {
            setIcon(notificationHeldIcon);
        } else {
            super.updateHeldIcon();
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);

        if (!notificationShown) {
            return;
        }

        // Taken from the icon being shown, so the dot shrinks with the held icon
        int iconSize = getIcon().getIconWidth();
        double unitSize = iconSize / ICON_CANVAS_SIZE;

        // The look and feel centers the icon by halving the two sizes separately
        int iconX = getWidth() / 2 - iconSize / 2;
        int iconY = getHeight() / 2 - iconSize / 2;

        NotificationDot.paint((Graphics2D) graphics, iconX + DOT_CENTER_X * unitSize, iconY + DOT_CENTER_Y * unitSize,
                DOT_DIAMETER * unitSize);
    }

}
