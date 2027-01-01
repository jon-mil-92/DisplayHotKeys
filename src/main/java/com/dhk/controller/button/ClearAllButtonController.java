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

import javax.swing.JOptionPane;

import com.dhk.controller.DhkController;
import com.dhk.controller.IController;
import com.dhk.localization.Localizer;
import com.dhk.main.AppRefresher;
import com.dhk.model.DhkModel;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;
import com.dhk.view.dialog.ConfirmationDialog;

/**
 * Controls the Clear All button. Listeners are added to the corresponding view component so that when the Clear All
 * button is pressed, the display mode, DPI scale percentage, scaling mode, and hot key for each slot for the selected
 * display is set to default.
 *
 * @author Jonathan R. Miller
 */
public class ClearAllButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private DhkView view;
    private DhkController controller;
    private SettingsManager settingsMgr;
    private AppRefresher appRefresher;

    /**
     * Constructor for the {@link ClearAllButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param controller
     *            - The controller for the application
     * @param settingsMgr
     *            - The settings manager for the application
     */
    public ClearAllButtonController(DhkModel model, DhkView view, DhkController controller,
            SettingsManager settingsMgr) {
        this.model = model;
        this.view = view;
        this.controller = controller;
        this.settingsMgr = settingsMgr;
    }

    @Override
    public void initController() {
        appRefresher = new AppRefresher(model, view, controller, settingsMgr);
    }

    @Override
    public void initListeners() {
        view.getClearAllButton().addActionListener(_ -> onClearAllButtonClicked());

        initStateChangeListeners(view.getClearAllButton(), view.getDefaultFocusComponent());
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Clears all slots for the selected display and then update the UI.
     */
    private void onClearAllButtonClicked() {
        view.getDefaultFocusComponent().requestFocusInWindow();

        if (getUserConfirmation() == JOptionPane.YES_OPTION) {
            int displayIndex = view.getDisplayIds().getSelectedIndex();

            for (int slotId = 1; slotId <= model.getMaxNumOfSlots(); slotId++) {
                settingsMgr.clearIniSlot(model.getDisplayId(displayIndex), slotId);
            }

            appRefresher.reInitApp();
        }
    }

    /**
     * Shows a confirmation window that asks if the user wants to clear all slots.
     *
     * @return The return value from the option pane
     */
    private int getUserConfirmation() {
        ConfirmationDialog confirmationDialog = new ConfirmationDialog(view.getFrame(),
                Localizer.getText("clearAll.title"), Localizer.getText("clearAll.message"));

        return confirmationDialog.showConfirmationDialog();
    }

}
