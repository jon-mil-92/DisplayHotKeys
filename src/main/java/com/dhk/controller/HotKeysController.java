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

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.dhk.display.DisplayConfig;
import com.dhk.display.DisplaySettingsRequest;
import com.dhk.display.SetDisplay;
import com.dhk.input.HotKeyDispatcher;
import com.dhk.input.KeyText;
import com.dhk.input.NativeKeyEvent;
import com.dhk.localization.Localizer;
import com.dhk.main.AppRefresher;
import com.dhk.model.ActiveDisplaySettings;
import com.dhk.model.DhkModel;
import com.dhk.model.DisplayAction;
import com.dhk.model.DisplayMode;
import com.dhk.model.HdrState;
import com.dhk.model.HotKey;
import com.dhk.model.Key;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;
import com.dhk.view.button.Button;
import com.dhk.view.component.HotKeyRow;
import com.dhk.view.dialog.AdditionalHotKeysDialog;
import com.dhk.view.dialog.GlobalSettingsDialog;
import com.dhk.view.dialog.OverlayDialog;
import com.dhk.window.WindowUtil;

/**
 * Controls the hot keys for the application. Listeners are added to the Change Hot Key buttons to enable the
 * functionality of changing hot keys. This class is also responsible for triggering hot key events once a hot key press
 * is detected, which applies a slot's display settings, steps a display's DPI scale, or shows the applied settings of
 * every display.
 *
 * @author Jonathan R. Miller
 */
public class HotKeysController implements IController {

    private DhkView view;
    private DhkModel model;
    private DhkController controller;
    private SettingsManager settingsMgr;
    private DisplayConfig displayConfig;
    private SetDisplay setDisplay;
    private HotKey hotKeyBackup;
    private RecordingTarget recordingTarget;
    private Timer idleTimer;
    private Timer releaseMessageTimer;
    private AppRefresher appRefresher;
    private int currentKeyCount;
    private int maxNumOfSlots;
    private boolean showReleaseMessage;
    private boolean anyHotKeySubset;
    private volatile boolean anyHotKeyChanging;
    private volatile Set<Integer> activeKeyCodes;
    private HotKeyDispatcher hotKeyDispatcher;

    /**
     * Message key of the Change Hot Key button's text while no hot key is being recorded.
     */
    private static final String CHANGE_HOT_KEY_KEY = "hotKey.change";

    /**
     * Message key of the button text prompting the user to press the keys of the new hot key.
     */
    private static final String PRESS_HOT_KEY_KEY = "hotKey.press";

    /**
     * Message key of the button text prompting the user to release the pressed keys to set the hot key.
     */
    private static final String RELEASE_TO_SET_KEY = "hotKey.release";

    /**
     * Message key of the button text shown when the pressed keys are a subset of another hot key, or the reverse.
     */
    private static final String SUBSET_FORBIDDEN_KEY = "hotKey.subsetForbidden";

    /**
     * Message key of the button text confirming that the new hot key was set.
     */
    private static final String HOT_KEY_SET_KEY = "hotKey.set";

    /**
     * Message key of the button text reporting that the hot key was left unchanged.
     */
    private static final String HOT_KEY_NOT_SET_KEY = "hotKey.notChanged";

    /**
     * Time without key input after which hot key recording is abandoned.
     */
    private static final int IDLE_INPUT_TIMEOUT_MS = 2500;

    /**
     * Time the result of a hot key change stays on the button before it reverts.
     */
    private static final int RELEASE_MESSAGE_TIMEOUT_MS = 1500;

    /**
     * Most keys a single hot key can combine.
     */
    private static final int MAX_KEY_COUNT = 3;

    /**
     * Key under which the presses of the global action hot keys, which act on every display, are collected next to the
     * presses of each display's own action hot keys.
     */
    private static final int ALL_DISPLAYS = -1;

    /**
     * Constructor for the {@link HotKeysController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param controller
     *            - The controller for the application
     * @param settingsMgr
     *            - The settings manager for the application
     * @param hotKeyDispatcher
     *            - The dispatcher that hands on key events and tracks held keys across re-initializations
     */
    public HotKeysController(DhkModel model, DhkView view, DhkController controller, SettingsManager settingsMgr,
            HotKeyDispatcher hotKeyDispatcher) {
        this.model = model;
        this.view = view;
        this.controller = controller;
        this.settingsMgr = settingsMgr;
        this.hotKeyDispatcher = hotKeyDispatcher;
    }

    @Override
    public void initController() {
        currentKeyCount = 0;
        maxNumOfSlots = settingsMgr.getMaxNumOfSlots();
        setDisplay = new SetDisplay();
        showReleaseMessage = false;
        anyHotKeySubset = false;
        anyHotKeyChanging = false;
        rebuildActiveKeyCodes();
        seedHeldKeyStates();
        displayConfig = settingsMgr.getDisplayConfig();
        appRefresher = new AppRefresher(model, view, controller, settingsMgr);
    }

    @Override
    public void initListeners() {
        for (int i = 0; i < model.getNumOfConnectedDisplays(); i++) {
            int displayIndex = i;

            // Set the action listener for each Change Hot Key button in the view
            for (int j = 0; j < maxNumOfSlots; j++) {
                int slotIndex = j;

                view.getSlot(displayIndex, slotIndex).getChangeHotKeyButton()
                        .addActionListener(_ -> slotHotKeyChangeEvent(displayIndex, slotIndex));
            }
        }
    }

    @Override
    public void cleanUp() {
        // Stop and null any timers to prevent leaked Swing Timer threads/listeners
        if (idleTimer != null) {
            idleTimer.stop();
            idleTimer = null;
        }

        if (releaseMessageTimer != null) {
            releaseMessageTimer.stop();
            releaseMessageTimer = null;
        }

        // A recording cut short by a refresh is discarded, since the refreshed model reloads the saved hot keys
        recordingTarget = null;
        anyHotKeyChanging = false;

        // The frame survives the refresh, so it leaves any slot recording or release message it was disabled for
        view.getFrame().setEnabled(true);
    }

    /**
     * Handles a key press the hot key dispatcher hands on, applying every active slot and action whose hot key it
     * completes and recording it into a hot key being changed. Runs on the EDT, in the order the keys were pressed.
     *
     * @param keyEvent
     *            - The key press to handle
     */
    public void hotKeyPressed(NativeKeyEvent keyEvent) {
        Map<Integer, Integer> displayToSlotMap = new HashMap<>();
        Set<Integer> hdrToggleDisplays = new HashSet<>();
        Map<Integer, Integer> displayToDpiStepMap = new HashMap<>();

        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                // Every slot's keys follow the press, but only an active slot applies
                if (completesPress(keyEvent, model.getSlot(displayIndex, slotIndex).getHotKey())
                        && slotIndex < model.getNumOfSlotsForDisplay(displayIndex)) {
                    /*
                     * Defer applying settings until after we finish scanning all slots to ensure multiple displays
                     * using the same hot key are all applied
                     */
                    displayToSlotMap.put(displayIndex, slotIndex);
                }
            }

