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
package com.dhk.view;

import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingConstants;

import com.dhk.display.DisplayModeUtil;
import com.dhk.localization.Localizer;
import com.dhk.model.DisplayMode;
import com.dhk.model.RefreshRate;
import com.dhk.model.Resolution;
import com.dhk.theme.IconColors;
import com.dhk.view.button.Button;
import com.dhk.view.button.ButtonProperties;
import com.dhk.view.button.ChangeHotKeyButton;
import com.dhk.view.component.CenteredComboBox;
import com.dhk.view.component.HotKeyLabel;

/**
 * Defines the view components of a Slot.
 *
 * @author Jonathan R. Miller
 */
public class Slot {

    private JLabel slotIndicatorLabel;
    private Button applySlotButton;
    private DisplayMode[] supportedDisplayModes;
    private CenteredComboBox<Resolution> slotResolutions;
    private CenteredComboBox<RefreshRate> slotRefreshRates;
    private CenteredComboBox<Integer> slotDpiScalePercentages;
    private CenteredComboBox<String> slotScalingModes;
    private CenteredComboBox<String> slotOrientationModes;
    private HotKeyLabel slotHotKey;
    private Button clearHotKeyButton;
    private JButton slotChangeHotKeyButton;
    private Button clearSlotButton;
    private List<Button> buttons;
    private List<Component> rowComponents;

    /**
     * Constructor for the {@link Slot} class.
     *
     * @param slotIndex
     *            - The index of the slot
     * @param displayIndex
     *            - The index of the display the slot resides in
     * @param displayModes
     *            - The array of display modes for the slot
     * @param dpiScalePercentages
     *            - The array of DPI scale percentages for the slot
     * @param scalingModes
     *            - The array of scaling modes for the slot
     * @param orientationModes
     *            - The array of orientation modes for the slot
     */
    public Slot(int slotIndex, int displayIndex, DisplayMode[] displayModes, Integer[] dpiScalePercentages,
            String[] scalingModes, String[] orientationModes) {
        slotIndicatorLabel = new JLabel(Localizer.format("slot.label", slotIndex + 1), SwingConstants.CENTER);

        ButtonProperties applySlotButtonProps = new ButtonProperties(Localizer.getText("slot.apply"),
                new Dimension(20, 20), 0.80f, 0.68f);
        applySlotButton = new Button("/apply_slot.svg", IconColors.LIGHT_IDLE, IconColors.APPLY, IconColors.DARK_IDLE,
                IconColors.APPLY, applySlotButtonProps, true);

        supportedDisplayModes = displayModes;

        Resolution[] resolutions = DisplayModeUtil.distinctResolutions(displayModes);
        slotResolutions = new CenteredComboBox<Resolution>(resolutions);

        // Start with the first resolution's refresh rates; the view sets the real selection right after construction
        RefreshRate[] refreshRates = resolutions.length > 0
                ? DisplayModeUtil.refreshRatesForResolution(displayModes, resolutions[0])
                : new RefreshRate[0];
        slotRefreshRates = new CenteredComboBox<RefreshRate>(refreshRates);

        slotDpiScalePercentages = new CenteredComboBox<Integer>(dpiScalePercentages);
        slotDpiScalePercentages.setItemTextSuffix(Localizer.getText("dpiScale.suffix"));

        slotScalingModes = new CenteredComboBox<String>(scalingModes);

        slotOrientationModes = new CenteredComboBox<String>(orientationModes);

        slotHotKey = new HotKeyLabel("");

        ButtonProperties clearHotKeyButtonProps = new ButtonProperties(Localizer.getText("hotKey.clear"),
                new Dimension(18, 20), 0.70f, 0.60f);
        clearHotKeyButton = new Button("/clear_hot_key.svg", IconColors.LIGHT_IDLE, IconColors.CLEAR,
                IconColors.DARK_IDLE, IconColors.CLEAR, clearHotKeyButtonProps, false);

        slotChangeHotKeyButton = new ChangeHotKeyButton();

        ButtonProperties clearSlotButtonProps = new ButtonProperties(Localizer.getText("slot.clear"),
                new Dimension(22, 20), 0.80f, 0.68f);
        clearSlotButton = new Button("/clear_slot.svg", IconColors.LIGHT_IDLE, IconColors.CLEAR, IconColors.DARK_IDLE,
                IconColors.CLEAR, clearSlotButtonProps, true);

        buttons = new ArrayList<>();
        buttons.add(clearSlotButton);
        buttons.add(applySlotButton);
        buttons.add(clearHotKeyButton);

        rowComponents = List.of(slotIndicatorLabel, applySlotButton, slotResolutions, slotRefreshRates,
                slotDpiScalePercentages, slotScalingModes, slotOrientationModes, slotHotKey, clearHotKeyButton,
                slotChangeHotKeyButton, clearSlotButton);
    }

