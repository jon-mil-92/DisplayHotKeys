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

import java.awt.Window;
import java.beans.PropertyChangeEvent;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import com.dhk.window.WindowUtil;
import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.extras.FlatAnimatedLafChange;

/**
 * Sets the theme for the application. It allows the theme of the application to be switched between Light and Dark
 * themes.
 *
 * @author Jonathan R. Miller
 */
public class ThemeUpdater {

    /**
     * Whether the JVM-wide theme setup has run, since repeating it on every construction is wasted work.
     */
    private static boolean globalThemeSetupDone;

    /**
     * Constructor for the {@link ThemeUpdater} class.
     */
    public ThemeUpdater() {
        // The defaults-source registration is global and idempotent, so only run it once per JVM
        if (globalThemeSetupDone) {
            return;
        }

        globalThemeSetupDone = true;

        // Set the package for theme properties, whose default font takes the selected language's font family
        FlatLaf.registerCustomDefaultsSource("com.dhk.theme");

        // FlatLaf re-applies the installed theme by itself when the Windows text size changes, so windows are re-fitted
        UIManager.addPropertyChangeListener(ThemeUpdater::refitAfterThemeReapplied);
    }

    /**
     * Re-fits every showing fitted window after FlatLaf has re-applied the installed theme by itself, which it does
     * when the Windows text size changes and which re-lays out every window without fitting it to its new content size.
     *
     * @param lookAndFeelChangeEvent
     *            - The property change event fired by the {@link UIManager}
     */
    private static void refitAfterThemeReapplied(PropertyChangeEvent lookAndFeelChangeEvent) {
        // A theme switch installs a new look and feel, while FlatLaf's own re-apply fires the installed one again
        if (!"lookAndFeel".equals(lookAndFeelChangeEvent.getPropertyName())
                || lookAndFeelChangeEvent.getOldValue() != lookAndFeelChangeEvent.getNewValue()) {
            return;
        }

        // FlatLaf re-lays out every window right after firing this event, so the re-fit is queued behind that layout
        SwingUtilities.invokeLater(() -> {
            for (Window window : Window.getWindows()) {
                if (window.isShowing()) {
                    WindowUtil.refitWindow(window);
                }
            }
        });
    }

    /**
     * Updates the "look and feel" of the app.
     *
     * @param darkMode
     *            - Whether or not the dark mode "look and feel" should be applied or not
     */
    public void useDarkMode(boolean darkMode) {
        FlatAnimatedLafChange.showSnapshot();

        if (darkMode) {
            // Apply the dark theme
            FlatDarculaLaf.setup();
        } else {
            // Apply the light theme
            FlatIntelliJLaf.setup();
        }

        FlatLaf.updateUI();
        FlatAnimatedLafChange.hideSnapshotWithAnimation();
    }

}