            for (DisplayAction action : DisplayAction.values()) {
                if (completesPress(keyEvent, model.getActionHotKey(displayIndex, action))) {
                    collectActionPress(action, displayIndex, hdrToggleDisplays, displayToDpiStepMap);
                }
            }
        }

        for (DisplayAction action : DisplayAction.values()) {
            if (completesPress(keyEvent, model.getGlobalActionHotKey(action))) {
                collectActionPress(action, ALL_DISPLAYS, hdrToggleDisplays, displayToDpiStepMap);
            }
        }

        HotKey displayInfoHotKey = model.getDisplayInfoHotKey();

        setPressedKeys(keyEvent, displayInfoHotKey.getKeys());
        updateHotKeyState(displayInfoHotKey);

        if (!showReleaseMessage && recordingTarget != null) {
            buildHotKey(keyEvent);

            if (anyHotKeyConflict()) {
                // Notify the user that hot keys cannot be a subset of another hot key
                recordingTarget.getChangeHotKeyButton().setText(Localizer.getText(SUBSET_FORBIDDEN_KEY));

                anyHotKeySubset = true;
            } else {
                // Update the Change Hot Key button text to notify the user to release keys
                recordingTarget.getChangeHotKeyButton().setText(Localizer.getText(RELEASE_TO_SET_KEY));

                anyHotKeySubset = false;
            }
        }

        // Show the applied settings of every display once the Display Info hot key is pressed but not held down
        if (!showReleaseMessage && !anyHotKeyChanging && displayInfoHotKey.isHotKeyPressed()
                && !displayInfoHotKey.isHotKeyHeldDown()) {
            controller.getDisplayInfoOverlayView().show(model);
        }

        if (displayToSlotMap.isEmpty() && hdrToggleDisplays.isEmpty() && displayToDpiStepMap.isEmpty()) {
            return;
        }

        // Dismiss the tray menu and display info panels, since both were placed against the old geometry
        controller.displayConfigurationChanged();

        // Re-initialize the app once every targeted display is updated, since each apply returns once it is in effect
        if (applyDisplaySettings(displayToSlotMap, hdrToggleDisplays, displayToDpiStepMap)) {
            appRefresher.reInitApp();
        }
    }

    /**
     * Collects a press of an action hot key for the given display, or for every display under {@link #ALL_DISPLAYS}, so
     * every action pressed together is applied once all hot keys have been scanned.
     *
     * @param action
     *            - The action of the pressed hot key
     * @param displayIndex
     *            - The index of the display the hot key belongs to, or {@link #ALL_DISPLAYS} for a global hot key
     * @param hdrToggleDisplays
     *            - The indexes of the displays to toggle HDR for
     * @param displayToDpiStepMap
     *            - The number of percentages to move the DPI scale by for each targeted display index
     */
    private void collectActionPress(DisplayAction action, int displayIndex, Set<Integer> hdrToggleDisplays,
            Map<Integer, Integer> displayToDpiStepMap) {
        if (action == DisplayAction.TOGGLE_HDR) {
            hdrToggleDisplays.add(displayIndex);
            return;
        }

        // Both steps can complete on one press, so their step counts add up and a press of both still counts at 0
        displayToDpiStepMap.merge(displayIndex, action.getDpiScaleStepCount(), Integer::sum);
    }

    /**
     * Handles a key release the hot key dispatcher hands on, ending a hot key change once its keys are all released.
     * Runs on the EDT, in the order the keys were released.
     *
     * @param keyEvent
     *            - The key release to handle
     */
    public void hotKeyReleased(NativeKeyEvent keyEvent) {
        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                setReleasedKeys(keyEvent, model.getSlot(displayIndex, slotIndex).getHotKey().getKeys());
                updateHotKeyState(model.getSlot(displayIndex, slotIndex).getHotKey());
            }
        }

        for (HotKey uniqueHotKey : getUniqueHotKeys()) {
            setReleasedKeys(keyEvent, uniqueHotKey.getKeys());
            updateHotKeyState(uniqueHotKey);
        }

        // If the user releases the hot key during the "changing hot key" state
        if (recordingTarget != null && !recordingTarget.getHotKey().isHotKeyPressed()) {
            RecordingTarget releasedTarget = recordingTarget;
            showReleaseMessage = true;

            leaveChangingHotKeyState();
            startReleaseMessageTimer(RELEASE_MESSAGE_TIMEOUT_MS, releasedTarget);
        }
    }

    /**
     * Lightweight check to determine whether the given key code is relevant to any hot key (either already set or
     * currently being changed). This method performs minimal work and avoids allocations so it can be called directly
     * from the global key thread.
     *
     * @param eventKeyCode
     *            - The key code for the key event that we are checking
     *
     * @return Whether the key event can affect a hot key
     */
    public boolean isKeyEventRelevant(int eventKeyCode) {
        // If any hot key is in the process of being changed we must handle all key events
        if (anyHotKeyChanging) {
            return true;
        }

        // Read the published set once, since a rebuild on another thread can swap it in partway through this check
        Set<Integer> keyCodes = activeKeyCodes;

        // Otherwise, use a cached set for O(1) membership checks
        return keyCodes != null && keyCodes.contains(eventKeyCode);
    }

    /**
     * Rebuild the cached set of active key codes from the model. Call this whenever hot keys change.
     */
    public void rebuildActiveKeyCodes() {
        /*
         * The native reporting thread reads this set without locking, so it is rebuilt into a new instance and
         * published in a single assignment. Mutating the live set in place could resize it mid-read and hang that
         * thread
         */
        Set<Integer> rebuiltKeyCodes = new HashSet<>();

        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                List<Key> keys = model.getSlot(displayIndex, slotIndex).getHotKey().getKeys();

                for (int k = 0; k < keys.size(); k++) {
                    rebuiltKeyCodes.add(keys.get(k).getKey());
                }
            }
        }

        for (HotKey uniqueHotKey : getUniqueHotKeys()) {
            List<Key> keys = uniqueHotKey.getKeys();

            for (int k = 0; k < keys.size(); k++) {
                rebuiltKeyCodes.add(keys.get(k).getKey());
            }
        }

        activeKeyCodes = rebuiltKeyCodes;
    }

    /**
     * Restores the key states held as of the key events already handled onto the freshly rebuilt model, so a hot key
     * can match again without releasing every key. A fully held combo is marked held down so it is never re-applied.
     */
    private void seedHeldKeyStates() {
        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                seedHeldKeyState(model.getSlot(displayIndex, slotIndex).getHotKey());
            }
        }

        for (HotKey uniqueHotKey : getUniqueHotKeys()) {
            seedHeldKeyState(uniqueHotKey);
        }
    }

    /**
     * Restores the held key states onto the given hot key, marking a fully held combo as held down so it is not fired
     * again on the next event.
     *
     * @param hotKey
     *            - The hot key to restore the held key states onto
     */
    private void seedHeldKeyState(HotKey hotKey) {
        List<Key> keys = hotKey.getKeys();
        boolean allKeysPressed = !keys.isEmpty();

        for (int keyIndex = 0; keyIndex < keys.size(); keyIndex++) {
            boolean keyHeld = hotKeyDispatcher.isKeyHeld(keys.get(keyIndex).getKey());
            keys.get(keyIndex).setKeyPressed(keyHeld);
            allKeysPressed &= keyHeld;
        }

        hotKey.setHotKeyPressed(allKeysPressed);
        hotKey.setHotKeyHeldDown(allKeysPressed);
    }

    /**
     * Starts recording a new hot key for the specified slot.
     *
     * @param displayIndex
     *            - The index of the display to update the hot key for
     * @param slotIndex
     *            - The index of the slot to change the hot key for
     */
    private void slotHotKeyChangeEvent(int displayIndex, int slotIndex) {
        beginHotKeyChange(new RecordingTarget(displayIndex, slotIndex));
    }

    /**
     * Starts recording a new Display Info hot key from the given global settings dialog, which shows the hot key and
     * holds the controls that are disabled while it is recorded.
     *
     * @param globalSettingsDialog
     *            - The global settings dialog the Display Info hot key is being changed from
     */
    public void displayInfoHotKeyChangeEvent(GlobalSettingsDialog globalSettingsDialog) {
        beginHotKeyChange(new RecordingTarget(globalSettingsDialog));
    }

    /**
     * Clears the Display Info hot key shown in the given global settings dialog, and saves the cleared hot key.
     *
     * @param globalSettingsDialog
     *            - The global settings dialog showing the Display Info hot key
     */
    public void clearDisplayInfoHotKey(GlobalSettingsDialog globalSettingsDialog) {
        clearHotKey(new RecordingTarget(globalSettingsDialog), globalSettingsDialog);
    }

    /**
     * Starts recording a new global action hot key, which acts on every display, from the given global settings dialog,
     * which shows the hot key and holds the controls that are disabled while it is recorded.
     *
     * @param globalSettingsDialog
     *            - The global settings dialog the global action hot key is being changed from
     * @param action
     *            - The action of the hot key to change
     */
    public void globalActionHotKeyChangeEvent(GlobalSettingsDialog globalSettingsDialog, DisplayAction action) {
        beginHotKeyChange(new RecordingTarget(globalSettingsDialog, action));
    }

    /**
     * Clears the global hot key of the given action shown in the given global settings dialog, and saves the cleared
     * hot key.
     *
     * @param globalSettingsDialog
     *            - The global settings dialog showing the global action hot key
     * @param action
     *            - The action of the hot key to clear
     */
    public void clearGlobalActionHotKey(GlobalSettingsDialog globalSettingsDialog, DisplayAction action) {
        clearHotKey(new RecordingTarget(globalSettingsDialog, action), globalSettingsDialog);
    }

    /**
     * Starts recording a new action hot key for the display of the given additional hot keys dialog, which shows the
     * hot key and holds the controls that are disabled while it is recorded.
     *
     * @param additionalHotKeysDialog
     *            - The additional hot keys dialog the display's action hot key is being changed from
     * @param action
     *            - The action of the hot key to change
     */
    public void actionHotKeyChangeEvent(AdditionalHotKeysDialog additionalHotKeysDialog, DisplayAction action) {
        beginHotKeyChange(new RecordingTarget(additionalHotKeysDialog, action));
    }

    /**
     * Clears the hot key of the given action for the display of the given additional hot keys dialog, and saves the
     * cleared hot key.
     *
     * @param additionalHotKeysDialog
     *            - The additional hot keys dialog showing the display's action hot key
     * @param action
     *            - The action of the hot key to clear
     */
    public void clearActionHotKey(AdditionalHotKeysDialog additionalHotKeysDialog, DisplayAction action) {
        clearHotKey(new RecordingTarget(additionalHotKeysDialog, action), additionalHotKeysDialog);
    }

    /**
     * Clears and saves the hot key of the given target, which a dialog row shows, then returns the focus to the dialog
     * so the Clear Hot Key button it disables does not keep it.
     *
     * @param target
     *            - The Display Info or action hot key to clear
     * @param dialog
     *            - The dialog showing the hot key
     */
    private void clearHotKey(RecordingTarget target, OverlayDialog dialog) {
        target.getHotKey().getKeys().clear();
        target.showHotKeyText();
        target.getHotKeyRow().getClearHotKeyButton().setEnabled(false);
        target.saveHotKey();
        rebuildActiveKeyCodes();

        dialog.getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Starts recording a new hot key for the given target, backing up its current hot key so a recording that ends
     * without a usable hot key restores it.
     *
     * @param target
     *            - The slot, action, or Display Info hot key to record a new hot key for
     */
    private void beginHotKeyChange(RecordingTarget target) {
        // Do not allow changing multiple hot keys at the same time
        if (recordingTarget != null || showReleaseMessage) {
            return;
        }

        // Reset the key counter so a new hot key starts fresh, even if a prior change ended without finalizing
        currentKeyCount = 0;
        recordingTarget = target;

        hotKeyBackup = new HotKey(new ArrayList<>());
        hotKeyBackup.getKeys().addAll(target.getHotKey().getKeys());

        target.getHotKey().setKeys(new ArrayList<>());
        target.getChangeHotKeyButton().setText(Localizer.getText(PRESS_HOT_KEY_KEY));
        target.showRecording(true);
        target.disableControls();
        target.getHotKey().setChangingHotKey(true);

        // Every hot key, including the slot hot keys, is suppressed until the recording ends
        anyHotKeyChanging = true;

        startIdleTimer(IDLE_INPUT_TIMEOUT_MS);
    }

    /**
     * Updates the keys and state of the given hot key for a key press, and checks whether the press completes the hot
     * key, so the hot key acts once on the press that completes it rather than again while it is held down.
     *
     * @param keyEvent
     *            - The key press to update the hot key with
     * @param hotKey
     *            - The hot key to update
     *
     * @return Whether the press completes the hot key while no hot key is being recorded
     */
    private boolean completesPress(NativeKeyEvent keyEvent, HotKey hotKey) {
        setPressedKeys(keyEvent, hotKey.getKeys());
        updateHotKeyState(hotKey);

        // Every hot key is suppressed while one is being recorded or its release message shows
        return !showReleaseMessage && !anyHotKeyChanging && hotKey.isHotKeyPressed() && !hotKey.isHotKeyHeldDown();
    }

    /**
     * Sets hot key keys as pressed if the given key event matches a key in the hot key.
     *
     * @param keyEvent
     *            - The key event that occurred
     * @param keys
     *            - The array list of keys for a hot key
     */
    private void setPressedKeys(NativeKeyEvent keyEvent, List<Key> keys) {
        for (int keyIndex = 0; keyIndex < keys.size(); keyIndex++) {
            if (keyEvent.getVirtualKeyCode() == keys.get(keyIndex).getKey()) {
                keys.get(keyIndex).setKeyPressed(true);
            }
        }
    }

    /**
     * Sets hot key keys as not pressed if the given key event matches a key in the hot key.
     *
     * @param keyEvent
     *            - The key event that occurred
     * @param keys
     *            - The array list of keys for a hot key
     */
    private void setReleasedKeys(NativeKeyEvent keyEvent, List<Key> keys) {
        for (int keyIndex = 0; keyIndex < keys.size(); keyIndex++) {
            if (keyEvent.getVirtualKeyCode() == keys.get(keyIndex).getKey()) {
                keys.get(keyIndex).setKeyPressed(false);
            }
        }
    }

    /**
     * Updates the state of the given hot key.
     *
     * @param hotKey
     *            - The hot key for the keys to check
     *
     * @return Whether or not all keys in a hot key are pressed
     */
    private boolean updateHotKeyState(HotKey hotKey) {
        boolean allKeysPressed = true;

        // If the hot key is not set
        if (hotKey.getKeys().isEmpty()) {
            allKeysPressed = false;
        }

        for (int keyIndex = 0; keyIndex < hotKey.getKeys().size(); keyIndex++) {
            allKeysPressed &= hotKey.getKeys().get(keyIndex).isKeyPressed();
        }

        // If the hot key is pressed currently, and it was pressed the last time a key event was fired
        if (allKeysPressed && hotKey.isHotKeyPressed()) {
            hotKey.setHotKeyHeldDown(true);
        }
        // Else, if the hot key is pressed now but not the last time a key event was fired
        else if (allKeysPressed && !hotKey.isHotKeyPressed()) {
            hotKey.setHotKeyPressed(true);
        }
        // Otherwise, if the hot key is not currently pressed or held down
        else {
            hotKey.setHotKeyPressed(false);
            hotKey.setHotKeyHeldDown(false);
        }

        return allKeysPressed;
    }

    /**
     * Adds the pressed key to the hot key being recorded, unless the hot key already holds it or is full.
     *
     * @param keyEvent
     *            - The native key event that was fired
     */
    private void buildHotKey(NativeKeyEvent keyEvent) {
        if (idleTimer != null) {
            idleTimer.stop();
        }

        Key pressedKey;
        int keyCode = keyEvent.getVirtualKeyCode();
        String keyCodeText = KeyText.getKeyCodeText(keyCode);
        HotKey hotKey = recordingTarget.getHotKey();

        if (currentKeyCount < MAX_KEY_COUNT) {
            pressedKey = new Key(keyCode, keyCodeText, true);

            // Only allow unique keys to form the hot key
            if (!hotKey.getKeys().contains(pressedKey)) {
                hotKey.getKeys().add(pressedKey);

                recordingTarget.showHotKeyText();

                // Update cached active key codes, republishing a copy so the reporting thread never reads a live edit
                Set<Integer> updatedKeyCodes = (activeKeyCodes == null)
                        ? new HashSet<>()
                        : new HashSet<>(activeKeyCodes);

                updatedKeyCodes.add(pressedKey.getKey());

                activeKeyCodes = updatedKeyCodes;

                currentKeyCount += 1;
            }
        }
    }

    /**
     * Checks whether the hot key being recorded conflicts with another hot key. A slot's hot key keeps the slot rule,
     * which lets different displays share an identical slot hot key, and also may not overlap any unique hot key. A
     * unique hot key may not overlap any other hot key, so each press does exactly one thing.
     *
     * @return Whether the hot key being recorded conflicts with another hot key
     */
    private boolean anyHotKeyConflict() {
        HotKey recordedHotKey = recordingTarget.getHotKey();
        List<Key> recordedKeys = recordedHotKey.getKeys();
        boolean slotHotKeyConflict = recordingTarget.isSlot() ? anyHotKeySubset() : overlapsAnySlotHotKey(recordedKeys);

        if (slotHotKeyConflict) {
            return true;
        }

        for (HotKey uniqueHotKey : getUniqueHotKeys()) {
            if (uniqueHotKey != recordedHotKey && overlapsHotKey(recordedKeys, uniqueHotKey.getKeys())) {
                return true;
            }
        }

        return false;
    }

    /**
     * Gets every hot key that must be unique, which is each display's action hot keys, the Display Info hot key, and
     * the global action hot keys. None of them may overlap any other hot key.
     *
     * @return The hot keys that must be unique
     */
    private List<HotKey> getUniqueHotKeys() {
        List<HotKey> uniqueHotKeys = new ArrayList<>();

        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            for (DisplayAction action : DisplayAction.values()) {
                uniqueHotKeys.add(model.getActionHotKey(displayIndex, action));
            }
        }

        uniqueHotKeys.add(model.getDisplayInfoHotKey());

        for (DisplayAction action : DisplayAction.values()) {
            uniqueHotKeys.add(model.getGlobalActionHotKey(action));
        }

        return uniqueHotKeys;
    }

    /**
     * Checks whether the given keys overlap the hot key of any slot of any display, active or not.
     *
     * @param keys
     *            - The keys to check
     *
     * @return Whether the given keys overlap any slot hot key
     */
    private boolean overlapsAnySlotHotKey(List<Key> keys) {
        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                if (overlapsHotKey(keys, model.getSlot(displayIndex, slotIndex).getHotKey().getKeys())) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Checks whether two hot keys overlap, which they do when both are set and either holds every key of the other, so
     * an equal hot key, a subset, and a superset all overlap.
     *
     * @param keys
     *            - The keys of the first hot key
     * @param otherKeys
     *            - The keys of the second hot key
     *
     * @return Whether the two hot keys overlap
     */
    private boolean overlapsHotKey(List<Key> keys, List<Key> otherKeys) {
        return !keys.isEmpty() && !otherKeys.isEmpty() && (keys.containsAll(otherKeys) || otherKeys.containsAll(keys));
    }

    /**
     * Checks if any hot key is a subset of another hot key.
     *
     * @return Whether or not any hot key is a subset of another hot key
     */
    private boolean anyHotKeySubset() {
        boolean isHotKeySubsetInSelectedDisplay = false;
        boolean isHotKeySubsetInAnotherDisplay = false;
        int selectedDisplayIndex = view.getDisplayIds().getSelectedIndex();

        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                if (displayIndex == selectedDisplayIndex) {
                    isHotKeySubsetInSelectedDisplay = isHotKeySubsetInSelectedDisplay(slotIndex);
                } else {
                    isHotKeySubsetInAnotherDisplay = isHotKeySubsetInAnotherDisplay(slotIndex);
                }

                if (isHotKeySubsetInSelectedDisplay || isHotKeySubsetInAnotherDisplay) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Checks if the hot key for the specified slot in the selected display is a subset of another hot key in the
     * selected display.
     *
     * @param slotIndexToCheck
     *            - The index of the slot containing the hot key to check
     *
     * @return Whether or not the hot key for the specified slot in the selected display is a subset of another hot key
     *         in the selected display
     */
    private boolean isHotKeySubsetInSelectedDisplay(int slotIndexToCheck) {
        int selectedDisplayIndex = view.getDisplayIds().getSelectedIndex();
        List<Key> keys = model.getSlot(selectedDisplayIndex, slotIndexToCheck).getHotKey().getKeys();

        if (!keys.isEmpty()) {
            for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                if (slotIndex != slotIndexToCheck) {
                    List<Key> currentKeys = model.getSlot(selectedDisplayIndex, slotIndex).getHotKey().getKeys();

                    if (!currentKeys.isEmpty()) {
                        if (currentKeys.containsAll(keys)) {
                            return true;
                        }
                    }
                }
            }
        }

        return false;
    }

    /**
     * Checks if the hot key for the specified slot in the selected display is a subset of another hot key in another
     * display.
     *
     * @param slotIndexToCheck
     *            - The index of the slot containing the hot key to check
     *
     * @return Whether or not the hot key for the specified slot in the selected display is a subset of another hot key
     *         in another display
     */
    private boolean isHotKeySubsetInAnotherDisplay(int slotIndexToCheck) {
        int selectedDisplayIndex = view.getDisplayIds().getSelectedIndex();
        List<Key> keysToCheck = model.getSlot(selectedDisplayIndex, slotIndexToCheck).getHotKey().getKeys();

        if (!keysToCheck.isEmpty()) {
            for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
                if (displayIndex != selectedDisplayIndex) {
                    for (int slotIndex = 0; slotIndex < maxNumOfSlots; slotIndex++) {
                        List<Key> currentKeys = model.getSlot(displayIndex, slotIndex).getHotKey().getKeys();

                        if (!currentKeys.isEmpty()) {
                            /*
                             * Allow hot keys to be the same between displays so the user can change display settings
                             * for multiple displays with one hot key
                             */
                            if (!isSameHotKey(keysToCheck, currentKeys)) {
                                if (currentKeys.containsAll(keysToCheck) || keysToCheck.containsAll(currentKeys)) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            }
        }

        return false;
    }

    /**
     * Checks whether two hot keys hold the same keys, regardless of the order they were recorded in, since the same
     * combination is the same hot key however it was pressed.
     *
     * @param keys
     *            - The keys of the first hot key
     * @param otherKeys
     *            - The keys of the second hot key
     *
     * @return Whether both hot keys hold the same keys
     */
    private boolean isSameHotKey(List<Key> keys, List<Key> otherKeys) {
        return keys.size() == otherKeys.size() && keys.containsAll(otherKeys);
    }

    /**
     * Applies each targeted display's slot, then toggles each targeted display's HDR state, and then steps each
     * targeted display's DPI scale, if the connected displays are unchanged. Does not refresh the app, so the caller
     * triggers a single refresh once everything is applied.
     *
     * @param displayToSlotMap
     *            - The index of the slot to apply for each targeted display index
     * @param hdrToggleDisplays
     *            - The indexes of the displays to toggle HDR for
     * @param displayToDpiStepMap
     *            - The number of percentages to move the DPI scale by for each targeted display index
     *
     * @return Whether the display settings were applied (the connected displays are unchanged)
     */
    private boolean applyDisplaySettings(Map<Integer, Integer> displayToSlotMap, Set<Integer> hdrToggleDisplays,
            Map<Integer, Integer> displayToDpiStepMap) {
        displayConfig.updateConnectedDisplays();

        // If the connected displays have changed
        if (!Arrays.equals(model.getDisplayIds(), displayConfig.getDisplayIds())) {
            return false;
        }

        if (!displayToSlotMap.isEmpty()) {
            String[] arrangementSnapshot = displayConfig.captureArrangement();

            setDisplaySettings(displayToSlotMap);

            // Reflow once, after every targeted display has been resized, so their arrangement is preserved
            setDisplay.preserveArrangement(arrangementSnapshot);
        }

        if (hdrToggleDisplays.isEmpty() && displayToDpiStepMap.isEmpty()) {
            return true;
        }

        // Read after any slot apply so the DPI scales step from it, and shared since an HDR toggle leaves DPI alone
        ActiveDisplaySettings[] activeDisplaySettings = displayConfig.getActiveDisplaySettings(model.getDisplayIds());

        if (!hdrToggleDisplays.isEmpty()) {
            toggleHdrStates(hdrToggleDisplays, activeDisplaySettings);
        }

        if (!displayToDpiStepMap.isEmpty()) {
            stepDpiScales(displayToDpiStepMap, activeDisplaySettings);
        }

        return true;
    }

    /**
     * Applies the settings of each targeted display's slot together.
     *
     * @param displayToSlotMap
     *            - The index of the slot to apply for each targeted display index
     */
    private void setDisplaySettings(Map<Integer, Integer> displayToSlotMap) {
        List<DisplaySettingsRequest> displaySettingsRequests = new ArrayList<>();

        for (Entry<Integer, Integer> displayToSlot : displayToSlotMap.entrySet()) {
            int displayIndex = displayToSlot.getKey();
            String displayId = model.getDisplayIds()[displayIndex];

            displaySettingsRequests
                    .add(model.getSlot(displayIndex, displayToSlot.getValue()).toDisplaySettingsRequest(displayId));
        }

        setDisplay.applyDisplaySettings(displaySettingsRequests);
    }

    /**
     * Turns HDR on or off for each targeted display that supports HDR. While synced, a global toggle gives every
     * display the opposite of the HDR state of the display it follows, and a display's own toggle then flips that
     * display again, the same way a display's own DPI scale step adds to a global one.
     *
     * @param hdrToggleDisplays
     *            - The indexes of the displays to toggle HDR for, and {@link #ALL_DISPLAYS} for every display
     * @param activeDisplaySettings
     *            - The settings in effect on each display, with null for a display not shown
     */
    private void toggleHdrStates(Set<Integer> hdrToggleDisplays, ActiveDisplaySettings[] activeDisplaySettings) {
        String[] displayIds = model.getDisplayIds();
        boolean globalToggle = hdrToggleDisplays.contains(ALL_DISPLAYS);
        HdrState syncedHdrState = getSyncedHdrState(activeDisplaySettings);

        for (int displayIndex = 0; displayIndex < displayIds.length; displayIndex++) {
            ActiveDisplaySettings activeSettings = activeDisplaySettings[displayIndex];

            // A display that is not shown or has no HDR has no HDR state to change
            if (activeSettings == null || activeSettings.getHdrState() == HdrState.UNSUPPORTED) {
                continue;
            }

            boolean hdrOn = activeSettings.getHdrState() == HdrState.ON;
            boolean enableHdr = hdrOn;

            if (globalToggle) {
                enableHdr = model.isSyncHdr() ? syncedHdrState != HdrState.ON : !hdrOn;
            }

            if (hdrToggleDisplays.contains(displayIndex)) {
                enableHdr = !enableHdr;
            }

            if (enableHdr != hdrOn) {
                setDisplay.applyHdrState(displayIds[displayIndex], enableHdr);
            }
        }
    }

    /**
     * Gets the HDR state of the display a synced global toggle follows, which is the lowest-numbered display that
     * supports HDR, so Display 1 leads whenever it supports HDR.
     *
     * @param activeDisplaySettings
     *            - The settings in effect on each display, with null for a display not shown
     *
     * @return The HDR state of the followed display, or {@link HdrState#UNSUPPORTED} when no display supports HDR
     */
    private HdrState getSyncedHdrState(ActiveDisplaySettings[] activeDisplaySettings) {
        int followedIndex = -1;

        for (int displayIndex = 0; displayIndex < activeDisplaySettings.length; displayIndex++) {
            ActiveDisplaySettings activeSettings = activeDisplaySettings[displayIndex];

            if (activeSettings == null || activeSettings.getHdrState() == HdrState.UNSUPPORTED) {
                continue;
            }

            if (followedIndex < 0 || model.getDisplayNumber(displayIndex) < model.getDisplayNumber(followedIndex)) {
                followedIndex = displayIndex;
            }
        }

        return followedIndex >= 0 ? activeDisplaySettings[followedIndex].getHdrState() : HdrState.UNSUPPORTED;
    }

    /**
     * Moves the DPI scale of each targeted display through the percentages a slot offers for the display's applied
     * resolution, staying at the smallest or largest one. While linked, a global step moves every display or none, so
     * the displays always stay the same number of percentages apart.
     *
     * @param displayToDpiStepMap
     *            - The number of percentages to move the DPI scale by for each targeted display index, and for every
     *            display under {@link #ALL_DISPLAYS}
     * @param activeDisplaySettings
     *            - The settings in effect on each display, with null for a display not shown
     */
    private void stepDpiScales(Map<Integer, Integer> displayToDpiStepMap,
            ActiveDisplaySettings[] activeDisplaySettings) {
        String[] displayIds = model.getDisplayIds();
        Integer[][] dpiScalePercentages = new Integer[displayIds.length][];
        int allDisplaysStepCount = displayToDpiStepMap.getOrDefault(ALL_DISPLAYS, 0);
        boolean allDisplaysStepBlocked = false;

        for (int displayIndex = 0; displayIndex < displayIds.length; displayIndex++) {
            ActiveDisplaySettings activeSettings = activeDisplaySettings[displayIndex];

            // A display that is not shown or whose DPI scale could not be read has no scale to step from
            if (activeSettings == null || activeSettings.getDpiScalePercentage() == 0) {
                continue;
            }

            DisplayMode displayMode = activeSettings.getDisplayMode();
            Integer[] percentages = displayConfig.getSupportedDpiScalePercentages(displayMode.width(),
                    displayMode.height());
            int allDisplaysTargetIndex = findDpiScaleIndex(percentages, activeSettings.getDpiScalePercentage(),
                    allDisplaysStepCount) + allDisplaysStepCount;

            dpiScalePercentages[displayIndex] = percentages;
            allDisplaysStepBlocked |= allDisplaysTargetIndex < 0 || allDisplaysTargetIndex >= percentages.length;
        }

        // While linked, a display at the end of its list holds every display, so the steps between them never change
        if (allDisplaysStepBlocked && model.isLinkDpiScales()) {
            allDisplaysStepCount = 0;
        }

        for (int displayIndex = 0; displayIndex < displayIds.length; displayIndex++) {
            Integer[] percentages = dpiScalePercentages[displayIndex];

            if (percentages == null) {
                continue;
            }

            int currentPercentage = activeDisplaySettings[displayIndex].getDpiScalePercentage();
            int stepCount = displayToDpiStepMap.getOrDefault(displayIndex, 0) + allDisplaysStepCount;
            int targetIndex = findDpiScaleIndex(percentages, currentPercentage, stepCount) + stepCount;
            int targetPercentage = percentages[Math.max(0, Math.min(targetIndex, percentages.length - 1))];

            // Only a move in the step's direction is applied, so a display with no step or no scale past it stays
            if ((targetPercentage - currentPercentage) * stepCount > 0) {
                setDisplay.applyDpiScalePercentage(displayIds[displayIndex], targetPercentage);
            }
        }
    }

    /**
     * Finds the index a DPI scale steps from in the percentages a slot offers. A scale the slots do not offer counts as
     * its smaller neighbor going up and its larger neighbor going down, so a step lands on the next offered scale.
     *
     * @param dpiScalePercentages
     *            - The percentages a slot offers, in ascending order
     * @param dpiScalePercentage
     *            - The current DPI scale percentage
     * @param stepCount
     *            - The number of percentages the DPI scale is moved by, negative toward smaller percentages
     *
     * @return The index the DPI scale steps from
     */
    private int findDpiScaleIndex(Integer[] dpiScalePercentages, int dpiScalePercentage, int stepCount) {
        int dpiScaleIndex = Arrays.binarySearch(dpiScalePercentages, dpiScalePercentage);

        if (dpiScaleIndex >= 0) {
            return dpiScaleIndex;
        }

        int insertionIndex = -dpiScaleIndex - 1;

        return (stepCount > 0) ? insertionIndex - 1 : insertionIndex;
    }

    /**
     * Leaves the "changing hot key" state for the hot key being recorded, keeping the recorded hot key when it is
     * usable and restoring the backed up hot key otherwise, then saves whichever hot key results.
     */
    private void leaveChangingHotKeyState() {
        currentKeyCount = 0;

        if (idleTimer != null) {
            idleTimer.stop();
            idleTimer = null;
        }

        RecordingTarget target = recordingTarget;

        if (target == null) {
            return;
        }

        // If the user did not type any keys before the idle timeout or any hot key is a subset of another
        if (target.getHotKey().getKeys().isEmpty() || anyHotKeySubset) {
            if (anyHotKeySubset) {
                target.getChangeHotKeyButton().setText(Localizer.getText(HOT_KEY_NOT_SET_KEY));
            }

            target.setHotKey(hotKeyBackup);
            target.showHotKeyText();
            anyHotKeySubset = false;
        } else {
            target.getChangeHotKeyButton().setText(Localizer.getText(HOT_KEY_SET_KEY));
        }

        target.getHotKey().setChangingHotKey(false);
        target.showRecording(false);
        recordingTarget = null;
        anyHotKeyChanging = false;

        target.saveHotKey();

        // Hot key definitions may have changed; rebuild the membership cache
        rebuildActiveKeyCodes();

        if (!showReleaseMessage) {
            target.getChangeHotKeyButton().setText(Localizer.getText(CHANGE_HOT_KEY_KEY));
            target.enableControls();
        }
    }

    /**
     * Starts a timer to stop displaying the release message after attempting to change a hot key.
     *
     * @param milliseconds
     *            - The timeout value
     * @param target
     *            - The slot, DPI scale, or Display Info hot key that was potentially changed
     */
    private void startReleaseMessageTimer(int milliseconds, RecordingTarget target) {
        releaseMessageTimer = new Timer(milliseconds, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                showReleaseMessage = false;

                target.getChangeHotKeyButton().setText(Localizer.getText(CHANGE_HOT_KEY_KEY));
                target.enableControls();
            }
        });

        releaseMessageTimer.setRepeats(false);
        releaseMessageTimer.start();
    }

    /**
     * Starts a timer to leave the "changing hot key" state when the user is idle while changing a hot key.
     *
     * @param milliseconds
     *            - The timeout value
     */
    private void startIdleTimer(int milliseconds) {
        idleTimer = new Timer(milliseconds, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                leaveChangingHotKeyState();
            }
        });

        idleTimer.setRepeats(false);
        idleTimer.start();
    }

    /**
     * Disables all interactive view components to avoid unintended selection during changing the hot key.
     */
    private void disableComponents() {
        // Ensure we run on the EDT
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::disableComponents);
            return;
        }

        if (view.getFrame() == null) {
            return;
        }

        // Prevent the window from accepting input and causing focus traversal while we toggle components
        view.getFrame().setEnabled(false);

        // Disable top-level controls
        view.getDisplayIds().setEnabled(false);

        // Disable custom buttons
        for (Button button : view.getButtons()) {
            button.setEnabled(false);
        }

        // Disable slot controls
        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            view.getNumberOfActiveSlots(displayIndex).setEnabled(false);

            for (int slotIndex = 0; slotIndex < model.getNumOfSlotsForDisplay(displayIndex); slotIndex++) {
                view.getSlot(displayIndex, slotIndex).getResolutions().setEnabled(false);
                view.getSlot(displayIndex, slotIndex).getRefreshRates().setEnabled(false);
                view.getSlot(displayIndex, slotIndex).getDpiScalePercentages().setEnabled(false);
                view.getSlot(displayIndex, slotIndex).getScalingModes().setEnabled(false);
                view.getSlot(displayIndex, slotIndex).getOrientationModes().setEnabled(false);
                view.getSlot(displayIndex, slotIndex).getChangeHotKeyButton().setEnabled(false);
            }
        }

        // One consolidated refresh to avoid incremental repaints
        view.getFrame().revalidate();
        view.getFrame().repaint();
    }

    /**
     * Re-enables all interactive view components.
     */
    private void enableComponents() {
        // Ensure we run on the EDT
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::enableComponents);
            return;
        }

        // Enable top-level controls
        view.getDisplayIds().setEnabled(true);

        // Enable custom buttons
        for (Button button : view.getButtons()) {
            button.setEnabled(true);
        }

        // Enable slot controls
        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            view.getNumberOfActiveSlots(displayIndex).setEnabled(true);

            for (int slotIndex = 0; slotIndex < model.getNumOfSlotsForDisplay(displayIndex); slotIndex++) {
                view.getSlot(displayIndex, slotIndex).getResolutions().setEnabled(true);
                view.getSlot(displayIndex, slotIndex).getRefreshRates().setEnabled(true);
                view.getSlot(displayIndex, slotIndex).getDpiScalePercentages().setEnabled(true);
                view.getSlot(displayIndex, slotIndex).getScalingModes().setEnabled(true);
                view.getSlot(displayIndex, slotIndex).getOrientationModes().setEnabled(true);

                JButton changeHotKeyButton = view.getSlot(displayIndex, slotIndex).getChangeHotKeyButton();
                changeHotKeyButton.setEnabled(true);

                // A button re-enabled under the cursor gets no mouseEntered, so restore rollover from the pointer
                changeHotKeyButton.getModel().setRollover(changeHotKeyButton.getMousePosition() != null);

                // Enable the Clear Hot Key button only if a hot key is set for this slot
                if (!model.getSlot(displayIndex, slotIndex).getHotKey().getKeys().isEmpty()) {
                    view.getSlot(displayIndex, slotIndex).getClearHotKeyButton().setEnabled(true);
                } else {
                    view.getSlot(displayIndex, slotIndex).getClearHotKeyButton().setEnabled(false);
                }
            }
        }

        // Re-enable the frame last so focus changes happen after component states are stable
        if (view.getFrame() != null) {
            view.getFrame().setEnabled(true);
            view.getFrame().revalidate();
            view.getFrame().repaint();
        }
    }

    /**
     * The hot key being recorded, which is a slot's hot key shown in the main window, or a Display Info, global action,
     * or display's action hot key shown in a dialog row. It hides where the hot key lives so one recording flow serves
     * all of them.
     *
     * @author Jonathan R. Miller
     */
    private class RecordingTarget {

        private Kind kind;
        private int displayIndex;
        private int slotIndex;
        private GlobalSettingsDialog globalSettingsDialog;
        private AdditionalHotKeysDialog additionalHotKeysDialog;
        private DisplayAction action;

        /**
         * The kinds of hot key that can be recorded, each kept in its own place in the model and the settings file.
         *
         * @author Jonathan R. Miller
         */
        private enum Kind {

            /**
             * A slot's hot key, which applies the slot's display settings.
             */
            SLOT,

            /**
             * The Display Info hot key, which shows the applied settings of every display.
             */
            DISPLAY_INFO,

            /**
             * A display's action hot key, which performs its action on that display.
             */
            DISPLAY_ACTION,

            /**
             * A global action hot key, which performs its action on every display.
             */
            GLOBAL_ACTION

        }

        /**
         * Constructor for the {@link RecordingTarget} class, targeting the hot key of a slot.
         *
         * @param displayIndex
         *            - The index of the display the slot belongs to
         * @param slotIndex
         *            - The index of the slot
         */
        RecordingTarget(int displayIndex, int slotIndex) {
            this.kind = Kind.SLOT;
            this.displayIndex = displayIndex;
            this.slotIndex = slotIndex;
        }

        /**
         * Constructor for the {@link RecordingTarget} class, targeting the Display Info hot key.
         *
         * @param globalSettingsDialog
         *            - The global settings dialog showing the Display Info hot key
         */
        RecordingTarget(GlobalSettingsDialog globalSettingsDialog) {
            this.kind = Kind.DISPLAY_INFO;
            this.globalSettingsDialog = globalSettingsDialog;
        }

        /**
         * Constructor for the {@link RecordingTarget} class, targeting a global action hot key.
         *
         * @param globalSettingsDialog
         *            - The global settings dialog showing the global action hot key
         * @param action
         *            - The action of the hot key
         */
        RecordingTarget(GlobalSettingsDialog globalSettingsDialog, DisplayAction action) {
            this.kind = Kind.GLOBAL_ACTION;
            this.globalSettingsDialog = globalSettingsDialog;
            this.action = action;
        }

        /**
         * Constructor for the {@link RecordingTarget} class, targeting a display's action hot key.
         *
         * @param additionalHotKeysDialog
         *            - The additional hot keys dialog showing the display's action hot key
         * @param action
         *            - The action of the hot key
         */
        RecordingTarget(AdditionalHotKeysDialog additionalHotKeysDialog, DisplayAction action) {
            this.kind = Kind.DISPLAY_ACTION;
            this.displayIndex = additionalHotKeysDialog.getDisplayIndex();
            this.additionalHotKeysDialog = additionalHotKeysDialog;
            this.action = action;
        }

        /**
         * Checks whether the target is a slot's hot key, which follows the slot rule rather than having to be unique.
         *
         * @return Whether the target is a slot's hot key
         */
        boolean isSlot() {
            return kind == Kind.SLOT;
        }

        /**
         * Gets the hot key being recorded.
         *
         * @return The hot key being recorded
         */
        HotKey getHotKey() {
            return switch (kind) {
                case SLOT -> model.getSlot(displayIndex, slotIndex).getHotKey();
                case DISPLAY_INFO -> model.getDisplayInfoHotKey();
                case DISPLAY_ACTION -> model.getActionHotKey(displayIndex, action);
                case GLOBAL_ACTION -> model.getGlobalActionHotKey(action);
            };
        }

        /**
         * Replaces the hot key being recorded, which is how a backed up hot key is restored.
         *
         * @param hotKey
         *            - The hot key to put in place
         */
        void setHotKey(HotKey hotKey) {
            switch (kind) {
                case SLOT -> model.getSlot(displayIndex, slotIndex).setHotKey(hotKey);
                case DISPLAY_INFO -> model.setDisplayInfoHotKey(hotKey);
                case DISPLAY_ACTION -> model.setActionHotKey(displayIndex, action, hotKey);
                case GLOBAL_ACTION -> model.setGlobalActionHotKey(action, hotKey);
            }
        }

        /**
         * Gets the dialog row showing the hot key.
         *
         * @return The dialog row showing the hot key, or null for a slot's hot key, which the main window shows
         */
        HotKeyRow getHotKeyRow() {
            return switch (kind) {
                case SLOT -> null;
                case DISPLAY_INFO -> globalSettingsDialog.getDisplayInfoHotKeyRow();
                case DISPLAY_ACTION -> additionalHotKeysDialog.getActionHotKeyRow(action);
                case GLOBAL_ACTION -> globalSettingsDialog.getActionHotKeyRow(action);
            };
        }

        /**
         * Gets the Change Hot Key button that started the recording and shows its progress.
         *
         * @return The Change Hot Key button
         */
        JButton getChangeHotKeyButton() {
            if (isSlot()) {
                return view.getSlot(displayIndex, slotIndex).getChangeHotKeyButton();
            }

            return getHotKeyRow().getChangeHotKeyButton();
        }

        /**
         * Shows the hot key's current keys where the hot key is displayed, resizing the window showing it to fit.
         */
        void showHotKeyText() {
            if (isSlot()) {
                view.getSlot(displayIndex, slotIndex).getHotKey().setText(getHotKey().getHotKeyString());
                WindowUtil.refitWindow(view.getFrame());
                return;
            }

            getHotKeyRow().setHotKeyText(getHotKey().getHotKeyString());
        }

        /**
         * Shows whether the hot key is being recorded by outlining it in the theme's focus color while it is.
         *
         * @param recording
         *            - Whether the hot key is being recorded
         */
        void showRecording(boolean recording) {
            if (isSlot()) {
                view.getSlot(displayIndex, slotIndex).getHotKey().setRecording(recording);
                return;
            }

            getHotKeyRow().setRecording(recording);
        }

        /**
         * Saves the hot key to the settings file.
         */
        void saveHotKey() {
            switch (kind) {
                case SLOT ->
                    settingsMgr.saveIniSlotHotKey(model.getDisplayIds()[displayIndex], slotIndex + 1, getHotKey());
                case DISPLAY_INFO -> settingsMgr.saveIniDisplayInfoHotKey(getHotKey());
                case DISPLAY_ACTION ->
                    settingsMgr.saveIniActionHotKey(model.getDisplayIds()[displayIndex], action, getHotKey());
                case GLOBAL_ACTION -> settingsMgr.saveIniGlobalActionHotKey(action, getHotKey());
            }
        }

        /**
         * Disables the controls around the hot key so nothing can be changed while it is recorded.
         */
        void disableControls() {
            switch (kind) {
                case SLOT -> disableComponents();
                case DISPLAY_INFO, GLOBAL_ACTION -> globalSettingsDialog.setControlsEnabled(false);
                case DISPLAY_ACTION -> additionalHotKeysDialog.setControlsEnabled(false);
            }
        }

        /**
         * Re-enables the controls around the hot key once its recording has finished.
         */
        void enableControls() {
            switch (kind) {
                case SLOT -> enableComponents();
                case DISPLAY_INFO, GLOBAL_ACTION -> globalSettingsDialog.setControlsEnabled(true);
                case DISPLAY_ACTION -> additionalHotKeysDialog.setControlsEnabled(true);
            }
        }

    }

}
