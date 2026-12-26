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
package com.dhk.view.dialog;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.EnumMap;
import java.util.Map;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.SwingConstants;

import com.dhk.localization.Localizer;
import com.dhk.model.DhkModel;
import com.dhk.model.DisplayAction;
import com.dhk.view.DhkView;
import com.dhk.view.component.HotKeyRow;

/**
 * Shows an "Additional Hot Keys" dialog over the darkened main frame, holding the hot keys of the selected display that
 * do more than apply a slot.
 *
 * @author Jonathan R. Miller
 */
public class AdditionalHotKeysDialog extends OverlayDialog {

    private DhkModel model;
    private int displayIndex;
    private JPanel displayPanel;
    private JLabel displaySectionLabel;
    private JSeparator displaySeparator;
    private Map<DisplayAction, HotKeyRow> actionHotKeyRows;
    private boolean controlsEnabled;

    /**
     * Visible space between neighboring components across a row, half of which sits on each side of a component, so the
     * table lines up with the hot key table of the Global Settings dialog.
     */
    private static final int COMPONENT_GAP = 16;

    /**
     * Visible space above the display's section and below its last row.
     */
    private static final int SECTION_GAP = 24;

    /**
     * Space a heading's text leaves inside the label, which already counts toward the gap above it and is subtracted
     * from the inset there.
     */
    private static final int INNER_PADDING = 2;

    /**
     * Constructor for the {@link AdditionalHotKeysDialog} class.
     *
     * @param model
     *            - The model for the application
     * @param view
     *            - The view for the application, whose selected display the dialog shows the hot keys of
     */
    public AdditionalHotKeysDialog(DhkModel model, DhkView view) {
        super(view, Localizer.getText("additionalHotKeys.title"));
        this.model = model;
        this.displayIndex = view.getDisplayIds().getSelectedIndex();
        this.controlsEnabled = true;

        // Created up front so a controller can attach its listeners before the dialog is shown
        initComponents(view);
    }

    /**
     * Shows an "Additional Hot Keys" dialog on the AWT event dispatching thread.
     *
     * @param onCloseAction
     *            - The action to run when the dialog closes (not required)
     * @param reopenAction
     *            - The action that shows the dialog again, which a re-initialization runs to rebuild it in its window
     */
    public void showAdditionalHotKeysDialog(Runnable onCloseAction, Runnable reopenAction) {
        showDialog(onCloseAction, reopenAction);
    }

    @Override
    public Component getDefaultFocusComponent() {
        return displayPanel;
    }

    @Override
    protected void buildContent(JDialog dialog, JPanel contentPanel) {
        contentPanel.setLayout(new GridBagLayout());

        // No display is connected for a moment while displays change, which leaves no hot keys to show
        if (displayIndex >= 0) {
            addComponents();
        }

        GridBagConstraints contentConstraints = new GridBagConstraints();
        contentConstraints.insets = new Insets(0, 20, 0, 20);
        contentPanel.add(displayPanel, contentConstraints);
    }

    @Override
    protected boolean canClose() {
        // Ignore the title-bar close while a hot key is being recorded, so the recording always finishes
        return controlsEnabled;
    }

    /**
     * Gets the index of the display whose hot keys the dialog shows.
     *
     * @return The index of the display, or -1 when no display is connected
     */
    public int getDisplayIndex() {
        return displayIndex;
    }

    /**
     * Gets the row of the display's hot key for the given action.
     *
     * @param action
     *            - The action of the hot key
     *
     * @return The hot key row of the given action
     */
    public HotKeyRow getActionHotKeyRow(DisplayAction action) {
        return actionHotKeyRows.get(action);
    }

