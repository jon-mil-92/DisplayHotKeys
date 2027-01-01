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
package com.dhk.model;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.dhk.display.DisplayConfig;
import com.dhk.settings.SettingsManager;

/**
 * Defines the primary model of Display Hot Keys. Each slot in the application is initialized here.
 *
 * @author Jonathan R. Miller
 */
public class DhkModel {

    private boolean darkMode;
    private boolean minimizeToTray;
    private boolean closeToTray;
    private boolean runOnStartup;
    private HotKey displayInfoHotKey;
    private Map<DisplayAction, HotKey> globalActionHotKeys;
    private boolean syncHdr;
    private boolean linkDpiScales;
    private boolean autoShowInfoOverlay;
    private int updateCheckInterval;
    private int infoOverlayPosition;
    private int infoOverlayScale;
    private int infoOverlayOpacity;
    private int infoOverlayDuration;
    private int selectedDisplayIndex;
    private DisplayConfig displayConfig;
    private int maxNumOfSlots;
    private int numOfConnectedDisplays;
    private List<Display> displays;

    /**
     * Default constructor for the {@link DhkModel} class.
     */
    public DhkModel() {
    }

    /**
     * Initializes the slots for each display from the settings file.
     *
     * @param settingsMgr
     *            - The manager of the application's settings file
     */
    public void initModel(SettingsManager settingsMgr) {
        darkMode = settingsMgr.getIniDarkMode();
        minimizeToTray = settingsMgr.getIniMinimizeToTray();
        closeToTray = settingsMgr.getIniCloseToTray();
        runOnStartup = settingsMgr.getIniRunOnStartup();
        displayInfoHotKey = settingsMgr.getIniDisplayInfoHotKey();
        globalActionHotKeys = new EnumMap<>(DisplayAction.class);

        for (DisplayAction action : DisplayAction.values()) {
            globalActionHotKeys.put(action, settingsMgr.getIniGlobalActionHotKey(action));
        }

        syncHdr = settingsMgr.getIniSyncHdr();
        linkDpiScales = settingsMgr.getIniLinkDpiScales();
        autoShowInfoOverlay = settingsMgr.getIniAutoShowInfoOverlay();
        updateCheckInterval = settingsMgr.getIniUpdateCheckInterval();
        infoOverlayPosition = settingsMgr.getIniInfoOverlayPosition();
        infoOverlayScale = settingsMgr.getIniInfoOverlayScale();
        infoOverlayOpacity = settingsMgr.getIniInfoOverlayOpacity();
        infoOverlayDuration = settingsMgr.getIniInfoOverlayDuration();
        selectedDisplayIndex = settingsMgr.getSelectedDisplayIndex();
        displayConfig = settingsMgr.getDisplayConfig();
        maxNumOfSlots = settingsMgr.getMaxNumOfSlots();
        numOfConnectedDisplays = settingsMgr.getNumOfConnectedDisplays();
        displays = new ArrayList<>(numOfConnectedDisplays);
        int[] displayNumbers = settingsMgr.getDisplayNumbers();

        for (int displayIndex = 0; displayIndex < numOfConnectedDisplays; displayIndex++) {
            String displayId = settingsMgr.getDisplayIds()[displayIndex];
            List<Slot> slots = new ArrayList<>(maxNumOfSlots);

            for (int slotId = 1; slotId <= maxNumOfSlots; slotId++) {
                DisplayMode displayMode = settingsMgr.getIniSlotDisplayMode(displayId, slotId);
                int dpiScalePercentage = settingsMgr.getIniSlotDpiScalePercentage(displayId, slotId);
                int scalingMode = settingsMgr.getIniSlotScalingMode(displayId, slotId);
                int orientationMode = settingsMgr.getIniSlotOrientationMode(displayId, slotId);
                HotKey hotKey = settingsMgr.getIniSlotHotKey(displayId, slotId);

                slots.add(new Slot(displayMode, dpiScalePercentage, scalingMode, orientationMode, hotKey));
            }

            Map<DisplayAction, HotKey> actionHotKeys = new EnumMap<>(DisplayAction.class);

            for (DisplayAction action : DisplayAction.values()) {
                actionHotKeys.put(action, settingsMgr.getIniActionHotKey(displayId, action));
            }

            // A sequential number stands in when the Windows numbers are missing or too few
            int displayNumber = displayNumbers != null && displayIndex < displayNumbers.length
                    ? displayNumbers[displayIndex]
                    : displayIndex + 1;
            int numOfSlots = settingsMgr.getIniNumOfSlotsForDisplay(displayId);

            displays.add(new Display(displayId, displayNumber, numOfSlots, slots, actionHotKeys));
        }
    }

