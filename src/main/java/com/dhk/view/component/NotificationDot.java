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
package com.dhk.view.component;

import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;

import com.dhk.theme.IconColors;

/**
 * Paints the green dot that marks an icon as having something new behind it, and cuts out the space around it.
 *
 * @author Jonathan R. Miller
 */
public final class NotificationDot {

    /**
     * Default constructor for the {@link NotificationDot} class.
     */
    private NotificationDot() {
    }

    /**
     * Cuts a circle out of an icon that is already painted, so the dot does not touch what it covers.
     *
     * @param graphics
     *            - The graphics to paint with, which are left unchanged
     * @param centerX
     *            - The horizontal center of the circle
     * @param centerY
     *            - The vertical center of the circle
     * @param diameter
     *            - The diameter of the circle
     */
    public static void cutOut(Graphics2D graphics, double centerX, double centerY, double diameter) {
        fillCircle(graphics, centerX, centerY, diameter, AlphaComposite.Clear);
    }

    /**
     * Paints the dot.
     *
     * @param graphics
     *            - The graphics to paint with, which are left unchanged
     * @param centerX
     *            - The horizontal center of the dot
     * @param centerY
     *            - The vertical center of the dot
     * @param diameter
     *            - The diameter of the dot
     */
    public static void paint(Graphics2D graphics, double centerX, double centerY, double diameter) {
        fillCircle(graphics, centerX, centerY, diameter, AlphaComposite.SrcOver);
    }

    /**
     * Fills a smooth circle in the dot's green.
     *
     * @param graphics
     *            - The graphics to paint with, which are left unchanged
     * @param centerX
     *            - The horizontal center of the circle
     * @param centerY
     *            - The vertical center of the circle
     * @param diameter
     *            - The diameter of the circle
     * @param composite
     *            - How the circle is combined with the pixels under it
     */
    private static void fillCircle(Graphics2D graphics, double centerX, double centerY, double diameter,
            Composite composite) {
        Graphics2D circleGraphics = (Graphics2D) graphics.create();
        circleGraphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        circleGraphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        circleGraphics.setComposite(composite);
        circleGraphics.setColor(IconColors.APPLY);
        circleGraphics.fill(new Ellipse2D.Double(centerX - diameter / 2, centerY - diameter / 2, diameter, diameter));
        circleGraphics.dispose();
    }

}
