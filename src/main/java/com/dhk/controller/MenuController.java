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

import java.util.ArrayList;
import java.util.List;

import com.dhk.controller.button.AboutButtonController;
import com.dhk.controller.button.AdditionalHotKeysButtonController;
import com.dhk.controller.button.GlobalSettingsButtonController;
import com.dhk.controller.button.ThemeButtonController;
import com.dhk.main.UpdateChecker;
import com.dhk.model.DhkModel;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;

/**
 * Adds menu button controllers to the menu controller. Each menu button controller is created, and their listeners are
 * initialized through this menu controller.
 *
 * @author Jonathan R. Miller
 */
public class MenuController implements IController {

    private DhkModel model;
    private DhkView view;
    private DhkController controller;
    private SettingsManager settingsMgr;
    private HotKeysController hotKeysController;
    private UpdateChecker updateChecker;
    private AdditionalHotKeysButtonController additionalHotKeysButtonController;
    private GlobalSettingsButtonController globalSettingsButtonController;
    private AboutButtonController aboutButtonController;
    private List<IController> menuButtonControllers;

    /**
     * Constructor for the {@link MenuController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param controller
     *            - The controller for the application
     * @param settingsMgr
     *            - The settings manager for the application
     * @param hotKeysController
     *            - The controller for hot key management
     * @param updateChecker
     *            - The checker that decides when the latest version is queried
     */
    public MenuController(DhkModel model, DhkView view, DhkController controller, SettingsManager settingsMgr,
            HotKeysController hotKeysController, UpdateChecker updateChecker) {
        this.model = model;
        this.view = view;
        this.controller = controller;
        this.settingsMgr = settingsMgr;
        this.hotKeysController = hotKeysController;
        this.updateChecker = updateChecker;
    }

    @Override
    public void initController() {
        additionalHotKeysButtonController = new AdditionalHotKeysButtonController(model, view, controller, settingsMgr,
                hotKeysController);
        globalSettingsButtonController = new GlobalSettingsButtonController(model, view, controller, settingsMgr,
                hotKeysController, updateChecker);
        aboutButtonController = new AboutButtonController(view, updateChecker);

        menuButtonControllers = new ArrayList<>();
        menuButtonControllers.add(additionalHotKeysButtonController);
        menuButtonControllers.add(globalSettingsButtonController);
        menuButtonControllers.add(aboutButtonController);
        menuButtonControllers.add(new ThemeButtonController(model, view, settingsMgr));

        for (IController menuButtonController : menuButtonControllers) {
            menuButtonController.initController();
        }
    }

    @Override
    public void initListeners() {
        for (IController menuButtonController : menuButtonControllers) {
            menuButtonController.initListeners();
        }
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Gets the controller of the Additional Hot Keys button, which also rebuilds the dialog after a re-initialization.
     *
     * @return The Additional Hot Keys button controller
     */
    public AdditionalHotKeysButtonController getAdditionalHotKeysButtonController() {
        return additionalHotKeysButtonController;
    }

    /**
     * Gets the controller of the Global Settings button, which also shows the dialog for the tray.
     *
     * @return The Global Settings button controller
     */
    public GlobalSettingsButtonController getGlobalSettingsButtonController() {
        return globalSettingsButtonController;
    }

    /**
     * Gets the controller of the About button, which also shows the dialog for the tray.
     *
     * @return The About button controller
     */
    public AboutButtonController getAboutButtonController() {
        return aboutButtonController;
    }

}