    /**
     * Enables or disables the dialog's window and every control in it, which is done while a hot key is being recorded
     * so nothing can be pressed or closed partway through. Each Clear Hot Key button is only enabled while its hot key
     * is set.
     *
     * @param enabled
     *            - Whether the window and its controls should be enabled
     */
    public void setControlsEnabled(boolean enabled) {
        controlsEnabled = enabled;

        for (DisplayAction action : DisplayAction.values()) {
            actionHotKeyRows.get(action).setControlsEnabled(enabled,
                    !model.getActionHotKey(displayIndex, action).getKeys().isEmpty());
        }

        setWindowEnabled(enabled);
    }

    /**
     * Initializes components for an additional hot keys dialog, with one row of hot key controls per action.
     *
     * @param view
     *            - The view for the application, whose selected display names the section
     */
    private void initComponents(DhkView view) {
        // The panel exists even without a display, so it can always take the focus off the dialog's controls
        displayPanel = new JPanel(new GridBagLayout());

        displaySectionLabel = new JLabel(
                Localizer.format("additionalHotKeys.display", view.getDisplayIds().getSelectedItem()),
                SwingConstants.LEFT);
        displaySectionLabel.putClientProperty("FlatLaf.styleClass", "h4");

        displaySeparator = new JSeparator();

        // Without a display there is no hot key, so the rows are built empty and never shown
        boolean displayConnected = displayIndex >= 0;

        actionHotKeyRows = new EnumMap<>(DisplayAction.class);

        for (DisplayAction action : DisplayAction.values()) {
            HotKeyRow hotKeyRow = new HotKeyRow(rowLabelKey(action),
                    displayConnected ? model.getActionHotKey(displayIndex, action) : null);

            actionHotKeyRows.put(action, hotKeyRow);
        }
    }

    /**
     * Gets the message key of the label of an action's hot key row, which names the action for the selected display.
     *
     * @param action
     *            - The action of the hot key row
     *
     * @return The message key of the row's label
     */
    private String rowLabelKey(DisplayAction action) {
        return switch (action) {
            case TOGGLE_HDR -> "additionalHotKeys.toggleHdr";
            case INCREASE_DPI_SCALE -> "additionalHotKeys.increaseDpiScale";
            case DECREASE_DPI_SCALE -> "additionalHotKeys.decreaseDpiScale";
        };
    }

    /**
     * Adds the display's heading, its separator, and a row of hot key controls per action to the display panel.
     */
    private void addComponents() {
        // Each component takes part of the gap on each side, so neighboring components always sit the full gap apart
        int leadingInset = COMPONENT_GAP / 2;
        int trailingInset = COMPONENT_GAP - leadingInset;

        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(SECTION_GAP - INNER_PADDING, leadingInset, 8, trailingInset);
        displayPanel.add(displaySectionLabel, constraints);

        constraints.gridy = 1;
        constraints.anchor = GridBagConstraints.CENTER;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(0, leadingInset, 0, trailingInset);
        displayPanel.add(displaySeparator, constraints);

        // The rows form their own table, so a long hot key widens only the table and the heading stays flush with it
        JPanel hotKeysPanel = new JPanel(new GridBagLayout());

        Insets hotKeyRowInsets = new Insets(leadingInset, leadingInset, trailingInset, trailingInset);

        // The hot key outline is drawn at its own edge, so the whole gap below the last row comes from its inset
        Insets lastHotKeyRowInsets = new Insets(leadingInset, leadingInset, SECTION_GAP, trailingInset);
        DisplayAction[] actions = DisplayAction.values();

        for (int actionIndex = 0; actionIndex < actions.length; actionIndex++) {
            Insets rowInsets = (actionIndex < actions.length - 1) ? hotKeyRowInsets : lastHotKeyRowInsets;

            actionHotKeyRows.get(actions[actionIndex]).addTo(hotKeysPanel, actionIndex, rowInsets);
        }

        constraints.gridy = 2;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.fill = GridBagConstraints.NONE;
        constraints.insets = new Insets(0, 0, 0, 0);
        displayPanel.add(hotKeysPanel, constraints);
    }

}