    /**
     * Gets the index of the display to select when the view is built. A display selected afterwards is only saved, so
     * the view's combo box holds the current selection.
     *
     * @return The index of the display to select when the view is built
     */
    public int getSelectedDisplayIndex() {
        return selectedDisplayIndex;
    }

    /**
     * Gets the object containing the current display configuration.
     *
     * @return The object containing the current display configuration
     */
    public DisplayConfig getDisplayConfig() {
        return displayConfig;
    }

    /**
     * Gets the stable ID of a connected display.
     *
     * @param displayIndex
     *            - The index of the display to get the ID of
     *
     * @return The stable ID of the display
     */
    public String getDisplayId(int displayIndex) {
        return displays.get(displayIndex).getId();
    }

    /**
     * Gets the stable ID of every connected display, for calls that read all displays at once.
     *
     * @return The stable IDs of the connected displays, in display index order
     */
    public String[] getDisplayIds() {
        String[] displayIds = new String[displays.size()];

        for (int displayIndex = 0; displayIndex < displayIds.length; displayIndex++) {
            displayIds[displayIndex] = displays.get(displayIndex).getId();
        }

        return displayIds;
    }

    /**
     * Gets the Windows Display Settings number of a connected display, which can skip values to match the gaps Windows
     * leaves for disconnected displays.
     *
     * @param displayIndex
     *            - The index of the display to get the number of
     *
     * @return The number of the display
     */
    public int getDisplayNumber(int displayIndex) {
        return displays.get(displayIndex).getNumber();
    }

    /**
     * Gets the active number of connected displays.
     *
     * @return The active number of connected displays
     */
    public int getNumOfConnectedDisplays() {
        return numOfConnectedDisplays;
    }

    /**
     * Gets the active number of slots for the given display.
     *
     * @param displayIndex
     *            - The index of the display to get the active number of slots for
     *
     * @return The active number of slots for the given display
     */
    public int getNumOfSlotsForDisplay(int displayIndex) {
        return displays.get(displayIndex).getNumOfActiveSlots();
    }

    /**
     * Sets the active number of slots for the given display.
     *
     * @param displayIndex
     *            - The index of the display to set the active number of slots for
     * @param numberOfSlots
     *            - The new active number of slots for the given display
     */
    public void setNumOfSlotsForDisplay(int displayIndex, int numberOfSlots) {
        displays.get(displayIndex).setNumOfActiveSlots(numberOfSlots);
    }

    /**
     * Gets the specified slot for the given display.
     *
     * @param displayIndex
     *            - The index of the display to get the slot for
     * @param slotIndex
     *            - The index of the slot to get
     *
     * @return The specified slot for the given display
     */
    public Slot getSlot(int displayIndex, int slotIndex) {
        return displays.get(displayIndex).getSlot(slotIndex);
    }

    /**
     * Gets the hot key that performs the given action on the given display.
     *
     * @param displayIndex
     *            - The index of the display to get the hot key for
     * @param action
     *            - The action to get the hot key for
     *
     * @return The hot key of the given action for the given display
     */
    public HotKey getActionHotKey(int displayIndex, DisplayAction action) {
        return displays.get(displayIndex).getActionHotKey(action);
    }

