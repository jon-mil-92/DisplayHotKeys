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
package com.dhk.input;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Reads keyboard and mouse input through the native library and delivers it to registered listeners. Keys are reported
 * as virtual key codes, which a listener pairs with the hot keys it is watching for.
 *
 * @author Jonathan R. Miller
 */
public class NativeInputHook {

    private volatile boolean running;
    private final List<INativeKeyListener> keyListeners;
    private final List<INativeMouseListener> mouseListeners;

    static {
        try {
            System.loadLibrary("NativeInputHook");
        } catch (UnsatisfiedLinkError e) {
            e.printStackTrace();
        }
    }

    /**
     * Default constructor for the {@link NativeInputHook} class.
     */
    public NativeInputHook() {
        keyListeners = new CopyOnWriteArrayList<>();
        mouseListeners = new CopyOnWriteArrayList<>();
    }

    /**
     * Defines a JNI function to install the keyboard and mouse hooks.
     *
     * @return Whether both hooks were installed
     */
    private native boolean nativeStart();

    /**
     * Defines a JNI function to remove the keyboard and mouse hooks.
     */
    private native void nativeStop();

    /**
     * Installs the hooks. The native layer reads input without placing anything in the path the rest of the system
     * receives its own input through, so a slow listener delays only later events reported here.
     *
     * @return Whether the hooks were installed
     */
    public synchronized boolean start() {
        if (running) {
            return true;
        }

        if (!nativeStart()) {
            return false;
        }

        running = true;

        return true;
    }

    /**
     * Removes the hooks. Only called when the application is exiting, so they are released deterministically rather
     * than at process teardown.
     */
    public synchronized void stop() {
        if (!running) {
            return;
        }

        running = false;

        nativeStop();
    }

    /**
     * Adds a listener notified of every native key event.
     *
     * @param listener
     *            - The listener to add
     */
    public void addKeyListener(INativeKeyListener listener) {
        keyListeners.add(listener);
    }

    /**
     * Removes a listener from the native key event notifications.
     *
     * @param listener
     *            - The listener to remove
     */
    public void removeKeyListener(INativeKeyListener listener) {
        keyListeners.remove(listener);
    }

    /**
     * Adds a listener notified of every native mouse button event.
     *
     * @param listener
     *            - The listener to add
     */
    public void addMouseListener(INativeMouseListener listener) {
        mouseListeners.add(listener);
    }

    /**
     * Removes a listener from the native mouse button event notifications.
     *
     * @param listener
     *            - The listener to remove
     */
    public void removeMouseListener(INativeMouseListener listener) {
        mouseListeners.remove(listener);
    }

    /**
     * Called from native code when a key changes state. Runs on the native reporting thread, so a slow listener delays
     * later events reported here but never input for other applications.
     *
     * @param virtualKeyCode
     *            - The virtual key code of the key that changed state
     * @param isPressed
     *            - Whether the key was pressed rather than released
     */
    private void onKeyEvent(int virtualKeyCode, boolean isPressed) {
        // Checked here and not for the mouse, since key events arrive at typing rate while clicks are occasional
        if (keyListeners.isEmpty()) {
            return;
        }

        NativeKeyEvent keyEvent = new NativeKeyEvent(virtualKeyCode);

        for (INativeKeyListener listener : keyListeners) {
            // Contained per listener, including an Error, so one failing listener never stops the rest from being told
            try {
                if (isPressed) {
                    listener.onKeyPressed(keyEvent);
                } else {
                    listener.onKeyReleased(keyEvent);
                }
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }
    }

    /**
     * Called from native code when the left mouse button changes state. Runs on the native reporting thread, so a slow
     * listener delays later events reported here but never input for other applications.
     *
     * @param isPressed
     *            - Whether the button was pressed rather than released
     */
    private void onMouseEvent(boolean isPressed) {
        for (INativeMouseListener listener : mouseListeners) {
            // Contained per listener, including an Error, so one failing listener never stops the rest from being told
            try {
                if (isPressed) {
                    listener.onMousePressed();
                } else {
                    listener.onMouseReleased();
                }
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }
    }

}
