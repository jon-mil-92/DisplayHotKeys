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
package com.dhk.tray;

import java.awt.Rectangle;

import javax.swing.SwingUtilities;

/**
 * Manages the notification area icon and its menu through the native library. The native layer owns the icon and shows
 * the menu itself, so neither waits on the virtual machine, and this class forwards each chosen item to the registered
 * listener on the EDT.
 *
 * @author Jonathan R. Miller
 */
public class SystemTrayIcon {

    private ITrayIconListener trayIconListener;
    private ITrayIconRenderer trayIconRenderer;
    private int appliedIconWidth;
    private int appliedIconHeight;
    private volatile Rectangle reportedIconSize;

    /**
     * Fallback icon size in pixels when the native small icon size is unavailable, matching the Windows default.
     */
    private static final int DEFAULT_ICON_SIZE = 16;

    /**
     * Index of the menu background color in the colors handed to {@link #setMenu}.
     */
    public static final int MENU_COLOR_BACKGROUND = 0;

    /**
     * Index of the item text color in the colors handed to {@link #setMenu}.
     */
    public static final int MENU_COLOR_FOREGROUND = 1;

    /**
     * Index of the highlighted item's fill color in the colors handed to {@link #setMenu}.
     */
    public static final int MENU_COLOR_SELECTION_BACKGROUND = 2;

    /**
     * Index of the highlighted item's text color in the colors handed to {@link #setMenu}.
     */
    public static final int MENU_COLOR_SELECTION_FOREGROUND = 3;

    /**
     * Index of the menu border color in the colors handed to {@link #setMenu}.
     */
    public static final int MENU_COLOR_BORDER = 4;

    /**
     * Index of the notification dot color in the colors handed to {@link #setMenu}.
     */
    public static final int MENU_COLOR_NOTIFICATION = 5;

    /**
     * Number of colors handed to {@link #setMenu}.
     */
    public static final int MENU_COLOR_COUNT = 6;

    /**
     * Index of the distance from the end of an item's text to its trailing edge in the metrics handed to
     * {@link #setMenu}, which the native layer adds to the text width it measures at the display's scale.
     */
    public static final int MENU_METRIC_TRAILING_INSET = 0;

    /**
     * Index of the item height in the metrics handed to {@link #setMenu}.
     */
    public static final int MENU_METRIC_ITEM_HEIGHT = 1;

    /**
     * Index of the distance from an item's leading edge to its text in the metrics handed to {@link #setMenu}.
     */
    public static final int MENU_METRIC_TEXT_INSET = 2;

    /**
     * Index of the item font size in the metrics handed to {@link #setMenu}.
     */
    public static final int MENU_METRIC_FONT_SIZE = 3;

    /**
     * Index of the notification dot's diameter in the metrics handed to {@link #setMenu}.
     */
    public static final int MENU_METRIC_NOTIFICATION_DIAMETER = 4;

    /**
     * Number of metrics handed to {@link #setMenu}.
     */
    public static final int MENU_METRIC_COUNT = 5;

    /**
     * Item index handed to {@link #setMenu} when no item has a notification dot.
     */
    public static final int NO_NOTIFICATION_ITEM = -1;

    /**
     * Default constructor for the {@link SystemTrayIcon} class.
     */
    public SystemTrayIcon() {
    }

    static {
        try {
            System.loadLibrary("SystemTrayIcon");
        } catch (UnsatisfiedLinkError e) {
            e.printStackTrace();
        }
    }

    /**
     * Registers a listener that will be notified when the native layer reports a tray icon interaction.
     *
     * @param listener
     *            - The listener to notify
     */
    public void registerTrayIconListener(ITrayIconListener listener) {
        this.trayIconListener = listener;
    }

    /**
     * Defines a JNI function to start the native notification area icon.
     *
     * @param tooltip
     *            - The tooltip text to show for the icon
     * @param iconPixels
     *            - The icon pixels in packed ARGB order, row by row from the top
     * @param iconWidth
     *            - The icon width in pixels
     * @param iconHeight
     *            - The icon height in pixels
     *
     * @return Whether the icon started, which includes a start still waiting on a busy shell
     */
    private native boolean nativeStart(String tooltip, int[] iconPixels, int iconWidth, int iconHeight);

    /**
     * Defines a JNI function to stop the native notification area icon.
     */
    private native void nativeStop();

    /**
     * Defines a JNI function to replace the icon shown in the notification area. The replacement is applied on the
     * native thread that owns the icon, so success means the work was handed over rather than finished.
     *
     * @param iconPixels
     *            - The icon pixels in packed ARGB order, row by row from the top
     * @param iconWidth
     *            - The icon width in pixels
     * @param iconHeight
     *            - The icon height in pixels
     *
     * @return Whether the replacement was handed over to the thread that owns the icon
     */
    private native boolean nativeSetIcon(int[] iconPixels, int iconWidth, int iconHeight);

    /**
     * Defines a JNI function to show or hide the icon without releasing the native resources backing it.
     *
     * @param visible
     *            - Whether the icon should be shown
     */
    private native void nativeSetVisible(boolean visible);

    /**
     * Defines a JNI function to get the notification area icon size for the current display scale.
     *
     * @return The icon width and height in pixels, or null when the size is unavailable
     */
    private native int[] nativeQueryIconSize();

    /**
     * Defines a JNI function to set the items and style of the menu the native layer shows for the icon.
     *
     * @param itemTexts
     *            - The text of each item, in the order the items are shown and reported
     * @param notificationItemIndex
     *            - The index of the item with a notification dot, or NO_NOTIFICATION_ITEM for none
     * @param menuColors
     *            - The menu colors in packed ARGB order, indexed by the MENU_COLOR constants
     * @param menuMetrics
     *            - The menu metrics in unscaled pixels, indexed by the MENU_METRIC constants
     * @param fontFamily
     *            - The family of the installed font the items are drawn in
     *
     * @return Whether the menu was accepted
     */
    private native boolean nativeSetMenu(String[] itemTexts, int notificationItemIndex, int[] menuColors,
            int[] menuMetrics, String fontFamily);

