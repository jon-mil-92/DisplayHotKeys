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
import com.dhk.view.dialog.GlobalSettingsDialog;

/**
 * Controls the Clear Hot Key buttons of a global settings dialog, which clear the Display Info hot key and the global
 * action hot keys.
 *
 * @author Jonathan R. Miller
 */
public class ClearGlobalHotKeyButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private SettingsManager settingsMgr;
    private HotKeysController hotKeysController;
    private GlobalSettingsDialog globalSettingsDialog;

    /**
     * Constructor for the {@link ClearGlobalHotKeyButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param settingsMgr
     *            - The settings manager for the application
     * @param hotKeysController
     *            - The controller for hot key management
     * @param globalSettingsDialog
     *            - The global settings dialog showing the buttons to control
     */
    public ClearGlobalHotKeyButtonController(DhkModel model, SettingsManager settingsMgr,
            HotKeysController hotKeysController, GlobalSettingsDialog globalSettingsDialog) {
        this.model = model;
        this.settingsMgr = settingsMgr;
        this.hotKeysController = hotKeysController;
        this.globalSettingsDialog = globalSettingsDialog;
    }

    @Override
    public void initController() {
    }

    @Override
    public void initListeners() {
        HotKeyRow displayInfoHotKeyRow = globalSettingsDialog.getDisplayInfoHotKeyRow();

        displayInfoHotKeyRow.getClearHotKeyButton().addActionListener(_ -> onClearDisplayInfoHotKeyButtonClicked());

        initStateChangeListeners(displayInfoHotKeyRow.getClearHotKeyButton(),
                globalSettingsDialog.getDefaultFocusComponent());

        for (DisplayAction action : DisplayAction.values()) {
            HotKeyRow actionHotKeyRow = globalSettingsDialog.getActionHotKeyRow(action);

            actionHotKeyRow.getClearHotKeyButton().addActionListener(_ -> onClearActionHotKeyButtonClicked(action));

            initStateChangeListeners(actionHotKeyRow.getClearHotKeyButton(),
                    globalSettingsDialog.getDefaultFocusComponent());
        }
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Clears the Display Info hot key and saves the cleared hot key.
     */
    private void onClearDisplayInfoHotKeyButtonClicked() {
        HotKey hotKey = model.getDisplayInfoHotKey();

        clearHotKey(hotKey, globalSettingsDialog.getDisplayInfoHotKeyRow(),
                () -> settingsMgr.saveIniDisplayInfoHotKey(hotKey));
    }

    /**
     * Clears the global hot key of the given action and saves the cleared hot key.
     *
     * @param action
     *            - The action of the hot key to clear
     */
    private void onClearActionHotKeyButtonClicked(DisplayAction action) {
        HotKey hotKey = model.getGlobalActionHotKey(action);

        clearHotKey(hotKey, globalSettingsDialog.getActionHotKeyRow(action),
                () -> settingsMgr.saveIniGlobalActionHotKey(action, hotKey));
    }

    /**
     * Clears and saves the given hot key, then returns the focus to the dialog so the Clear Hot Key button it disables
     * does not keep it.
     *
     * @param hotKey
     *            - The hot key to clear
     * @param hotKeyRow
     *            - The dialog row showing the hot key
     * @param saveAction
     *            - The action that saves the cleared hot key
     */
    private void clearHotKey(HotKey hotKey, HotKeyRow hotKeyRow, Runnable saveAction) {
        hotKey.getKeys().clear();
        hotKeyRow.setHotKeyText(hotKey.getHotKeyString());
        hotKeyRow.getClearHotKeyButton().setEnabled(false);
        saveAction.run();
        hotKeysController.rebuildActiveKeyCodes();

        globalSettingsDialog.getDefaultFocusComponent().requestFocusInWindow();
    }

}
