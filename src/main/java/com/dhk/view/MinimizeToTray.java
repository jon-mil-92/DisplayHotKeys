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
package com.dhk.view;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.function.Consumer;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import com.dhk.model.DhkModel;
import com.dhk.tray.SystemTrayIcon;
import com.dhk.view.component.NotificationDot;
import com.dhk.window.WindowUtil;
import com.formdev.flatlaf.extras.FlatSVGIcon;

/**
 * Enables the application to be minimized to the system tray and restored from the system tray. A single instance lives
 * for the whole application lifetime so re-initializations reuse the live tray instead of rebuilding it.
 *
 * @author Jonathan R. Miller
 */
public class MinimizeToTray {

    private DhkModel model;
    private DhkView view;
    private Consumer<Runnable> settingsDialogShower;
    private Consumer<Runnable> aboutDialogShower;
    private FlatSVGIcon trayIcon;
    private SystemTrayIcon systemTrayIcon;
    private boolean updateAvailable;

    /**
     * Tooltip text of the notification area icon.
     */
    private static final String TRAY_NAME = "Display Hot Keys";

    /**
     * Diameter of the notification dot as a share of the tray icon's size, which leaves most of the plus sign visible.
     */
    private static final double DOT_DIAMETER_RATIO = 0.375;

    /**
     * Width of the gap around the notification dot as a share of the tray icon's size.
     */
    private static final double DOT_GAP_RATIO = 0.0625;

    /**
     * Constructor for the {@link MinimizeToTray} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param iconResourcePath
     *            - The icon resource path for the tray icon
     * @param settingsDialogShower
     *            - The action that shows the "Global Settings" dialog, given the action to run when it closes
     * @param aboutDialogShower
     *            - The action that shows the "About App" dialog, given the action to run when it closes
     */
    public MinimizeToTray(DhkModel model, DhkView view, String iconResourcePath,
            Consumer<Runnable> settingsDialogShower, Consumer<Runnable> aboutDialogShower) {
        this.model = model;
        this.view = view;
        this.settingsDialogShower = settingsDialogShower;
        this.aboutDialogShower = aboutDialogShower;

        // Kept as a vector, so every icon size is rasterized from it rather than resampled from one fixed size
        trayIcon = new FlatSVGIcon(getClass().getResource(iconResourcePath));
    }

    /**
     * Minimizes the application to the system tray.
     */
    public void execute() {
        // Hide the taskbar icon
        view.getFrame().setVisible(false);

        if (systemTrayIcon == null) {
            startSystemTray();
        } else {
            systemTrayIcon.setVisible(true);
        }
    }

    /**
     * Starts the system tray icon and wires its menu, restoring the application instead when the icon cannot start,
     * since the hidden frame would otherwise be left with no way back.
     */
    private void startSystemTray() {
        systemTrayIcon = new SystemTrayIcon();

        // Installed before the icon starts, so the icon never shows without its menu
        installTrayMenu();

        if (!systemTrayIcon.start(TRAY_NAME, this::renderTrayIconPixels)) {
            restoreAction();
        }
    }

