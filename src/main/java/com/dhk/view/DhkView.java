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
package com.dhk.view;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

import com.dhk.display.DisplayConfig;
import com.dhk.display.DisplayModeUtil;
import com.dhk.localization.Localizer;
import com.dhk.model.DhkModel;
import com.dhk.model.DisplayMode;
import com.dhk.model.HotKey;
import com.dhk.model.RefreshRate;
import com.dhk.model.Resolution;
import com.dhk.theme.IconColors;
import com.dhk.view.button.Button;
import com.dhk.view.button.ButtonProperties;
import com.dhk.view.button.NotificationButton;
import com.dhk.view.button.ThemeableButton;
import com.dhk.view.component.CenteredComboBox;
import com.dhk.window.WindowUtil;
import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.formdev.flatlaf.ui.FlatUIUtils;

/**
 * Defines the view for Display Hot Keys. The layout for the view components is defined here. View components are
 * initialized and arranged in a GridBag layout.
 *
 * @author Jonathan R. Miller
 */
public class DhkView implements IView {

    private DhkModel model;
    private JFrame frame;
    private JPanel mainPanel;
    private JPanel displayPanel;
    private JPanel menuPanel;
    private GridBagConstraints mainPanelConstraints;
    private JLabel selectedDisplayLabel;
    private CenteredComboBox<Integer> displayIds;
    private JLabel numberOfActiveSlotsLabel;
    private CenteredComboBox<Integer> numberOfActiveSlots;
    private Button additionalHotKeysButton;
    private Button globalSettingsButton;
    private NotificationButton aboutButton;
    private ThemeableButton themeButton;
    private JSeparator slotTableSeparator;
    private Button clearAllButton;
    private JLabel applySlotHeader;
    private JLabel resolutionHeader;
    private JLabel refreshRateHeader;
    private JLabel dpiScaleHeader;
    private JLabel scalingModeHeader;
    private JLabel orientationHeader;
    private JLabel hotKeyHeader;
    private JLabel clearHotKeyHeader;
    private JLabel changeHotKeyHeader;
    private JLabel clearSlotHeader;
    private CenteredComboBox<Integer> noDisplayIdsPlaceholder;
    private CenteredComboBox<Integer> noActiveSlotsPlaceholder;
    private boolean startMinimizedToTray;
    private DisplayConfig displayConfig;
    private List<Slot> slots;
    private List<Button> buttons;
    private int shownDisplayIndex;

    /**
     * Message key of the slot table's resolution column header, which the display info overlay reuses as a label.
     */
    static final String RESOLUTION_HEADER_KEY = "column.resolution";

    /**
     * Message key of the slot table's refresh rate column header, which the display info overlay reuses as a label.
     */
    static final String REFRESH_RATE_HEADER_KEY = "column.refreshRate";

    /**
     * Message key of the slot table's DPI scale column header, which the display info overlay reuses as a label.
     */
    static final String DPI_SCALE_HEADER_KEY = "column.dpiScale";

    /**
     * Message key of the slot table's scaling mode column header, which the display info overlay reuses as a label.
     */
    static final String SCALING_MODE_HEADER_KEY = "column.scalingMode";

    /**
     * Message key of the slot table's orientation column header, which the display info overlay reuses as a label.
     */
    static final String ORIENTATION_HEADER_KEY = "column.orientation";

    /**
     * Message key of each orientation mode's name, indexed by the orientation mode a slot stores.
     */
    private static final String[] ORIENTATION_MODE_KEYS = {"orientation.landscape", "orientation.portrait",
            "orientation.landscapeFlipped", "orientation.portraitFlipped"};

    /**
     * Message key of each scaling mode's name, indexed by the scaling mode a slot stores.
     */
    private static final String[] SCALING_MODE_KEYS = {"scalingMode.preserved", "scalingMode.stretched",
            "scalingMode.centered"};

    /**
     * Main panel row of the first slot, which sits below the top controls, the slot table separator, and the column
     * headers.
     */
    private static final int FIRST_SLOT_GRID_Y = 3;

