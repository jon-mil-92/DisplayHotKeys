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
package com.dhk.view.component;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.Window;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import com.dhk.localization.Localizer;
import com.dhk.model.HotKey;
import com.dhk.theme.IconColors;
import com.dhk.view.button.Button;
import com.dhk.view.button.ButtonProperties;
import com.dhk.view.button.ChangeHotKeyButton;
import com.dhk.window.WindowUtil;

/**
 * One row of a dialog's hot key table, holding the hot key's name, the hot key itself, and the buttons that clear it
 * and record a new one.
 *
 * @author Jonathan R. Miller
 */
public class HotKeyRow {

    private JLabel nameLabel;
    private HotKeyLabel hotKeyLabel;
    private Button clearHotKeyButton;
    private JButton changeHotKeyButton;

    /**
     * Constructor for the {@link HotKeyRow} class.
     *
     * @param labelKey
     *            - The message key of the hot key's name, which with ".tooltip" added is the key of its tooltip
     * @param hotKey
     *            - The hot key the row starts out showing, or null when there is no hot key to show
     */
    public HotKeyRow(String labelKey, HotKey hotKey) {
        boolean hotKeySet = hotKey != null && hotKey.getKeys().size() > 0;

        nameLabel = new JLabel(Localizer.getText(labelKey), SwingConstants.LEFT);
        new LightweightTooltip(nameLabel).setText(Localizer.getText(labelKey + ".tooltip"));

        hotKeyLabel = new HotKeyLabel((hotKey != null) ? hotKey.getHotKeyString() : "");

        ButtonProperties clearHotKeyButtonProps = new ButtonProperties(Localizer.getText("hotKey.clear"),
                new Dimension(18, 20), 0.70f, 0.60f);
        clearHotKeyButton = new Button("/clear_hot_key.svg", IconColors.LIGHT_IDLE, IconColors.CLEAR,
                IconColors.DARK_IDLE, IconColors.CLEAR, clearHotKeyButtonProps, hotKeySet);

        changeHotKeyButton = new ChangeHotKeyButton();
    }

    /**
     * Adds the row to the given hot key table in columns 0 to 3, so the rows of a table line up column by column.
     *
     * @param panel
     *            - The panel holding the hot key table
     * @param gridy
     *            - The table row to add the row to
     * @param insets
     *            - The space around each component of the row
     */
    public void addTo(JPanel panel, int gridy, Insets insets) {
        addComponent(panel, nameLabel, 0, gridy, GridBagConstraints.WEST, GridBagConstraints.NONE, insets);
        addComponent(panel, hotKeyLabel, 1, gridy, GridBagConstraints.CENTER, GridBagConstraints.VERTICAL, insets);
        addComponent(panel, clearHotKeyButton, 2, gridy, GridBagConstraints.CENTER, GridBagConstraints.NONE, insets);
        addComponent(panel, changeHotKeyButton, 3, gridy, GridBagConstraints.CENTER, GridBagConstraints.NONE, insets);
    }

    /**
     * Gets the button that starts recording a new hot key.
     *
     * @return The Change Hot Key button
     */
    public JButton getChangeHotKeyButton() {
        return changeHotKeyButton;
    }

    /**
     * Gets the button that clears the hot key.
     *
     * @return The Clear Hot Key button
     */
    public Button getClearHotKeyButton() {
        return clearHotKeyButton;
    }

    /**
     * Shows the given text as the hot key, resizing the window holding the row to fit the text within its display while
     * that window is showing.
     *
     * @param hotKeyText
     *            - The text of the hot key
     */
    public void setHotKeyText(String hotKeyText) {
        hotKeyLabel.setText(hotKeyText);

        Window window = SwingUtilities.getWindowAncestor(hotKeyLabel);

        if (window != null && window.isShowing()) {
            WindowUtil.refitWindow(window);
        }
    }

    /**
     * Sets whether the hot key is being recorded, which outlines it in the theme's focus color.
     *
     * @param recording
     *            - Whether the hot key is being recorded
     */
    public void setRecording(boolean recording) {
        hotKeyLabel.setRecording(recording);
    }

    /**
     * Enables or disables the row's buttons, which is done while any hot key is being recorded. The Clear Hot Key
     * button is only enabled while the hot key is set.
     *
     * @param enabled
     *            - Whether the buttons should be enabled
     * @param hotKeySet
     *            - Whether the hot key is set
     */
    public void setControlsEnabled(boolean enabled, boolean hotKeySet) {
        changeHotKeyButton.setEnabled(enabled);
        clearHotKeyButton.setEnabled(enabled && hotKeySet);

        // A button re-enabled under the cursor gets no mouseEntered, so restore rollover from the pointer
        if (enabled && changeHotKeyButton.isShowing()) {
            changeHotKeyButton.getModel().setRollover(changeHotKeyButton.getMousePosition() != null);
        }
    }

    /**
     * Adds one of the row's components to the hot key table at the given cell, with its own alignment and fill.
     *
     * @param panel
     *            - The panel holding the hot key table
     * @param component
     *            - The component to add
     * @param gridx
     *            - The column the component is in
     * @param gridy
     *            - The row the component is in
     * @param anchor
     *            - Where the component sits within its cell
     * @param fill
     *            - How the component stretches to fill its cell
     * @param insets
     *            - The space around the component
     */
    private void addComponent(JPanel panel, Component component, int gridx, int gridy, int anchor, int fill,
            Insets insets) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = gridx;
        constraints.gridy = gridy;
        constraints.anchor = anchor;
        constraints.fill = fill;
        constraints.insets = insets;

        panel.add(component, constraints);
    }

}
