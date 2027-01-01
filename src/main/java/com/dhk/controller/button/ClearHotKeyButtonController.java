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

import com.dhk.controller.HotKeysController;
import com.dhk.controller.IController;
import com.dhk.model.DhkModel;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;
import com.dhk.view.button.Button;
import com.dhk.window.WindowUtil;

/**
 * Controls the Clear Hot Key buttons. Listeners are added to the corresponding view components so that when the Clear
 * Hot Key button is pressed, the corresponding hot key is cleared.
 *
 * @author Jonathan R. Miller
 */
public class ClearHotKeyButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private DhkView view;
    private SettingsManager settingsMgr;
    private HotKeysController hotKeysController;

    /**
     * Constructor for the {@link ClearHotKeyButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param settingsMgr
     *            - The settings manager for the application
     * @param hotKeysController
     *            - The controller for hot key management
     */
    public ClearHotKeyButtonController(DhkModel model, DhkView view, SettingsManager settingsMgr,
            HotKeysController hotKeysController) {
        this.model = model;
        this.view = view;
        this.settingsMgr = settingsMgr;
        this.hotKeysController = hotKeysController;
    }

    @Override
    public void initController() {
    }

    @Override
    public void initListeners() {
        for (int i = 0; i < view.getNumOfSlots(); i++) {
            int slotIndex = i;
            Button clearHotKeyButton = view.getSlot(slotIndex).getClearHotKeyButton();

            clearHotKeyButton.addActionListener(_ -> onClearHotKeyButtonClicked(slotIndex));
            initStateChangeListeners(clearHotKeyButton, view.getDefaultFocusComponent());
        }
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Clears the hot key for the specified slot of the selected display.
     *
     * @param slotIndex
     *            - The index of the slot to clear the hot key for
     */
    private void onClearHotKeyButtonClicked(int slotIndex) {
        int displayIndex = view.getDisplayIds().getSelectedIndex();
        String displayId = model.getDisplayIds()[displayIndex];
        int slotId = slotIndex + 1;

        model.getSlot(displayIndex, slotIndex).getHotKey().getKeys().clear();
        view.getSlot(slotIndex).getHotKey()
                .setText(model.getSlot(displayIndex, slotIndex).getHotKey().getHotKeyString());
        view.getSlot(slotIndex).getClearHotKeyButton().setEnabled(false);
        settingsMgr.saveIniSlotHotKey(displayId, slotId, model.getSlot(displayIndex, slotIndex).getHotKey());
        WindowUtil.refitWindow(view.getFrame());

        if (hotKeysController != null) {
            hotKeysController.rebuildActiveKeyCodes();
        }

        view.getDefaultFocusComponent().requestFocusInWindow();
    }

}
