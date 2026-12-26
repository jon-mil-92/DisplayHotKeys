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
package com.dhk.controller.button;

import java.awt.Window;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import com.dhk.controller.DhkController;
import com.dhk.controller.HotKeysController;
import com.dhk.controller.IController;
import com.dhk.localization.Language;
import com.dhk.localization.Localizer;
import com.dhk.model.DhkModel;
import com.dhk.model.DisplayAction;
import com.dhk.settings.SettingsManager;
import com.dhk.startup.RunOnStartupManager;
import com.dhk.view.DhkView;
import com.dhk.view.component.HotKeyRow;
import com.dhk.view.dialog.ConfirmationDialog;
import com.dhk.view.dialog.GlobalSettingsDialog;
import com.dhk.view.dialog.RunOnStartupNoticeDialog;

/**
 * Controls the Global Settings button and the dialog it shows, which holds settings that affect all displays. Each
 * setting is applied and saved as it changes, and the saved run on startup state is put in place whenever this
 * controller initializes.
 *
 * @author Jonathan R. Miller
 */
public class GlobalSettingsButtonController extends AbstractButtonController implements IController {

    private DhkModel model;
    private DhkView view;
    private DhkController controller;
    private SettingsManager settingsMgr;
    private HotKeysController hotKeysController;
    private RunOnStartupManager runOnStartupManager;
    private GlobalSettingsDialog globalSettingsDialog;
    private boolean applyingRunOnStartup;
    private boolean runOnStartupRequestPending;

    /**
     * Constructor for the {@link GlobalSettingsButtonController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param controller
     *            - The controller for the application, which rebuilds it in a newly selected language and rebuilds the
     *            dialog with it
     * @param settingsMgr
     *            - The settings manager for the application
     * @param hotKeysController
     *            - The controller for hot key management
     */
    public GlobalSettingsButtonController(DhkModel model, DhkView view, DhkController controller,
            SettingsManager settingsMgr, HotKeysController hotKeysController) {
        this.model = model;
        this.view = view;
        this.controller = controller;
        this.settingsMgr = settingsMgr;
        this.hotKeysController = hotKeysController;
    }

    @Override
    public void initController() {
        runOnStartupManager = new RunOnStartupManager();

        applySavedRunOnStartup();
    }