    /**
     * Constructor for the {@link DhkView} class.
     *
     * @param model
     *            - The model for the application
     */
    public DhkView(DhkModel model) {
        this.model = model;

        // Disable logging for icons
        FlatSVGIcon.setLoggingEnabled(false);
    }

    @Override
    public Component getDefaultFocusComponent() {
        return selectedDisplayLabel;
    }

    /**
     * Initializes the view of the application. The first call creates the frame, and every later call rebuilds the
     * panels and view components inside that same frame, so a re-initialization never replaces the window on screen.
     */
    public void initView() {
        boolean firstBuild = (frame == null);

        /*
         * Decide the tray handoff before the frame is ever shown, so a frame bound for the tray is never flashed. Only
         * the launch hands off, since a rebuild never shows or hides the frame, and handing off again would hide a
         * dialog open from the tray along with its hidden owner and bring the tray icon back while that dialog shows
         */
        startMinimizedToTray = firstBuild && model.isMinimizeToTray();

        // Reset view state used by component initialization, so no rebuild keeps the components it replaced
        displayConfig = model.getDisplayConfig();
        slots = new ArrayList<>();
        buttons = new ArrayList<>();
        shownDisplayIndex = model.getSelectedDisplayIndex();

        if (firstBuild) {
            frame = new JFrame("Display Hot Keys");
            frame.setResizable(false);
            frame.setIconImage(Toolkit.getDefaultToolkit().getImage(getClass().getResource("/tray_icon.png")));
        }

        initPanels();
        initComponents();

        // The content scrolls when the frame is capped to a small display, and a press on empty space clears focus
        WindowUtil.setScrollingContent(frame, mainPanel, () -> getDefaultFocusComponent().requestFocusInWindow());

        // A rebuilt frame stays on screen, and the re-initialization re-fits it once every window is rebuilt
        if (firstBuild) {
            showNewFrame();
        }

        getDefaultFocusComponent().requestFocusInWindow();
    }

    /**
     * Re-initializes the view inside the existing frame, keeping the selected display. Any drop-down, confirmation, or
     * notice still open is closed first, since it would act on the state the re-initialization replaces.
     */
    public void reInitView() {
        // An open drop-down belongs to a combo box the rebuild replaces, so it closes rather than act on the old one
        MenuSelectionManager.defaultManager().clearSelectedPath();
        closeTransientDialogs();

        initView();
    }

    /**
     * Shows the active slots of the shown display and hides the inactive ones. Hidden slots stay in the main panel, so
     * their combo boxes keep sizing the columns and showing a slot never resizes a column.
     */
    public void showActiveSlots() {
        int numOfActiveSlots = model.getNumOfSlotsForDisplay(shownDisplayIndex);

        for (int slotIndex = 0; slotIndex < slots.size(); slotIndex++) {
            slots.get(slotIndex).setVisible(slotIndex < numOfActiveSlots);
        }
    }

    /**
     * Shows the saved settings of the given display in the slots in place of the shown display's, then refreshes the
     * frame. Nothing changes when the given display is already shown.
     *
     * @param displayIndex
     *            - The index of the display to show
     */
    public void showDisplay(int displayIndex) {
        if (displayIndex == shownDisplayIndex) {
            return;
        }

        shownDisplayIndex = displayIndex;
        fillSlots();

        WindowUtil.refitWindow(frame);
    }