    /**
     * Sets the hot key that performs the given action on the given display.
     *
     * @param displayIndex
     *            - The index of the display to set the hot key for
     * @param action
     *            - The action to set the hot key for
     * @param hotKey
     *            - The new hot key of the given action for the given display
     */
    public void setActionHotKey(int displayIndex, DisplayAction action, HotKey hotKey) {
        displays.get(displayIndex).setActionHotKey(action, hotKey);
    }

    /**
     * Gets the max number of slots.
     *
     * @return The max number of slots
     */
    public int getMaxNumOfSlots() {
        return maxNumOfSlots;
    }

    /**
     * Gets the current "dark mode" state of the UI.
     *
     * @return The current "dark mode" state of the UI
     */
    public boolean isDarkMode() {
        return darkMode;
    }

    /**
     * Toggles the "dark mode" state of the UI.
     */
    public void toggleDarkMode() {
        darkMode = !darkMode;
    }

    /**
     * Gets the "minimize to tray" state.
     *
     * @return The "minimize to tray" state
     */
    public boolean isMinimizeToTray() {
        return minimizeToTray;
    }

    /**
     * Sets the "minimize to tray" state.
     *
     * @param minimizeToTray
     *            - The "minimize to tray" state to set
     */
    public void setMinimizeToTray(boolean minimizeToTray) {
        this.minimizeToTray = minimizeToTray;
    }

    /**
     * Gets the "close to tray" state, which hides the application in the system tray instead of exiting when its window
     * is closed. It only applies while the "minimize to tray" state is on.
     *
     * @return The "close to tray" state
     */
    public boolean isCloseToTray() {
        return closeToTray;
    }

    /**
     * Sets the "close to tray" state.
     *
     * @param closeToTray
     *            - The "close to tray" state to set
     */
    public void setCloseToTray(boolean closeToTray) {
        this.closeToTray = closeToTray;
    }

    /**
     * Gets the "run on startup" state.
     *
     * @return The "run on startup" state
     */
    public boolean isRunOnStartup() {
        return runOnStartup;
    }

    /**
     * Sets the "run on startup" state.
     *
     * @param runOnStartup
     *            - The "run on startup" state to set
     */
    public void setRunOnStartup(boolean runOnStartup) {
        this.runOnStartup = runOnStartup;
    }

    /**
     * Gets the global hot key that shows the applied settings of every connected display.
     *
     * @return The Display Info hot key
     */
    public HotKey getDisplayInfoHotKey() {
        return displayInfoHotKey;
    }

    /**
     * Sets the global hot key that shows the applied settings of every connected display.
     *
     * @param displayInfoHotKey
     *            - The new Display Info hot key
     */
    public void setDisplayInfoHotKey(HotKey displayInfoHotKey) {
        this.displayInfoHotKey = displayInfoHotKey;
    }

    /**
     * Gets the global hot key that performs the given action on every connected display.
     *
     * @param action
     *            - The action to get the hot key for
     *
     * @return The global hot key of the given action
     */
    public HotKey getGlobalActionHotKey(DisplayAction action) {
        return globalActionHotKeys.get(action);
    }

    /**
     * Sets the global hot key that performs the given action on every connected display.
     *
     * @param action
     *            - The action to set the hot key for
     * @param hotKey
     *            - The new global hot key of the given action
     */
    public void setGlobalActionHotKey(DisplayAction action, HotKey hotKey) {
        globalActionHotKeys.put(action, hotKey);
    }

    /**
     * Gets the "sync HDR" state, which makes the global Toggle HDR hot key set every display to the opposite of the HDR
     * state of the lowest-numbered display that supports HDR, so every display ends up with the same HDR state.
     *
     * @return The "sync HDR" state
     */
    public boolean isSyncHdr() {
        return syncHdr;
    }

    /**
     * Sets the "sync HDR" state.
     *
     * @param syncHdr
     *            - The "sync HDR" state to set
     */
    public void setSyncHdr(boolean syncHdr) {
        this.syncHdr = syncHdr;
    }

