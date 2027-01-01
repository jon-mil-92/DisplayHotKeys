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
package com.dhk.controller;

import com.dhk.model.DhkModel;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;

/**
 * Controls the combo box for the selected display. Listeners are added to the corresponding view component so that when
 * a new display is selected, it is saved and the view components are changed to those for the selected display.
 *
 * @author Jonathan R. Miller
 */
public class SelectedDisplayController implements IController {

    private DhkModel model;
    private DhkView view;
    private SettingsManager settingsMgr;

    /**
     * Constructor for the {@link SelectedDisplayController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param settingsMgr
     *            - The settings manager for the application
     */
    public SelectedDisplayController(DhkModel model, DhkView view, SettingsManager settingsMgr) {
        this.model = model;
        this.view = view;
        this.settingsMgr = settingsMgr;
    }

    @Override
    public void initController() {
    }

    @Override
    public void initListeners() {
        view.getDisplayIds().addActionListener(_ -> onDisplaySelected());
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Saves the display selected in the view and shows its slots.
     */
    private void onDisplaySelected() {
        int displayIndex = view.getDisplayIds().getSelectedIndex();

        settingsMgr.saveIniSelectedDisplay(model.getDisplayIds()[displayIndex]);
        view.showDisplay(displayIndex);
    }

}
