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
import com.dhk.controller.HotKeysController;
import com.dhk.controller.IController;
import com.dhk.model.DhkModel;
import com.dhk.model.DisplayAction;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;
import com.dhk.view.dialog.AdditionalHotKeysDialog;

/**
 * Controls the Additional Hot Keys button and the dialog it shows, which holds the DPI scale hot keys of the selected
 * display.
 *
 * @author Jonathan R. Miller
 */
public class AdditionalHotKeysButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private DhkView view;
    private DhkController controller;
    private SettingsManager settingsMgr;
    private HotKeysController hotKeysController;

    /**
     * Constructor for the {@link AdditionalHotKeysButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param controller
     *            - The controller for the application, which rebuilds the dialog after a re-initialization
     * @param settingsMgr
     *            - The settings manager for the application
     * @param hotKeysController
     *            - The controller for hot key management
     */
    public AdditionalHotKeysButtonController(DhkModel model, DhkView view, DhkController controller,
            SettingsManager settingsMgr, HotKeysController hotKeysController) {
        this.model = model;
        this.view = view;
        this.controller = controller;
        this.settingsMgr = settingsMgr;
        this.hotKeysController = hotKeysController;
    }

    @Override
    public void initController() {
    }

    @Override
    public void initListeners() {
        view.getAdditionalHotKeysButton().addActionListener(_ -> showAdditionalHotKeysDialog(null));

        initStateChangeListeners(view.getAdditionalHotKeysButton(), view.getDefaultFocusComponent());
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Shows an "Additional Hot Keys" dialog for the selected display with its hot keys wired, so each one is recorded
     * or cleared and saved from its row.
     *
     * @param onCloseAction
     *            - The action to run when the dialog closes (not required)
     */
    public void showAdditionalHotKeysDialog(Runnable onCloseAction) {
        AdditionalHotKeysDialog dialog = new AdditionalHotKeysDialog(model, view);

        for (DisplayAction action : DisplayAction.values()) {
            dialog.getActionHotKeyRow(action).getChangeHotKeyButton()
                    .addActionListener(_ -> hotKeysController.onChangeActionHotKeyButtonClicked(dialog, action));
        }

        ClearActionHotKeyButtonController clearActionHotKeyButtonController = new ClearActionHotKeyButtonController(
                model, settingsMgr, hotKeysController, dialog);
        clearActionHotKeyButtonController.initController();
        clearActionHotKeyButtonController.initListeners();

        // A re-initialization rebuilds the dialog in its window through the controller that replaced this one
        Runnable reopenAction = () -> controller.showAdditionalHotKeysDialog(onCloseAction);

        dialog.showAdditionalHotKeysDialog(onCloseAction, reopenAction);
    }

}