    /**
     * Renders the tray icon at the given size, undoing the user interface scale the icon applies to itself so the
     * artwork lands on exactly the requested pixels. Rendering from the vector at that size keeps the icon sharp at
     * every scale, since nothing is resampled from another size.
     *
     * @param iconWidth
     *            - The icon width in pixels
     * @param iconHeight
     *            - The icon height in pixels
     *
     * @return The rendered icon pixels in packed ARGB order
     */
    private int[] renderTrayIconPixels(int iconWidth, int iconHeight) {
        // Straight alpha, as icons are composited that way and premultiplied edge pixels would be darkened twice
        BufferedImage iconImage = new BufferedImage(iconWidth, iconHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = iconImage.createGraphics();
        FlatSVGIcon sizedIcon = trayIcon.derive(iconWidth, iconHeight);

        // Dividing by the size it reports cancels its own scaling, whatever that factor happens to be
        double horizontalScale = (double) iconWidth / sizedIcon.getIconWidth();
        double verticalScale = (double) iconHeight / sizedIcon.getIconHeight();

        graphics.scale(horizontalScale, verticalScale);
        sizedIcon.paintIcon(null, graphics, 0, 0);
        graphics.dispose();

        if (updateAvailable) {
            paintNotificationDot(iconImage);
        }

        return ((DataBufferInt) iconImage.getRaster().getDataBuffer()).getData();
    }

    /**
     * Paints the notification dot into the top-right corner of a rendered tray icon.
     *
     * @param iconImage
     *            - The rendered tray icon
     */
    private void paintNotificationDot(BufferedImage iconImage) {
        Graphics2D graphics = iconImage.createGraphics();
        double diameter = Math.round(iconImage.getWidth() * DOT_DIAMETER_RATIO);
        double gap = iconImage.getWidth() * DOT_GAP_RATIO;

        double centerX = iconImage.getWidth() - diameter / 2;
        double centerY = diameter / 2;

        NotificationDot.cutOut(graphics, centerX, centerY, diameter + 2 * gap);
        NotificationDot.paint(graphics, centerX, centerY, diameter);
        graphics.dispose();
    }

    /**
     * Dismisses a showing tray menu when the display configuration has changed, since the menu was placed against the
     * old geometry. Only the dismissal happens here, as it is the sole part that cannot wait.
     */
    public void onDisplayConfigurationChanged() {
        if (systemTrayIcon == null) {
            return;
        }

        systemTrayIcon.dismissMenu();
    }

    /**
     * Gives a running tray icon its menu in the newly selected language, since the menu is otherwise only built when
     * the icon starts.
     */
    public void onLanguageChanged() {
        if (systemTrayIcon == null) {
            return;
        }

        installTrayMenu();
    }

    /**
     * Shows or hides the notification dots of the tray icon and its about item, including on an icon that is hidden or
     * starts later.
     *
     * @param updateAvailable
     *            - Whether an update is available
     */
    public void setUpdateAvailable(boolean updateAvailable) {
        if (this.updateAvailable == updateAvailable) {
            return;
        }

        this.updateAvailable = updateAvailable;

        if (systemTrayIcon == null) {
            return;
        }

        systemTrayIcon.refreshIcon();
        installTrayMenu();
    }

    /**
     * Installs the tray icon's menu in the selected language and the current theme, replacing any menu it has.
     */
    private void installTrayMenu() {
        new TrayMenu(systemTrayIcon, updateAvailable, this::restoreAction, this::onSettingsItemSelected,
                this::onAboutItemSelected, this::onExitItemSelected).install();
    }

    /**
     * Shows the "Global Settings" dialog.
     */
    private void onSettingsItemSelected() {
        hideSystemTray();

        // The dialog builds its components when shown, so it is shown from the event dispatching thread
        SwingUtilities.invokeLater(() -> settingsDialogShower.accept(this::onSettingsDialogClosed));
    }

    /**
     * Shows the tray icon again when the "Global Settings" dialog opened from it closes, or restores the application
     * instead when minimizing to the tray was turned off in that dialog, since the application should then no longer
     * sit in the tray.
     */
    private void onSettingsDialogClosed() {
        if (!model.isMinimizeToTray()) {
            restoreAction();

            return;
        }

        showSystemTray();
    }

    /**
     * Restores the application from the system tray.
     */
    private void restoreAction() {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                JFrame frame = view.getFrame();
                frame.setExtendedState(JFrame.NORMAL);
                frame.setVisible(true);

                // Showing alone cannot take the foreground from the tray menu's thread, so bring the frame forward
                frame.toFront();
                view.getDefaultFocusComponent().requestFocusInWindow();
            }
        });

        // Re-fit after the frame is shown so layout staleness accrued while hidden does not surface as scroll bars
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                WindowUtil.refitWindow(view.getFrame());
            }
        });

        shutDownSystemTray();
    }

    /**
     * Shows an "About App" dialog.
     */
    private void onAboutItemSelected() {
        hideSystemTray();

        // The current controller builds the dialog per show, so it binds to the current frame
        aboutDialogShower.accept(this::showSystemTray);
    }

    /**
     * Hides the tray icon, keeping it alive so dialogs can show the same instance again on close.
     */
    private void hideSystemTray() {
        if (systemTrayIcon != null) {
            systemTrayIcon.setVisible(false);
        }
    }

    /**
     * Shows the tray icon again after a dialog opened from its menu closes.
     */
    private void showSystemTray() {
        if (systemTrayIcon != null) {
            systemTrayIcon.setVisible(true);
        }
    }

    /**
     * Exits the application.
     */
    private void onExitItemSelected() {
        shutDownSystemTray();
        System.exit(0);
    }

    /**
     * Shuts down the tray icon and clears it so the next minimize starts it again.
     */
    public void shutDownSystemTray() {
        if (systemTrayIcon != null) {
            systemTrayIcon.setVisible(false);
            systemTrayIcon.stop();
            systemTrayIcon = null;
        }
    }

}
