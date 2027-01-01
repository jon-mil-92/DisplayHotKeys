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

import com.dhk.controller.DhkController;
import com.dhk.controller.IController;
import com.dhk.main.AppRefresher;
import com.dhk.model.DhkModel;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;
import com.dhk.view.button.Button;

/**
 * Controls the Clear Slot buttons. Listeners are added to the corresponding view components so that when a Clear Slot
 * button is pressed, the display mode, DPI scale percentage, scaling mode, orientation mode, and hot key for that slot
 * are reset to their default values.
 *
 * @author Jonathan R. Miller
 */
public class ClearSlotButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private DhkView view;
    private DhkController controller;
    private SettingsManager settingsMgr;
    private AppRefresher appRefresher;

    /**
     * Constructor for the {@link ClearSlotButtonController} class.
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
    public ClearSlotButtonController(DhkModel model, DhkView view, DhkController controller,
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
        for (int i = 0; i < view.getNumOfSlots(); i++) {
            int slotIndex = i;
            Button clearSlotButton = view.getSlot(slotIndex).getClearSlotButton();

            clearSlotButton.addActionListener(_ -> onClearSlotButtonClicked(slotIndex));
            initStateChangeListeners(clearSlotButton, view.getDefaultFocusComponent());
        }
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Clears the specified slot of the selected display by resetting every setting to default and updating the UI.
     *
     * @param slotIndex
     *            - The index of the slot to clear
     */
    private void onClearSlotButtonClicked(int slotIndex) {
        int displayIndex = view.getDisplayIds().getSelectedIndex();

        settingsMgr.clearIniSlot(model.getDisplayId(displayIndex), slotIndex + 1);
        appRefresher.reInitApp();
    }

}