    /**
     * Gets the apply slot button.
     *
     * @return The apply slot button
     */
    public Button getApplySlotButton() {
        return applySlotButton;
    }

    /**
     * Gets the supported display modes the slot's resolution and refresh rate selections are derived from.
     *
     * @return The supported display modes of the slot
     */
    public DisplayMode[] getSupportedDisplayModes() {
        return supportedDisplayModes;
    }

    /**
     * Gets the resolutions combo box of the slot.
     *
     * @return The resolutions combo box of the slot
     */
    public CenteredComboBox<Resolution> getResolutions() {
        return slotResolutions;
    }

    /**
     * Gets the refresh rates combo box of the slot.
     *
     * @return The refresh rates combo box of the slot
     */
    public CenteredComboBox<RefreshRate> getRefreshRates() {
        return slotRefreshRates;
    }

    /**
     * Replaces the items in the refresh rates combo box with the given rates. The previously selected rate is preserved
     * when it is still supported; otherwise the combo box falls back to the first (highest) rate. This is used to offer
     * only the refresh rates the slot's currently selected resolution supports.
     *
     * @param refreshRates
     *            - The array of refresh rates to populate the combo box with
     */
    public void setRefreshRates(RefreshRate[] refreshRates) {
        RefreshRate previouslySelected = (RefreshRate) slotRefreshRates.getSelectedItem();

        // Replacing the model leaves the registered action listeners attached so model updates still fire
        slotRefreshRates.setModel(new DefaultComboBoxModel<RefreshRate>(refreshRates));

        if (previouslySelected != null && Arrays.asList(refreshRates).contains(previouslySelected)) {
            slotRefreshRates.setSelectedItem(previouslySelected);
        }
    }

    /**
     * Gets the DPI scale percentages combo box of the slot.
     *
     * @return The DPI scale percentages combo box of the slot
     */
    public CenteredComboBox<Integer> getDpiScalePercentages() {
        return slotDpiScalePercentages;
    }

    /**
     * Replaces the items in the DPI scale percentages combo box with the given supported percentages. The previously
     * selected percentage is preserved when it is still supported; otherwise the combo box falls back to the first
     * (lowest) supported percentage. This is used to reflect the variable set of DPI scale percentages Windows supports
     * for the slot's currently selected resolution.
     *
     * @param dpiScalePercentages
     *            - The array of supported DPI scale percentages to populate the combo box with
     */
    public void setDpiScalePercentages(Integer[] dpiScalePercentages) {
        Integer previouslySelected = (Integer) slotDpiScalePercentages.getSelectedItem();

        // Replacing the model leaves the registered action listeners attached so model updates still fire
        slotDpiScalePercentages.setModel(new DefaultComboBoxModel<Integer>(dpiScalePercentages));

        if (previouslySelected != null && Arrays.asList(dpiScalePercentages).contains(previouslySelected)) {
            slotDpiScalePercentages.setSelectedItem(previouslySelected);
        }
    }

    /**
     * Gets the scaling modes combo box of the slot.
     *
     * @return The scaling modes combo box of the slot
     */
    public CenteredComboBox<String> getScalingModes() {
        return slotScalingModes;
    }

    /**
     * Gets the orientation modes combo box of the slot.
     *
     * @return The orientation modes combo box of the slot
     */
    public CenteredComboBox<String> getOrientationModes() {
        return slotOrientationModes;
    }

    /**
     * Gets the hot key of the slot.
     *
     * @return The hot key of the slot
     */
    public HotKeyLabel getHotKey() {
        return slotHotKey;
    }

    /**
     * Gets the clear hot key button of the slot.
     *
     * @return The clear hot key button of the slot
     */
    public Button getClearHotKeyButton() {
        return clearHotKeyButton;
    }

    /**
     * Gets the change hot key button of the slot.
     *
     * @return The change hot key button of the slot
     */
    public JButton getChangeHotKeyButton() {
        return slotChangeHotKeyButton;
    }

    /**
     * Gets the clear slot button of the slot.
     *
     * @return The clear slot button of the slot
     */
    public Button getClearSlotButton() {
        return clearSlotButton;
    }

    /**
     * Gets a list of buttons in the slot.
     *
     * @return A list of buttons in the slot
     */
    public List<Button> getButtons() {
        return buttons;
    }

    /**
     * Gets the components of the slot in the order of the slot table's columns.
     *
     * @return The components of the slot, in column order
     */
    public List<Component> getRowComponents() {
        return rowComponents;
    }

    /**
     * Shows or hides every component of the slot. A hidden slot stays in its panel, so its combo boxes are still
     * measured at the panel's display scale and keep sizing their columns.
     *
     * @param visible
     *            - Whether the slot is shown
     */
    public void setVisible(boolean visible) {
        for (Component rowComponent : rowComponents) {
            rowComponent.setVisible(visible);
        }
    }

}
