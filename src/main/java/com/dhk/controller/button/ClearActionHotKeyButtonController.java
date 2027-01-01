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
import com.dhk.model.DisplayAction;
import com.dhk.model.HotKey;
import com.dhk.settings.SettingsManager;
import com.dhk.view.component.HotKeyRow;
import com.dhk.view.dialog.AdditionalHotKeysDialog;

/**
 * Controls the Clear Hot Key buttons of an additional hot keys dialog, which clear the action hot keys of the dialog's
 * display.
 *
 * @author Jonathan R. Miller
 */
public class ClearActionHotKeyButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private SettingsManager settingsMgr;
    private HotKeysController hotKeysController;
    private AdditionalHotKeysDialog additionalHotKeysDialog;

    /**
     * Constructor for the {@link ClearActionHotKeyButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param settingsMgr
     *            - The settings manager for the application
     * @param hotKeysController
     *            - The controller for hot key management
     * @param additionalHotKeysDialog
     *            - The additional hot keys dialog showing the buttons to control
     */
    public ClearActionHotKeyButtonController(DhkModel model, SettingsManager settingsMgr,
            HotKeysController hotKeysController, AdditionalHotKeysDialog additionalHotKeysDialog) {
        this.model = model;
        this.settingsMgr = settingsMgr;
        this.hotKeysController = hotKeysController;
        this.additionalHotKeysDialog = additionalHotKeysDialog;
    }

    @Override
    public void initController() {
    }

    @Override
    public void initListeners() {
        for (DisplayAction action : DisplayAction.values()) {
            HotKeyRow actionHotKeyRow = additionalHotKeysDialog.getActionHotKeyRow(action);

            actionHotKeyRow.getClearHotKeyButton().addActionListener(_ -> onClearActionHotKeyButtonClicked(action));

            initStateChangeListeners(actionHotKeyRow.getClearHotKeyButton(),
                    additionalHotKeysDialog.getDefaultFocusComponent());
        }
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Clears and saves the display's hot key of the given action, then returns the focus to the dialog so the Clear Hot
     * Key button it disables does not keep it.
     *
     * @param action
     *            - The action of the hot key to clear
     */
    private void onClearActionHotKeyButtonClicked(DisplayAction action) {
        int displayIndex = additionalHotKeysDialog.getDisplayIndex();
        HotKey hotKey = model.getActionHotKey(displayIndex, action);
        HotKeyRow actionHotKeyRow = additionalHotKeysDialog.getActionHotKeyRow(action);

        hotKey.getKeys().clear();
        actionHotKeyRow.setHotKeyText(hotKey.getHotKeyString());
        actionHotKeyRow.getClearHotKeyButton().setEnabled(false);
        settingsMgr.saveIniActionHotKey(model.getDisplayIds()[displayIndex], action, hotKey);
        hotKeysController.rebuildActiveKeyCodes();

        additionalHotKeysDialog.getDefaultFocusComponent().requestFocusInWindow();
    }

}