    /**
     * Gets the "link DPI scales" state, which makes the global DPI scale hot keys move every display together or not at
     * all, so the displays always stay the same number of DPI scales apart.
     *
     * @return The "link DPI scales" state
     */
    public boolean isLinkDpiScales() {
        return linkDpiScales;
    }

    /**
     * Sets the "link DPI scales" state.
     *
     * @param linkDpiScales
     *            - The "link DPI scales" state to set
     */
    public void setLinkDpiScales(boolean linkDpiScales) {
        this.linkDpiScales = linkDpiScales;
    }

    /**
     * Gets the "auto show info overlay" state, which shows the applied settings of every connected display whenever a
     * slot is applied or the display configuration changes.
     *
     * @return The "auto show info overlay" state
     */
    public boolean isAutoShowInfoOverlay() {
        return autoShowInfoOverlay;
    }

    /**
     * Sets the "auto show info overlay" state.
     *
     * @param autoShowInfoOverlay
     *            - The "auto show info overlay" state to set
     */
    public void setAutoShowInfoOverlay(boolean autoShowInfoOverlay) {
        this.autoShowInfoOverlay = autoShowInfoOverlay;
    }

    /**
     * Gets whether GitHub is checked for updates automatically.
     *
     * @return Whether updates are checked for automatically
     */
    public boolean isUpdateCheckEnabled() {
        return updateCheckInterval > 0;
    }

    /**
     * Gets the number of hours that must pass between automatic checks for updates.
     *
     * @return The hours between checks, or 0 to never check
     */
    public int getUpdateCheckInterval() {
        return updateCheckInterval;
    }

    /**
     * Sets the number of hours that must pass between automatic checks for updates.
     *
     * @param updateCheckInterval
     *            - The hours between checks to set, or 0 to never check
     */
    public void setUpdateCheckInterval(int updateCheckInterval) {
        this.updateCheckInterval = updateCheckInterval;
    }

    /**
     * Gets where the info overlay sits on each display, as one of the overlay's positions.
     *
     * @return The position of the info overlay
     */
    public int getInfoOverlayPosition() {
        return infoOverlayPosition;
    }

    /**
     * Sets where the info overlay sits on each display.
     *
     * @param infoOverlayPosition
     *            - The position of the info overlay to set
     */
    public void setInfoOverlayPosition(int infoOverlayPosition) {
        this.infoOverlayPosition = infoOverlayPosition;
    }

    /**
     * Gets the percentage the info overlay's fonts and spacing are scaled by.
     *
     * @return The scale of the info overlay, as a percentage
     */
    public int getInfoOverlayScale() {
        return infoOverlayScale;
    }

    /**
     * Sets the percentage the info overlay's fonts and spacing are scaled by.
     *
     * @param infoOverlayScale
     *            - The scale of the info overlay to set, as a percentage
     */
    public void setInfoOverlayScale(int infoOverlayScale) {
        this.infoOverlayScale = infoOverlayScale;
    }

    /**
     * Gets the opacity percentage of the info overlay's panels.
     *
     * @return The opacity of the info overlay, as a percentage
     */
    public int getInfoOverlayOpacity() {
        return infoOverlayOpacity;
    }

    /**
     * Sets the opacity percentage of the info overlay's panels.
     *
     * @param infoOverlayOpacity
     *            - The opacity of the info overlay to set, as a percentage
     */
    public void setInfoOverlayOpacity(int infoOverlayOpacity) {
        this.infoOverlayOpacity = infoOverlayOpacity;
    }

    /**
     * Gets the number of seconds the info overlay stays visible.
     *
     * @return The duration of the info overlay, in seconds
     */
    public int getInfoOverlayDuration() {
        return infoOverlayDuration;
    }

    /**
     * Sets the number of seconds the info overlay stays visible.
     *
     * @param infoOverlayDuration
     *            - The duration of the info overlay to set, in seconds
     */
    public void setInfoOverlayDuration(int infoOverlayDuration) {
        this.infoOverlayDuration = infoOverlayDuration;
    }

}