    /**
     * Initializes all of the panels that will hold the view components.
     */
    private void initPanels() {
        mainPanel = new JPanel(new GridBagLayout());
        displayPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 8));
        menuPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 8));

        mainPanelConstraints = new GridBagConstraints();
        mainPanelConstraints.fill = GridBagConstraints.NONE;
        mainPanelConstraints.insets = new Insets(8, 8, 8, 8);
    }

    /**
     * Initializes the components and the initial selection for each interactive component.
     */
    private void initComponents() {
        /*
         * Every label and combo box takes the size of its own content, measured by the layout once the frame is on its
         * display, so it fits exactly in every language at every display scale
         */
        noDisplayIdsPlaceholder = new CenteredComboBox<>(new Integer[]{-1});
        noDisplayIdsPlaceholder.setEnabled(false);

        noActiveSlotsPlaceholder = new CenteredComboBox<>(new Integer[]{0});
        noActiveSlotsPlaceholder.setEnabled(false);

        selectedDisplayLabel = new JLabel(Localizer.getText("main.selectedDisplay"), SwingConstants.LEFT);

        displayIds = model.getNumOfConnectedDisplays() > 0
                ? new CenteredComboBox<>(generateDisplayIds())
                : noDisplayIdsPlaceholder;

        // Select the remembered display before the dependent components are added so the view is built for it directly
        if (model.getNumOfConnectedDisplays() > 0) {
            displayIds.setSelectedIndex(shownDisplayIndex);
        }

        numberOfActiveSlotsLabel = new JLabel(Localizer.getText("main.activeSlots"), SwingConstants.LEFT);

        numberOfActiveSlots = model.getNumOfConnectedDisplays() > 0
                ? new CenteredComboBox<>()
                : noActiveSlotsPlaceholder;

        ButtonProperties clearAllButtonProps = new ButtonProperties(Localizer.getText("main.clearAllSlots"),
                new Dimension(38, 21), 0.80f, 0.68f);
        clearAllButton = new Button("/clear_all.svg", IconColors.LIGHT_IDLE, IconColors.CLEAR, IconColors.DARK_IDLE,
                IconColors.CLEAR, clearAllButtonProps, true);

        ButtonProperties additionalHotKeysButtonProps = new ButtonProperties(
                Localizer.getText("main.additionalHotKeys"), new Dimension(42, 44), 0.80f, 0.68f);

        // The dialog shows the selected display's hot keys, so it has nothing to show while no display is connected
        additionalHotKeysButton = new Button("/additional_hot_keys.svg", IconColors.LIGHT_IDLE, IconColors.LIGHT_ACCENT,
                IconColors.DARK_IDLE, IconColors.DARK_ACCENT, additionalHotKeysButtonProps,
                model.getNumOfConnectedDisplays() > 0);

        ButtonProperties globalSettingsButtonProps = new ButtonProperties(Localizer.getText("main.globalSettings"),
                new Dimension(44, 44), 0.80f, 0.68f);
        globalSettingsButton = new Button("/global_settings.svg", IconColors.LIGHT_IDLE, IconColors.LIGHT_ACCENT,
                IconColors.DARK_IDLE, IconColors.DARK_ACCENT, globalSettingsButtonProps, true);

        ButtonProperties aboutButtonProps = new ButtonProperties(Localizer.getText("main.about"), new Dimension(44, 44),
                0.80f, 0.68f);
        aboutButton = new NotificationButton("/about.svg", "/about_notification.svg", IconColors.LIGHT_IDLE,
                IconColors.LIGHT_ACCENT, IconColors.DARK_IDLE, IconColors.DARK_ACCENT, aboutButtonProps, true);

        ButtonProperties themeButtonProps = new ButtonProperties(Localizer.getText("main.changeTheme"),
                new Dimension(44, 44), 0.80f, 0.68f);
        themeButton = new ThemeableButton("/light_mode.svg", "/dark_mode.svg", IconColors.LIGHT_IDLE, IconColors.SUN,
                IconColors.DARK_IDLE, IconColors.DARK_ACCENT, themeButtonProps, true, model.isDarkMode());

        buttons.add(clearAllButton);
        buttons.add(additionalHotKeysButton);
        buttons.add(globalSettingsButton);
        buttons.add(aboutButton);
        buttons.add(themeButton);

        slotTableSeparator = new JSeparator();

        // The headers above the slot buttons are empty, so those columns take the width of their buttons
        applySlotHeader = new JLabel("", SwingConstants.CENTER);
        makeLabelBold(applySlotHeader);

        // A column is as wide as its header or its widest combo box, whose width every combo box in it shares
        resolutionHeader = new JLabel(Localizer.getText(RESOLUTION_HEADER_KEY), SwingConstants.CENTER);
        makeLabelBold(resolutionHeader);

        refreshRateHeader = new JLabel(Localizer.getText(REFRESH_RATE_HEADER_KEY), SwingConstants.CENTER);
        makeLabelBold(refreshRateHeader);

        dpiScaleHeader = new JLabel(Localizer.getText(DPI_SCALE_HEADER_KEY), SwingConstants.CENTER);
        makeLabelBold(dpiScaleHeader);

        scalingModeHeader = new JLabel(Localizer.getText(SCALING_MODE_HEADER_KEY), SwingConstants.CENTER);
        makeLabelBold(scalingModeHeader);

        orientationHeader = new JLabel(Localizer.getText(ORIENTATION_HEADER_KEY), SwingConstants.CENTER);
        makeLabelBold(orientationHeader);

        hotKeyHeader = new JLabel(Localizer.getText("column.hotKey"), SwingConstants.CENTER);
        makeLabelBold(hotKeyHeader);

        clearHotKeyHeader = new JLabel("", SwingConstants.CENTER);
        makeLabelBold(clearHotKeyHeader);

        changeHotKeyHeader = new JLabel("", SwingConstants.CENTER);
        makeLabelBold(changeHotKeyHeader);

        clearSlotHeader = new JLabel("", SwingConstants.CENTER);
        makeLabelBold(clearSlotHeader);

        // Every display shares one set of slots, so a launch or rebuild never waits on the displays that are not shown
        if (model.getNumOfConnectedDisplays() > 0) {
            createSlots();
            fillSlots();
        }

        addNonSlotComponents();
        addSlots();
    }

    /**
     * Generates the combo box labels for the connected displays, using each display's Windows Display Settings number
     * so the labels match Windows, including the gaps Windows leaves for disconnected displays.
     *
     * @return The Windows display number of each connected display, in connected-display order
     */
    private Integer[] generateDisplayIds() {
        Integer[] displayIds = new Integer[model.getNumOfConnectedDisplays()];

        for (int displayIndex = 0; displayIndex < model.getNumOfConnectedDisplays(); displayIndex++) {
            displayIds[displayIndex] = model.getDisplayNumber(displayIndex);
        }

        return displayIds;
    }

    /**
     * Makes a specified JLabel use bold font.
     */
    private void makeLabelBold(JLabel label) {
        label.putClientProperty("FlatLaf.styleClass", "h4");
        label.putClientProperty("FlatLaf.style", "font: $h4.font");
        label.setFont(FlatUIUtils.nonUIResource(UIManager.getFont("h4.font")));
    }

    /**
     * Gets the name of each orientation mode in the selected language.
     *
     * @return The orientation mode names, indexed by the orientation mode a slot stores
     */
    static String[] getOrientationModeNames() {
        return Localizer.getTexts(ORIENTATION_MODE_KEYS);
    }

    /**
     * Gets the name of each scaling mode in the selected language.
     *
     * @return The scaling mode names, indexed by the scaling mode a slot stores
     */
    static String[] getScalingModeNames() {
        return Localizer.getTexts(SCALING_MODE_KEYS);
    }

    /**
     * Creates every slot, active or not, which one display after another shows its saved settings in.
     */
    private void createSlots() {
        // Every combo box in a column takes the width of the column's widest combo box, shown or hidden
        List<CenteredComboBox<?>> resolutionColumn = new ArrayList<>();
        List<CenteredComboBox<?>> refreshRateColumn = new ArrayList<>();
        List<CenteredComboBox<?>> dpiScaleColumn = new ArrayList<>();
        List<CenteredComboBox<?>> scalingModeColumn = new ArrayList<>();
        List<CenteredComboBox<?>> orientationColumn = new ArrayList<>();

        for (int slotIndex = 0; slotIndex < model.getMaxNumOfSlots(); slotIndex++) {
            Slot slot = new Slot(slotIndex);

            slot.getResolutions().joinColumn(resolutionColumn);
            slot.getRefreshRates().joinColumn(refreshRateColumn);
            slot.getDpiScalePercentages().joinColumn(dpiScaleColumn);
            slot.getScalingModes().joinColumn(scalingModeColumn);
            slot.getOrientationModes().joinColumn(orientationColumn);

            slots.add(slot);
        }
    }

    /**
     * Fills the number of active slots combo box and every slot with the saved settings of the shown display.
     */
    private void fillSlots() {
        String displayId = model.getDisplayId(shownDisplayIndex);

        DisplayMode[] landscapeDisplayModes = displayConfig.getLandscapeDisplayModes(displayId);
        DisplayMode[] portraitDisplayModes = displayConfig.getPortraitDisplayModes(displayId);

        Resolution[] landscapeResolutions = DisplayModeUtil.distinctResolutions(landscapeDisplayModes);
        Resolution[] portraitResolutions = DisplayModeUtil.distinctResolutions(portraitDisplayModes);

        String[] scalingModeNames = getScalingModeNames();
        String[] orientationModeNames = getOrientationModeNames();

        numberOfActiveSlots.setItems(generateNumOfSlotsValues(), model.getNumOfSlotsForDisplay(shownDisplayIndex));

        for (int slotIndex = 0; slotIndex < slots.size(); slotIndex++) {
            Slot slot = slots.get(slotIndex);
            int scalingMode = model.getSlot(shownDisplayIndex, slotIndex).getScalingMode();
            int orientationMode = model.getSlot(shownDisplayIndex, slotIndex).getOrientationMode();
            HotKey hotKey = model.getSlot(shownDisplayIndex, slotIndex).getHotKey();

            boolean landscapeOrientation = orientationMode == 0 || orientationMode == 2;
            DisplayMode[] displayModes = landscapeOrientation ? landscapeDisplayModes : portraitDisplayModes;
            Resolution[] resolutions = landscapeOrientation ? landscapeResolutions : portraitResolutions;
            DisplayMode slotDisplayMode = model.getSlot(shownDisplayIndex, slotIndex).getDisplayMode();

            // Offer only the DPI scale percentages Windows supports for the slot's stored resolution
            Integer[] dpiScalePercentages = displayConfig.getSupportedDpiScalePercentages(slotDisplayMode.width(),
                    slotDisplayMode.height());

            /*
             * Split the stored display mode across the resolution and refresh rate combo boxes, populating the refresh
             * rates from the stored resolution so only its supported rates are offered
             */
            Resolution slotResolution = slotDisplayMode.getResolution();

            slot.setSupportedDisplayModes(displayModes);
            slot.getResolutions().setItems(resolutions, slotResolution);
            slot.getRefreshRates().setItems(DisplayModeUtil.refreshRatesForResolution(displayModes, slotResolution),
                    slotDisplayMode.getRefreshRate());
            slot.getDpiScalePercentages().setItems(dpiScalePercentages,
                    model.getSlot(shownDisplayIndex, slotIndex).getDpiScalePercentage());
            slot.getScalingModes().setItems(scalingModeNames, scalingModeNames[scalingMode]);
            slot.getOrientationModes().setItems(orientationModeNames, orientationModeNames[orientationMode]);
            slot.getHotKey().setText(hotKey.getHotKeyString());
            slot.getClearHotKeyButton().setEnabled(!hotKey.getKeys().isEmpty());
        }

        showActiveSlots();
    }

    /**
     * Generates the array of number of active slots values.
     *
     * @return The array of number of active slots values
     */
    private Integer[] generateNumOfSlotsValues() {
        Integer[] numberOfSlots = new Integer[model.getMaxNumOfSlots()];

        for (int value = 1; value <= model.getMaxNumOfSlots(); value++) {
            numberOfSlots[value - 1] = value;
        }

        return numberOfSlots;
    }

    /**
     * Adds the labels and sub-panels to the main panel.
     */
    private void addNonSlotComponents() {
        displayPanel.add(selectedDisplayLabel);
        displayPanel.add(displayIds);
        displayPanel.add(numberOfActiveSlotsLabel);
        displayPanel.add(numberOfActiveSlots);

        menuPanel.add(additionalHotKeysButton);
        menuPanel.add(globalSettingsButton);
        menuPanel.add(aboutButton);
        menuPanel.add(themeButton);

        mainPanelConstraints.anchor = GridBagConstraints.WEST;
        mainPanelConstraints.gridwidth = 11;
        mainPanelConstraints.gridx = 0;
        mainPanelConstraints.gridy = 0;
        mainPanel.add(displayPanel, mainPanelConstraints);

        mainPanelConstraints.anchor = GridBagConstraints.EAST;
        mainPanel.add(menuPanel, mainPanelConstraints);

        mainPanelConstraints.anchor = GridBagConstraints.CENTER;
        mainPanelConstraints.fill = GridBagConstraints.HORIZONTAL;
        mainPanelConstraints.insets = new Insets(0, 8, 9, 8);
        mainPanelConstraints.gridy = 1;
        mainPanel.add(slotTableSeparator, mainPanelConstraints);

        mainPanelConstraints.fill = GridBagConstraints.NONE;
        mainPanelConstraints.insets = new Insets(8, 8, 8, 8);
        mainPanelConstraints.gridwidth = 1;
        mainPanelConstraints.gridy = 2;
        mainPanel.add(clearAllButton, mainPanelConstraints);

        mainPanelConstraints.gridx = 1;
        mainPanel.add(applySlotHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 2;
        mainPanel.add(resolutionHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 3;
        mainPanel.add(refreshRateHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 4;
        mainPanel.add(dpiScaleHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 5;
        mainPanel.add(scalingModeHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 6;
        mainPanel.add(orientationHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 7;
        mainPanel.add(hotKeyHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 8;
        mainPanel.add(clearHotKeyHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 9;
        mainPanel.add(changeHotKeyHeader, mainPanelConstraints);

        mainPanelConstraints.gridx = 10;
        mainPanel.add(clearSlotHeader, mainPanelConstraints);
    }

    /**
     * Adds every slot to the main panel, one row per slot.
     */
    private void addSlots() {
        mainPanelConstraints.anchor = GridBagConstraints.CENTER;
        mainPanelConstraints.gridwidth = 1;

        for (int slotIndex = 0; slotIndex < slots.size(); slotIndex++) {
            Slot slot = slots.get(slotIndex);
            List<Component> rowComponents = slot.getRowComponents();

            mainPanelConstraints.gridy = FIRST_SLOT_GRID_Y + slotIndex;

            for (int columnIndex = 0; columnIndex < rowComponents.size(); columnIndex++) {
                Component rowComponent = rowComponents.get(columnIndex);

                // The hot key outline stretches to the height of the row, so it matches the combo boxes beside it
                mainPanelConstraints.fill = (rowComponent == slot.getHotKey())
                        ? GridBagConstraints.VERTICAL
                        : GridBagConstraints.NONE;
                mainPanelConstraints.gridx = columnIndex;
                mainPanel.add(rowComponent, mainPanelConstraints);
            }
        }
    }

    /**
     * Packs the newly created frame and fits it to the default display, then shows it unless it is bound for the tray.
     */
    private void showNewFrame() {
        frame.pack();

        /*
         * Cap the packed size to the display's working area (reserving room for any needed scroll bars) before
         * computing the location, so the frame fits on screen immediately. The fit settles once the frame is on screen
         */
        WindowUtil.fitFrame(frame);

        /*
         * Make the frame visible after all components are added and the frame is packed. Showing the frame earlier can
         * cause transient artifacts (ghost copies) during repaint. A frame bound for the tray is never shown at all,
         * since showing and then hiding it flashes an unpainted window for as long as the tray takes to come up
         */
        if (startMinimizedToTray) {
            return;
        }

        frame.setVisible(true);

        // Showing alone cannot take the foreground at launch
        frame.toFront();
    }

    /**
     * Closes every confirmation and notice still open, each of which then reports that it closed unanswered. The frame
     * and the dialogs fitted like it are rebuilt in place instead, so they are left open.
     */
    private void closeTransientDialogs() {
        for (Window window : Window.getWindows()) {
            if (window instanceof JDialog && window.isShowing() && !WindowUtil.isFitted(window)) {
                window.dispose();
            }
        }
    }

    /**
     * Updates the DPI scale percentages of the specified slot to those Windows supports for its newly selected
     * resolution. A selected percentage that is no longer supported is replaced by the first (lowest) one.
     *
     * @param slotIndex
     *            - The index of the slot to update the DPI scale percentages for
     */
    public void updateSlotDpiScalePercentages(int slotIndex) {
        Resolution selectedResolution = (Resolution) getSlot(slotIndex).getResolutions().getSelectedItem();

        if (selectedResolution == null) {
            return;
        }

        Integer[] dpiScalePercentages = displayConfig.getSupportedDpiScalePercentages(selectedResolution.width(),
                selectedResolution.height());

        CenteredComboBox<Integer> slotDpiScalePercentages = getSlot(slotIndex).getDpiScalePercentages();
        slotDpiScalePercentages.setItems(dpiScalePercentages, slotDpiScalePercentages.getSelectedItem());
    }

    /**
     * Updates the refresh rates of the specified slot to those its newly selected resolution supports. A selected rate
     * that is no longer supported is replaced by the first (highest) one.
     *
     * @param slotIndex
     *            - The index of the slot to update the refresh rates for
     */
    public void updateSlotRefreshRates(int slotIndex) {
        Resolution selectedResolution = (Resolution) getSlot(slotIndex).getResolutions().getSelectedItem();

        if (selectedResolution == null) {
            return;
        }

        RefreshRate[] refreshRates = DisplayModeUtil
                .refreshRatesForResolution(getSlot(slotIndex).getSupportedDisplayModes(), selectedResolution);

        CenteredComboBox<RefreshRate> slotRefreshRates = getSlot(slotIndex).getRefreshRates();
        slotRefreshRates.setItems(refreshRates, slotRefreshRates.getSelectedItem());
    }

    /**
     * Gets the frame of the view.
     *
     * @return The frame of the view
     */
    public JFrame getFrame() {
        return frame;
    }

    /**
     * Gets whether the launch left the frame hidden for the tray, which means the tray still has to be brought up. A
     * rebuild never does, since it leaves the frame and the tray exactly as they were.
     *
     * @return True if the frame was never shown because it starts minimized to the tray, false otherwise
     */
    public boolean isStartMinimizedToTray() {
        return startMinimizedToTray;
    }

    /**
     * Gets the display IDs combo box.
     *
     * @return The combo box for the current display ID in the view
     */
    public CenteredComboBox<Integer> getDisplayIds() {
        return displayIds;
    }

    /**
     * Gets the number of active slots combo box of the shown display.
     *
     * @return The number of active slots combo box
     */
    public CenteredComboBox<Integer> getNumberOfActiveSlots() {
        return numberOfActiveSlots;
    }

    /**
     * Gets the additional hot keys button.
     *
     * @return The additional hot keys button
     */
    public Button getAdditionalHotKeysButton() {
        return additionalHotKeysButton;
    }

    /**
     * Gets the global settings button.
     *
     * @return The global settings button
     */
    public Button getGlobalSettingsButton() {
        return globalSettingsButton;
    }

    /**
     * Gets the about button.
     *
     * @return The about button
     */
    public NotificationButton getAboutButton() {
        return aboutButton;
    }

    /**
     * Gets the theme button.
     *
     * @return The theme button
     */
    public ThemeableButton getThemeButton() {
        return themeButton;
    }

    /**
     * Gets the clear all button.
     *
     * @return The clear all button
     */
    public Button getClearAllButton() {
        return clearAllButton;
    }

    /**
     * Gets the list of buttons shown in the view, which are the toolbar buttons and the buttons of the shown display's
     * active slots.
     *
     * @return The list of buttons shown in the view
     */
    public List<Button> getButtons() {
        List<Button> shownButtons = new ArrayList<>(buttons);

        if (model.getNumOfConnectedDisplays() > 0) {
            for (int slotIndex = 0; slotIndex < model.getNumOfSlotsForDisplay(shownDisplayIndex); slotIndex++) {
                shownButtons.addAll(getSlot(slotIndex).getButtons());
            }
        }

        return shownButtons;
    }

    /**
     * Gets the number of slots in the view, active or not, which is 0 while no display is connected.
     *
     * @return The number of slots in the view
     */
    public int getNumOfSlots() {
        return slots.size();
    }

    /**
     * Gets the specified slot, which shows the saved settings of the shown display.
     *
     * @param slotIndex
     *            - The index of the slot to get
     *
     * @return The specified slot
     */
    public Slot getSlot(int slotIndex) {
        return slots.get(slotIndex);
    }

}
