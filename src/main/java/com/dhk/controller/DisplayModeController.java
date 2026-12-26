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

import com.dhk.model.DhkModel;
import com.dhk.model.DisplayMode;
import com.dhk.model.RefreshRate;
import com.dhk.model.Resolution;
import com.dhk.settings.SettingsManager;
import com.dhk.view.DhkView;
import com.dhk.window.WindowUtil;

/**
 * Controls the Resolution and Refresh Rate combo boxes, which together select a display mode. Listeners are added to
 * the corresponding view components so that selecting a resolution refreshes the rates it supports and, along with
 * selecting a refresh rate, updates the model with the recombined display mode.
 *
 * @author Jonathan R. Miller
 */
public class DisplayModeController implements IController {

    private DhkModel model;
    private DhkView view;
    private SettingsManager settingsMgr;

    /**
     * Constructor for the {@link DisplayModeController} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application
     * @param settingsMgr
     *            - The settings manager for the application
     */
    public DisplayModeController(DhkModel model, DhkView view, SettingsManager settingsMgr) {
        this.model = model;
        this.view = view;
        this.settingsMgr = settingsMgr;
    }

    @Override
    public void initController() {
    }

    @Override
    public void initListeners() {
        for (int i = 0; i < model.getNumOfConnectedDisplays(); i++) {
            int displayIndex = i;

            // Set the action listeners for each slot in the view
            for (int j = 0; j < model.getMaxNumOfSlots(); j++) {
                int slotIndex = j;

                view.getSlot(displayIndex, slotIndex).getResolutions()
                        .addActionListener(_ -> selectSlotResolution(displayIndex, slotIndex));

                view.getSlot(displayIndex, slotIndex).getRefreshRates()
                        .addActionListener(_ -> saveSlotDisplayMode(displayIndex, slotIndex));
            }
        }
    }

    @Override
    public void cleanUp() {
    }

    /**
     * Reacts to a new resolution selection by refreshing the rates and DPI scale percentages it supports, then saving
     * the resulting selections.
     *
     * @param displayIndex
     *            - The index of the display the slot resides in
     * @param slotIndex
     *            - The index of the slot to react to the resolution selection for
     */
    private void selectSlotResolution(int displayIndex, int slotIndex) {
        view.updateSlotRefreshRates(displayIndex, slotIndex);

        // Refresh the DPI Scale combo box for the new resolution, falling back to a supported percentage if needed
        view.updateSlotDpiScalePercentages(displayIndex, slotIndex);

        // Each combo box is as wide as its items, so the new rates and percentages can change the width of the window
        WindowUtil.refitWindow(view.getFrame());

        /*
         * If the new resolution does not support the slot's refresh rate or DPI scale, the combo box switches to the
         * first supported value without firing its listener. Save both here so the slot applies the values it shows
         */
        saveSlotDisplayMode(displayIndex, slotIndex);
        saveSlotDpiScalePercentage(displayIndex, slotIndex);
    }

    /**
     * Updates the model's display mode for the specified slot with the display mode recombined from the selected
     * resolution and refresh rate in the view.
     *
     * @param displayIndex
     *            - The index of the display to update the display mode for
     * @param slotIndex
     *            - The index of the slot update the display mode for
     */
    private void saveSlotDisplayMode(int displayIndex, int slotIndex) {
        Resolution selectedResolution = (Resolution) view.getSlot(displayIndex, slotIndex).getResolutions()
                .getSelectedItem();
        RefreshRate selectedRefreshRate = (RefreshRate) view.getSlot(displayIndex, slotIndex).getRefreshRates()
                .getSelectedItem();

        // The refresh rates are repopulated as the resolution changes, so guard against a momentarily empty selection
        if (selectedResolution == null || selectedRefreshRate == null) {
            return;
        }

        String displayId = model.getDisplayIds()[displayIndex];
        int slotId = slotIndex + 1;
        DisplayMode selectedDisplayMode = new DisplayMode(selectedResolution.width(), selectedResolution.height(),
                selectedRefreshRate.numerator(), selectedRefreshRate.denominator());

        model.getSlot(displayIndex, slotIndex).setDisplayMode(selectedDisplayMode);
        settingsMgr.saveIniSlotDisplayMode(displayId, slotId, selectedDisplayMode);
    }

    /**
     * Updates the model's DPI scale percentage for the specified slot with the percentage the view selected for a new
     * resolution.
     *
     * @param displayIndex
     *            - The index of the display to update the DPI scale percentage for
     * @param slotIndex
     *            - The index of the slot to update the DPI scale percentage for
     */
    private void saveSlotDpiScalePercentage(int displayIndex, int slotIndex) {
        String displayId = model.getDisplayIds()[displayIndex];
        int slotId = slotIndex + 1;
        int selectedDpiScalePercentage = (int) view.getSlot(displayIndex, slotIndex).getDpiScalePercentages()
                .getSelectedItem();

        model.getSlot(displayIndex, slotIndex).setDpiScalePercentage(selectedDpiScalePercentage);
        settingsMgr.saveIniSlotDpiScalePercentage(displayId, slotId, selectedDpiScalePercentage);
    }

}
