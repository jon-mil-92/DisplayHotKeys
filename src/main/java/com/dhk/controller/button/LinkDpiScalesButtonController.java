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
package com.dhk.controller.button;

import com.dhk.controller.IController;
import com.dhk.model.DhkModel;
import com.dhk.settings.SettingsManager;
import com.dhk.view.dialog.GlobalSettingsDialog;

/**
 * Controls the Link DPI Scales button of a global settings dialog, which sets whether the global DPI scale hot keys
 * keep the displays the same number of steps apart.
 *
 * @author Jonathan R. Miller
 */
public class LinkDpiScalesButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private SettingsManager settingsMgr;
    private GlobalSettingsDialog globalSettingsDialog;

    /**
     * Constructor for the {@link LinkDpiScalesButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param settingsMgr
     *            - The settings manager for the application
     * @param globalSettingsDialog
     *            - The global settings dialog showing the button to control
     */
    public LinkDpiScalesButtonController(DhkModel model, SettingsManager settingsMgr,
            GlobalSettingsDialog globalSettingsDialog) {
        this.model = model;
        this.settingsMgr = settingsMgr;
        this.globalSettingsDialog = globalSettingsDialog;
    }

    @Override
    public void initController() {
    }

    @Override
    public void initListeners() {
        globalSettingsDialog.getLinkDpiScalesButton().addActionListener(_ -> onLinkDpiScalesButtonClicked());

        initStateChangeListeners(globalSettingsDialog.getLinkDpiScalesButton(),
                globalSettingsDialog.getDefaultFocusComponent());
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Toggles whether the global DPI scale hot keys move every display together and saves the new state, which takes
     * effect at the next press.
     */
    private void onLinkDpiScalesButtonClicked() {
        model.setLinkDpiScales(!model.isLinkDpiScales());
        globalSettingsDialog.getLinkDpiScalesButton().setOn(model.isLinkDpiScales());
        settingsMgr.saveIniLinkDpiScales(model.isLinkDpiScales());

        globalSettingsDialog.getDefaultFocusComponent().requestFocusInWindow();
    }

}
