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
package com.dhk.controller;

import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;

import javax.swing.SwingUtilities;

import com.dhk.model.DhkModel;
import com.dhk.view.DhkView;
import com.dhk.view.MinimizeToTray;
import com.dhk.window.WindowUtil;

/**
 * Controls the application's window. The window listener is initialized with this class, and it brings up the shared
 * minimize-to-tray object when the frame starts hidden for the tray.
 *
 * @author Jonathan R. Miller
 */
public class WindowController implements IController, KeyEventDispatcher, WindowListener {

    private DhkModel model;
    private DhkView view;
    private MinimizeToTray minimizeToTray;

    /**
     * Constructor for the {@link WindowController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param minimizeToTray
     *            - The application-lifetime minimize-to-tray object shared across re-initializations
     */
    public WindowController(DhkModel model, DhkView view, MinimizeToTray minimizeToTray) {
        this.model = model;
        this.view = view;
        this.minimizeToTray = minimizeToTray;
    }

    @Override
    public void initController() {
        /*
         * A frame held back for the tray is never shown, so it raises no iconified event to hand it off. Bring the tray
         * up here instead, since the tray menu wires its own callbacks and needs nothing from the window listener
         */
        if (view.isStartMinimizedToTray()) {
            minimizeToTray.execute();
        }
    }

    @Override
    public void initListeners() {
        view.getFrame().addWindowListener(this);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this);
    }

    @Override
    public void cleanUp() {
        // The frame and focus manager survive the re-initialization, so this comes off them rather than stacking up
        view.getFrame().removeWindowListener(this);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        /*
         * When F10 is pressed in a window, Windows selects the window's menu and the buttons stop reacting to the
         * pointer until the next click. Returning true discards the key before Windows acts on it. Hot keys that use
         * F10 still work, because they are read by the native input hook instead of from the window
         */
        return e.getKeyCode() == KeyEvent.VK_F10;
    }

    @Override
    public void windowIconified(WindowEvent e) {
        if (model.isMinimizeToTray()) {
            minimizeToTray.execute();
        }
    }

    @Override
    public void windowClosed(WindowEvent e) {
    }

    @Override
    public void windowDeiconified(WindowEvent e) {
        // Re-fit after the frame is shown so staleness accrued while iconified does not surface as scroll bars
        SwingUtilities.invokeLater(() -> WindowUtil.refitWindow(view.getFrame()));
    }

    @Override
    public void windowClosing(WindowEvent e) {
        // Closing to the tray is a refinement of minimizing to the tray, so it only applies while that is on
        if (model.isMinimizeToTray() && model.isCloseToTray()) {
            minimizeToTray.execute();

            return;
        }

        minimizeToTray.shutDownSystemTray();
        System.exit(0);
    }

    @Override
    public void windowOpened(WindowEvent e) {
    }

    @Override
    public void windowActivated(WindowEvent e) {
    }

    @Override
    public void windowDeactivated(WindowEvent e) {
    }

}
