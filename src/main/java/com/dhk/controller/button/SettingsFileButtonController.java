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

import java.awt.Window;
import java.nio.file.Path;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import com.dhk.controller.DhkController;
import com.dhk.controller.IController;
import com.dhk.localization.Localizer;
import com.dhk.model.DhkModel;
import com.dhk.settings.SettingsManager;
import com.dhk.view.dialog.ConfirmationDialog;
import com.dhk.view.dialog.GlobalSettingsDialog;
import com.dhk.view.dialog.NoticeDialog;
import com.dhk.view.dialog.SettingsFileChooser;

/**
 * Controls the Import Settings and Export Settings buttons of a global settings dialog, which replace the settings with
 * those of a chosen file or write them to one.
 *
 * @author Jonathan R. Miller
 */
public class SettingsFileButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private DhkController controller;
    private SettingsManager settingsMgr;
    private GlobalSettingsDialog globalSettingsDialog;

    /**
     * Constructor for the {@link SettingsFileButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param controller
     *            - The controller for the application, which rebuilds it with the imported settings
     * @param settingsMgr
     *            - The settings manager for the application
     * @param globalSettingsDialog
     *            - The global settings dialog showing the buttons to control
     */
    public SettingsFileButtonController(DhkModel model, DhkController controller, SettingsManager settingsMgr,
            GlobalSettingsDialog globalSettingsDialog) {
        this.model = model;
        this.controller = controller;
        this.settingsMgr = settingsMgr;
        this.globalSettingsDialog = globalSettingsDialog;
    }

    @Override
    public void initController() {
        updateButtonAvailability();
    }

    @Override
    public void initListeners() {
        controller.setStartupWriteListener(this::updateButtonAvailability);

        globalSettingsDialog.getImportSettingsButton().addActionListener(_ -> onImportSettingsButtonClicked());

        initStateChangeListeners(globalSettingsDialog.getImportSettingsButton(),
                globalSettingsDialog.getDefaultFocusComponent());

        globalSettingsDialog.getExportSettingsButton().addActionListener(_ -> onExportSettingsButtonClicked());

        initStateChangeListeners(globalSettingsDialog.getExportSettingsButton(),
                globalSettingsDialog.getDefaultFocusComponent());
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Allows importing and exporting settings only while no "run on startup" write is running, since the write saves
     * its result when it ends.
     */
    private void updateButtonAvailability() {
        globalSettingsDialog.setSettingsFileButtonsAvailable(!controller.isStartupWriteRunning());
    }

    /**
     * Lets the user choose a settings file and imports it once confirmed, and reports when it could not be imported.
     */
    private void onImportSettingsButtonClicked() {
        // A re-initialization while a dialog is open replaces the content of this window but keeps the window
        Window settingsWindow = SwingUtilities.getWindowAncestor(globalSettingsDialog.getImportSettingsButton());
        Path importPath = new SettingsFileChooser(settingsWindow).chooseImportPath();

        if (importPath != null) {
            int answer = new ConfirmationDialog(settingsWindow, Localizer.getText("importSettings.title"),
                    Localizer.getText("importSettings.message")).showConfirmationDialog();

            if (answer == JOptionPane.YES_OPTION) {
                // A hot key or display change can start a write while the file dialog is open
                if (!controller.isStartupWriteRunning() && settingsMgr.importSettings(importPath)) {
                    showImportedSettings();
                } else {
                    new NoticeDialog(settingsWindow, Localizer.getText("settings.import"),
                            Localizer.getText("settings.importFailed")).showNoticeDialog();
                }
            }
        }

        globalSettingsDialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Rebuilds the application with the imported settings, which rebuilds the global settings dialog as well.
     */
    private void showImportedSettings() {
        // The language change sets up the model's theme, so the imported theme and language are applied together
        if (model.isDarkMode() != settingsMgr.getIniDarkMode()) {
            model.toggleDarkMode();
        }

        controller.changeLanguage(settingsMgr.getIniLanguage());
    }

    /**
     * Lets the user choose a file and exports the settings to it, and reports when they could not be exported.
     */
    private void onExportSettingsButtonClicked() {
        Window settingsWindow = SwingUtilities.getWindowAncestor(globalSettingsDialog.getExportSettingsButton());
        Path exportPath = new SettingsFileChooser(settingsWindow).chooseExportPath();

        // A hot key or display change can start a write while the file dialog is open
        if (exportPath != null && (controller.isStartupWriteRunning() || !settingsMgr.exportSettings(exportPath))) {
            new NoticeDialog(settingsWindow, Localizer.getText("settings.export"),
                    Localizer.getText("settings.exportFailed")).showNoticeDialog();
        }

        globalSettingsDialog.getDefaultFocusComponent().requestFocusInWindow();
    }

}