    @Override
    public void initListeners() {
        view.getGlobalSettingsButton().addActionListener(_ -> showGlobalSettingsDialog(null));

        initStateChangeListeners(view.getGlobalSettingsButton(), view.getDefaultFocusComponent());
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Shows a "Global Settings" dialog with its settings wired, so each one is applied and saved as it changes.
     *
     * @param onCloseAction
     *            - The action to run when the dialog closes (not required)
     */
    public void showGlobalSettingsDialog(Runnable onCloseAction) {
        GlobalSettingsDialog dialog = new GlobalSettingsDialog(model, view);
        globalSettingsDialog = dialog;

        SettingsFileButtonController settingsFileButtonController = new SettingsFileButtonController(model, controller,
                settingsMgr, dialog);
        settingsFileButtonController.initController();
        settingsFileButtonController.initListeners();

        dialog.getRunOnStartupSwitch().addActionListener(_ -> runOnStartupSwitchAction(dialog));
        dialog.getMinimizeToTraySwitch().addActionListener(_ -> minimizeToTraySwitchAction(dialog));
        dialog.getCloseToTraySwitch().addActionListener(_ -> closeToTraySwitchAction(dialog));
        dialog.getAutoShowInfoOverlaySwitch().addActionListener(_ -> autoShowInfoOverlaySwitchAction(dialog));

        // A click selects the language before the drop-down closes, so the confirmation waits until it has closed
        dialog.getLanguageComboBox()
                .addActionListener(_ -> SwingUtilities.invokeLater(() -> languageComboBoxAction(dialog)));
        dialog.getInfoOverlayPositionComboBox().addActionListener(_ -> infoOverlayPositionComboBoxAction(dialog));
        dialog.getInfoOverlayScaleSlider().addChangeListener(_ -> infoOverlayScaleSliderAction(dialog));
        dialog.getInfoOverlayOpacitySlider().addChangeListener(_ -> infoOverlayOpacitySliderAction(dialog));
        dialog.getInfoOverlayDurationSlider().addChangeListener(_ -> infoOverlayDurationSliderAction(dialog));

        HotKeyRow displayInfoHotKeyRow = dialog.getDisplayInfoHotKeyRow();

        displayInfoHotKeyRow.getChangeHotKeyButton()
                .addActionListener(_ -> hotKeysController.displayInfoHotKeyChangeEvent(dialog));
        displayInfoHotKeyRow.getClearHotKeyButton()
                .addActionListener(_ -> hotKeysController.clearDisplayInfoHotKey(dialog));

        initStateChangeListeners(displayInfoHotKeyRow.getClearHotKeyButton(), dialog.getDefaultFocusComponent());

        for (DisplayAction action : DisplayAction.values()) {
            HotKeyRow actionHotKeyRow = dialog.getActionHotKeyRow(action);

            actionHotKeyRow.getChangeHotKeyButton()
                    .addActionListener(_ -> hotKeysController.globalActionHotKeyChangeEvent(dialog, action));
            actionHotKeyRow.getClearHotKeyButton()
                    .addActionListener(_ -> hotKeysController.clearGlobalActionHotKey(dialog, action));

            initStateChangeListeners(actionHotKeyRow.getClearHotKeyButton(), dialog.getDefaultFocusComponent());
        }

        dialog.getSyncHdrButton().addActionListener(_ -> syncHdrButtonAction(dialog));

        initStateChangeListeners(dialog.getSyncHdrButton(), dialog.getDefaultFocusComponent());

        dialog.getLinkDpiScalesButton().addActionListener(_ -> linkDpiScalesButtonAction(dialog));

        initStateChangeListeners(dialog.getLinkDpiScalesButton(), dialog.getDefaultFocusComponent());

        // A re-initialization rebuilds the dialog in its window through the controller that replaced this one
        Runnable reopenAction = () -> controller.showGlobalSettingsDialog(onCloseAction);

        dialog.showGlobalSettingsDialog(onCloseAction, reopenAction);
    }

    /**
     * Asks the user to confirm the selected language, then saves it and rebuilds the application in it, which rebuilds
     * the dialog in the new language. A declined change puts the previous language back in the combo box.
     *
     * @param dialog
     *            - The global settings dialog showing the Language combo box
     */
    private void languageComboBoxAction(GlobalSettingsDialog dialog) {
        Language language = (Language) dialog.getLanguageComboBox().getSelectedItem();

        // Putting the previous language back fires this action again, which then finds nothing to change
        if (language == null || language == Localizer.getLanguage()) {
            return;
        }

        String confirmationMessage = Localizer.format("language.message", language);

        // The confirmation centers on the component it is given, so it gets the whole dialog rather than the combo box
        Window settingsWindow = SwingUtilities.getWindowAncestor(dialog.getLanguageComboBox());
        int answer = new ConfirmationDialog(settingsWindow, Localizer.getText("language.title"), confirmationMessage)
                .showConfirmationDialog();

        if (answer != JOptionPane.YES_OPTION) {
            dialog.getLanguageComboBox().setSelectedItem(Localizer.getLanguage());
            dialog.getDefaultFocusComponent().requestFocusInWindow();

            return;
        }

        settingsMgr.saveIniLanguage(language);

        controller.changeLanguage(language);
    }

    /**
     * Saves the toggled "run on startup" state and writes it, holding the write while an earlier one is still in flight
     * so only the state switched to last is written.
     *
     * @param dialog
     *            - The global settings dialog showing the Run on Startup switch
     */
    private void runOnStartupSwitchAction(GlobalSettingsDialog dialog) {
        boolean runOnStartup = dialog.getRunOnStartupSwitch().isSelected();

        model.setRunOnStartup(runOnStartup);
        dialog.getDefaultFocusComponent().requestFocusInWindow();

        /*
         * A toggle landing mid-write is held rather than written beside the one in flight, since the two spawn
         * processes that would race to leave the startup state whichever finished last. Only the state switched to last
         * is written, so toggles collapse into one follow-up write no matter how many arrive
         */
        if (applyingRunOnStartup) {
            runOnStartupRequestPending = true;

            return;
        }

        writeRunOnStartup(runOnStartup);
    }

    /**
     * Saves whether minimizing the window hides the application in the system tray, and updates the Close to Tray
     * switch, which only applies while it is on.
     *
     * @param dialog
     *            - The global settings dialog showing the Minimize to Tray switch
     */
    private void minimizeToTraySwitchAction(GlobalSettingsDialog dialog) {
        boolean minimizeToTray = dialog.getMinimizeToTraySwitch().isSelected();

        model.setMinimizeToTray(minimizeToTray);
        settingsMgr.saveIniMinimizeToTray(minimizeToTray);
        dialog.updateCloseToTrayAvailability();

        dialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Saves whether closing the window hides the application in the system tray instead of exiting, which takes effect
     * at the next close.
     *
     * @param dialog
     *            - The global settings dialog showing the Close to Tray switch
     */
    private void closeToTraySwitchAction(GlobalSettingsDialog dialog) {
        boolean closeToTray = dialog.getCloseToTraySwitch().isSelected();

        model.setCloseToTray(closeToTray);
        settingsMgr.saveIniCloseToTray(closeToTray);

        dialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Saves whether the info overlay is shown automatically, which takes effect at the next slot apply or display
     * change.
     *
     * @param dialog
     *            - The global settings dialog showing the Auto Show Info Overlay switch
     */
    private void autoShowInfoOverlaySwitchAction(GlobalSettingsDialog dialog) {
        boolean autoShowInfoOverlay = dialog.getAutoShowInfoOverlaySwitch().isSelected();

        model.setAutoShowInfoOverlay(autoShowInfoOverlay);
        settingsMgr.saveIniAutoShowInfoOverlay(autoShowInfoOverlay);

        dialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Saves where the info overlay sits on each display, and shows the overlay there as a preview of the position.
     *
     * @param dialog
     *            - The global settings dialog showing the Info Overlay Position combo box
     */
    private void infoOverlayPositionComboBoxAction(GlobalSettingsDialog dialog) {
        int infoOverlayPosition = dialog.getInfoOverlayPositionComboBox().getSelectedIndex();

        model.setInfoOverlayPosition(infoOverlayPosition);
        settingsMgr.saveIniInfoOverlayPosition(infoOverlayPosition);
        controller.showDisplayInfoOverlay();

        dialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Previews the info overlay at the selected scale, and saves the scale once the slider settles so a drag writes the
     * settings file only once. The slider keeps the focus, so its arrow keys keep adjusting the scale.
     *
     * @param dialog
     *            - The global settings dialog showing the Info Overlay Scale slider
     */
    private void infoOverlayScaleSliderAction(GlobalSettingsDialog dialog) {
        int infoOverlayScale = dialog.getInfoOverlayScale();

        model.setInfoOverlayScale(infoOverlayScale);
        controller.showDisplayInfoOverlay();

        if (!dialog.getInfoOverlayScaleSlider().getValueIsAdjusting()) {
            settingsMgr.saveIniInfoOverlayScale(infoOverlayScale);
        }
    }

    /**
     * Previews the info overlay at the selected opacity, and saves the opacity once the slider settles so a drag writes
     * the settings file only once. The slider keeps the focus, so its arrow keys keep adjusting the opacity.
     *
     * @param dialog
     *            - The global settings dialog showing the Info Overlay Opacity slider
     */
    private void infoOverlayOpacitySliderAction(GlobalSettingsDialog dialog) {
        int infoOverlayOpacity = dialog.getInfoOverlayOpacity();

        model.setInfoOverlayOpacity(infoOverlayOpacity);
        controller.showDisplayInfoOverlay();

        if (!dialog.getInfoOverlayOpacitySlider().getValueIsAdjusting()) {
            settingsMgr.saveIniInfoOverlayOpacity(infoOverlayOpacity);
        }
    }

    /**
     * Previews the info overlay for the selected duration, and saves the duration once the slider settles so a drag
     * writes the settings file only once. Each preview restarts the overlay's timer, so it stays for the new duration.
     *
     * @param dialog
     *            - The global settings dialog showing the Info Overlay Duration slider
     */
    private void infoOverlayDurationSliderAction(GlobalSettingsDialog dialog) {
        int infoOverlayDuration = dialog.getInfoOverlayDurationSlider().getValue();

        model.setInfoOverlayDuration(infoOverlayDuration);
        controller.showDisplayInfoOverlay();

        if (!dialog.getInfoOverlayDurationSlider().getValueIsAdjusting()) {
            settingsMgr.saveIniInfoOverlayDuration(infoOverlayDuration);
        }
    }

    /**
     * Toggles whether the global Toggle HDR hot key turns HDR on or off for every display together and saves the new
     * state, which takes effect at the next press.
     *
     * @param dialog
     *            - The global settings dialog showing the Sync HDR button
     */
    private void syncHdrButtonAction(GlobalSettingsDialog dialog) {
        model.setSyncHdr(!model.isSyncHdr());
        dialog.getSyncHdrButton().setOn(model.isSyncHdr());
        settingsMgr.saveIniSyncHdr(model.isSyncHdr());

        dialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Toggles whether the global DPI scale hot keys move every display together and saves the new state, which takes
     * effect at the next press.
     *
     * @param dialog
     *            - The global settings dialog showing the Link DPI Scales button
     */
    private void linkDpiScalesButtonAction(GlobalSettingsDialog dialog) {
        model.setLinkDpiScales(!model.isLinkDpiScales());
        dialog.getLinkDpiScalesButton().setOn(model.isLinkDpiScales());
        settingsMgr.saveIniLinkDpiScales(model.isLinkDpiScales());

        dialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Applies the saved "run on startup" state and shows what came of it, since the switch is built from the saved
     * state while only the apply can tell whether anything is left carrying it.
     */
    private void applySavedRunOnStartup() {
        boolean savedRunOnStartup = settingsMgr.getIniRunOnStartup();

        setApplyingRunOnStartup(true);

        // Registering the task costs seconds, so it stays off the startup path where nothing waits on it
        Thread savedStateApplier = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean startsOnLogon = runOnStartupManager.applySavedRunOnStartup(savedRunOnStartup);

                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        finishApplySavedRunOnStartup(savedRunOnStartup, startsOnLogon);
                    }
                });
            }
        });

        savedStateApplier.setDaemon(true);
        savedStateApplier.start();
    }

    /**
     * Shows what will really start the application upon login, correcting the switch when the saved state could not be
     * put in place. A switch toggled while the apply ran asked for a state of its own, which supersedes this one.
     *
     * @param savedRunOnStartup
     *            - The saved state the apply was given
     * @param startsOnLogon
     *            - Whether the application will start upon login
     */
    private void finishApplySavedRunOnStartup(boolean savedRunOnStartup, boolean startsOnLogon) {
        setApplyingRunOnStartup(false);

        if (runOnStartupRequestPending) {
            runOnStartupRequestPending = false;

            writeRunOnStartup(model.isRunOnStartup());

            return;
        }

        if (startsOnLogon == savedRunOnStartup) {
            return;
        }

        // The saved state could not be put in place, so show and store the one the account was left with
        showRunOnStartup(startsOnLogon);
        settingsMgr.saveIniRunOnStartup(startsOnLogon);

        new RunOnStartupNoticeDialog(view.getFrame()).showChangedNotice(startsOnLogon);
    }

    /**
     * Writes the given "run on startup" state off the event dispatch thread, since the processes it spawns would
     * otherwise freeze the window.
     *
     * @param runOnStartup
     *            - The state to write
     */
    private void writeRunOnStartup(boolean runOnStartup) {
        setApplyingRunOnStartup(true);

        Thread runOnStartupWriter = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean applied = applyRunOnStartup(runOnStartup);

                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        finishRunOnStartupSwitchAction(runOnStartup, applied);
                    }
                });
            }
        });

        // Closing the application mid-write must not be held up by the processes this spawns
        runOnStartupWriter.setDaemon(true);
        runOnStartupWriter.start();
    }

    /**
     * Saves the applied "run on startup" state, or puts the switch back and reports that it could not be applied.
     *
     * @param runOnStartup
     *            - The state the user asked for
     * @param applied
     *            - Whether that state was applied
     */
    private void finishRunOnStartupSwitchAction(boolean runOnStartup, boolean applied) {
        setApplyingRunOnStartup(false);

        /*
         * Toggles that landed during the write asked for a newer state than this one, so its outcome is theirs to
         * settle. Reporting it here would undo the state they show and report a state the user has already moved off
         */
        if (runOnStartupRequestPending) {
            runOnStartupRequestPending = false;

            writeRunOnStartup(model.isRunOnStartup());

            return;
        }

        // Only the write can tell whether the shown state is real, so undo it here when it turned out not to be
        if (!applied) {
            showRunOnStartup(!runOnStartup);

            // The saved value follows the switch, so store the state left in place rather than the one asked for
            settingsMgr.saveIniRunOnStartup(!runOnStartup);

            new RunOnStartupNoticeDialog(getNoticeOwner()).showFailedNotice(runOnStartup);

            return;
        }

        settingsMgr.saveIniRunOnStartup(runOnStartup);
    }

    /**
     * Sets whether a "run on startup" write of this controller is running, and reports it to the main controller.
     *
     * @param applyingRunOnStartup
     *            - Whether a write is running
     */
    private void setApplyingRunOnStartup(boolean applyingRunOnStartup) {
        this.applyingRunOnStartup = applyingRunOnStartup;

        controller.setStartupWriteRunning(applyingRunOnStartup);
    }

    /**
     * Shows the given "run on startup" state in the model and on the Run on Startup switch of the latest dialog.
     *
     * @param runOnStartup
     *            - The state to show
     */
    private void showRunOnStartup(boolean runOnStartup) {
        model.setRunOnStartup(runOnStartup);

        if (globalSettingsDialog != null) {
            globalSettingsDialog.getRunOnStartupSwitch().setSelected(runOnStartup);
        }
    }

    /**
     * Gets the window a notice about a switch in the latest dialog centers on, which is that dialog while it is still
     * open, as for the language confirmation, and the main frame once it has closed.
     *
     * @return The window to center the notice on
     */
    private Window getNoticeOwner() {
        Window settingsWindow = (globalSettingsDialog != null)
                ? SwingUtilities.getWindowAncestor(globalSettingsDialog.getRunOnStartupSwitch())
                : null;

        return (settingsWindow != null && settingsWindow.isShowing()) ? settingsWindow : view.getFrame();
    }

    /**
     * Applies the wanted "run on startup" state through the startup manager.
     *
     * @param runOnStartup
     *            - Whether the application should start upon login
     *
     * @return True if the wanted state was applied, false if it could not be
     */
    private boolean applyRunOnStartup(boolean runOnStartup) {
        if (runOnStartup) {
            return runOnStartupManager.addToStartup();
        }

        return runOnStartupManager.removeFromStartup();
    }

}
