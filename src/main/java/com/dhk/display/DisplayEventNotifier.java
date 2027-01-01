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
package com.dhk.display;

import javax.swing.SwingUtilities;

import com.dhk.window.IShellRestartListener;
import com.dhk.window.IWorkingAreaChangeListener;

/**
 * Manages native display change notifications. This class loads the native library and exposes start/stop methods. The
 * native code will call back and forward to the registered {@link IDisplayChangeListener} on the EDT.
 */
public class DisplayEventNotifier {

    private IDisplayChangeListener displayChangeListener;
    private IShellRestartListener shellRestartListener;
    private IWorkingAreaChangeListener workingAreaChangeListener;

    /**
     * Default constructor for the {@link DisplayEventNotifier} class.
     */
    public DisplayEventNotifier() {
    }

    static {
        try {
            System.loadLibrary("DisplayEventNotifier");
        } catch (UnsatisfiedLinkError e) {
            e.printStackTrace();
        }
    }

    /**
     * Register a listener that will be notified when the native layer detects a display change.
     *
     * @param listener
     *            - the listener to notify
     */
    public void registerDisplayChangeListener(IDisplayChangeListener listener) {
        this.displayChangeListener = listener;
    }

    /**
     * Register a listener that will be notified when the native layer detects a Windows shell restart.
     *
     * @param listener
     *            - the listener to notify
     */
    public void registerShellRestartListener(IShellRestartListener listener) {
        this.shellRestartListener = listener;
    }

    /**
     * Register a listener that will be notified when the native layer detects a working area change.
     *
     * @param listener
     *            - the listener to notify
     */
    public void registerWorkingAreaChangeListener(IWorkingAreaChangeListener listener) {
        this.workingAreaChangeListener = listener;
    }

    /**
     * Defines a JNI function to record the visible displays that the notifier compares against once it starts.
     *
     * @return True if any display is visible, otherwise false
     */
    private static native boolean nativeRecordDisplays();

    /**
     * Defines a JNI function to start the native display event notifier.
     */
    private native void nativeStart();

    /**
     * Defines a JNI function to stop the native display event notifier.
     */
    private native void nativeStop();

    /**
     * Records the visible displays that notifications started next compare against. Must be called right before the
     * displays are read, so a display that connects after that read is noticed even before the notifications start.
     *
     * @return True if any display is visible, otherwise false
     */
    public static boolean recordDisplays() {
        return nativeRecordDisplays();
    }

    /**
     * Start native display event notifications. Must be called after recording the displays and registering a listener.
     */
    public void start() {
        nativeStart();
    }

    /**
     * Stop native display event notifications.
     */
    public void stop() {
        nativeStop();
        this.displayChangeListener = null;
        this.shellRestartListener = null;
        this.workingAreaChangeListener = null;
    }

    /**
     * Called from native code when a display change is detected.
     */
    private void onDisplayConfigurationChanged() {
        final IDisplayChangeListener listener = this.displayChangeListener;

        if (listener != null) {
            // Forward to the EDT to run UI/model updates safely
            SwingUtilities.invokeLater(() -> listener.onDisplayConfigurationChanged());
        }
    }

    /**
     * Called from native code when a Windows shell restart is detected.
     */
    private void onShellRestarted() {
        final IShellRestartListener listener = this.shellRestartListener;

        if (listener != null) {
            // Forward to the EDT to run UI updates safely
            SwingUtilities.invokeLater(() -> listener.onShellRestarted());
        }
    }

    /**
     * Called from native code when a display's working area changes, such as when the task bar moves or resizes.
     */
    private void onWorkingAreaChanged() {
        final IWorkingAreaChangeListener listener = this.workingAreaChangeListener;

        if (listener != null) {
            // Forward to the EDT to run UI updates safely
            SwingUtilities.invokeLater(() -> listener.onWorkingAreaChanged());
        }
    }

}