    /**
     * Defines a JNI function to close the menu when one is open.
     */
    private native void nativeDismissMenu();

    /**
     * Starts the notification area icon with the given tooltip and renderer. Must be called after registering a
     * listener, since the native layer resolves the callbacks when it starts.
     *
     * @param tooltip
     *            - The tooltip text to show for the icon
     * @param renderer
     *            - The renderer that draws the icon at the size the notification area asks for
     *
     * @return Whether the icon started, which includes a start still waiting on a busy shell
     */
    public boolean start(String tooltip, ITrayIconRenderer renderer) {
        trayIconRenderer = renderer;

        Rectangle iconSize = resolveIconSize();
        int[] iconPixels = trayIconRenderer.renderIconPixels(iconSize.width, iconSize.height);

        appliedIconWidth = iconSize.width;
        appliedIconHeight = iconSize.height;

        return nativeStart(tooltip, iconPixels, iconSize.width, iconSize.height);
    }

    /**
     * Stops the notification area icon and clears the registered listener and renderer, so a rescale still queued finds
     * nothing to apply.
     */
    public void stop() {
        nativeStop();

        this.trayIconListener = null;
        this.trayIconRenderer = null;
    }

    /**
     * Shows or hides the icon, keeping the native resources alive so it can be shown again cheaply.
     *
     * @param visible
     *            - Whether the icon should be shown
     */
    public void setVisible(boolean visible) {
        nativeSetVisible(visible);
    }

    /**
     * Renders the icon again at its current size, for when what the renderer draws has changed. Must be called on the
     * AWT event dispatching thread, which the renderer and the applied size are confined to.
     */
    public void refreshIcon() {
        int[] iconPixels = trayIconRenderer.renderIconPixels(appliedIconWidth, appliedIconHeight);

        nativeSetIcon(iconPixels, appliedIconWidth, appliedIconHeight);
    }

    /**
     * Sets the items and style of the menu shown for the icon. The native layer copies everything, so showing the menu
     * never calls back here, and scales every metric for the display each menu opens on.
     *
     * @param itemTexts
     *            - The text of each item, in the order the items are shown and reported
     * @param notificationItemIndex
     *            - The index of the item with a notification dot, or NO_NOTIFICATION_ITEM for none
     * @param menuColors
     *            - The menu colors in packed ARGB order, indexed by the MENU_COLOR constants
     * @param menuMetrics
     *            - The menu metrics in unscaled pixels, indexed by the MENU_METRIC constants
     * @param fontFamily
     *            - The family of the installed font the items are drawn in
     *
     * @return Whether the menu was accepted
     */
    public boolean setMenu(String[] itemTexts, int notificationItemIndex, int[] menuColors, int[] menuMetrics,
            String fontFamily) {
        return nativeSetMenu(itemTexts, notificationItemIndex, menuColors, menuMetrics, fontFamily);
    }

    /**
     * Closes the menu when one is open, without waiting for it to finish closing.
     */
    public void dismissMenu() {
        nativeDismissMenu();
    }

    /**
     * Resolves the notification area icon size, falling back to the Windows default when the native size is
     * unavailable.
     *
     * @return The icon size, with the width and height in the bounds' width and height
     */
    private Rectangle resolveIconSize() {
        int[] nativeSize = nativeQueryIconSize();

        if (nativeSize == null || nativeSize.length < 2 || nativeSize[0] <= 0 || nativeSize[1] <= 0) {
            return new Rectangle(0, 0, DEFAULT_ICON_SIZE, DEFAULT_ICON_SIZE);
        }

        return new Rectangle(0, 0, nativeSize[0], nativeSize[1]);
    }

    /**
     * Called from native code once the menu has closed on a chosen item.
     *
     * @param itemIndex
     *            - The index of the chosen item, in the order the items were supplied
     */
    private void onMenuItemSelected(int itemIndex) {
        final ITrayIconListener listener = this.trayIconListener;

        if (listener != null) {
            // Forward to the EDT so every item action runs on the EDT
            SwingUtilities.invokeLater(() -> listener.onMenuItemSelected(itemIndex));
        }
    }

    /**
     * Called from native code when the task bar comes to rest within a display whose scale needs another icon size.
     * Only the latest size is kept, so moves arriving while the EDT is busy render the icon at most once.
     *
     * @param iconWidth
     *            - The icon width in pixels
     * @param iconHeight
     *            - The icon height in pixels
     */
    private void onIconSizeChanged(int iconWidth, int iconHeight) {
        reportedIconSize = new Rectangle(0, 0, iconWidth, iconHeight);

        // Applied on the EDT, which the renderer and the applied size are confined to
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                applyReportedIconSize();
            }
        });
    }

    /**
     * Rescales the icon to the latest size the native layer reported, unless the icon already has that size or has
     * stopped. The new size counts as applied only once the native layer accepts it.
     */
    private void applyReportedIconSize() {
        Rectangle iconSize = reportedIconSize;

        if (trayIconRenderer == null || (iconSize.width == appliedIconWidth && iconSize.height == appliedIconHeight)) {
            return;
        }

        int[] iconPixels = trayIconRenderer.renderIconPixels(iconSize.width, iconSize.height);

        if (!nativeSetIcon(iconPixels, iconSize.width, iconSize.height)) {
            return;
        }

        appliedIconWidth = iconSize.width;
        appliedIconHeight = iconSize.height;
    }

}
