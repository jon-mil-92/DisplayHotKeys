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

import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import com.dhk.controller.button.DonateButtonController;
import com.dhk.localization.Localizer;
import com.dhk.main.UpdateChecker;
import com.dhk.main.VersionRetriever;
import com.dhk.theme.IconColors;
import com.dhk.theme.IconLoader;
import com.dhk.view.DhkView;

/**
 * Shows an "About Display Hot Keys" dialog over the darkened main frame, with the version, the original developer, and
 * the legal notices.
 *
 * @author Jonathan R. Miller
 */
public class AboutDialog extends OverlayDialog {

    private UpdateChecker updateChecker;
    private GridBagLayout mainLayout;
    private GridBagConstraints mainConstraints;
    private JPanel buttonPanel;
    private GridBagLayout buttonPanelLayout;
    private GridBagConstraints buttonPanelConstraints;
    private JPanel infoPanel;
    private GridBagLayout infoPanelLayout;
    private GridBagConstraints infoPanelConstraints;
    private JLabel versionSectionLabel;
    private JSeparator versionSeparator;
    private JLabel versionLabel;
    private JLabel latestVersionLabel;
    private JLabel versionStatusLabel;
    private JLabel developerSectionLabel;
    private JSeparator developerSeparator;
    private JLabel developedByLabel;
    private JLabel legalSectionLabel;
    private JSeparator legalSeparator;
    private JLabel legalNoticesLabel;
    private JButton licenseButton;
    private JButton donateButton;
    private JButton releasesButton;
    private String latestVersion;

    /**
     * Appropriate Legal Notices the GNU General Public License requires the app to display, including the notice the
     * additional terms require word for word, so they stay in English in every language like the license itself.
     */
    private static final String LEGAL_NOTICES = "<html><body style='width: 320px'>Copyright © 2024-2026 Jonathan R. "
            + "Miller<br><br>Display Hot Keys is free software. You may redistribute it and modify it under the terms "
            + "of version 3 of the GNU General Public License, together with the additional terms under section 7 of "
            + "that License.<br><br>Display Hot Keys comes with ABSOLUTELY NO WARRANTY, to the extent permitted by "
            + "applicable law.<br><br>Modified versions are not endorsed by Jonathan R. Miller, who is not responsible "
            + "or liable for them.<br><br>Select License to view the GNU General Public License and the additional "
            + "terms.</body></html>";

    /**
     * Domain of the GitHub releases link.
     */
    private static final String GITHUB_DOMAIN = "https://github.com";

    /**
     * Path of the application's GitHub releases page.
     */
    private static final String RELEASES_PATH = "/jon-mil-92/DisplayHotKeys/releases";

    /**
     * Link the releases button opens.
     */
    private static final String RELEASES_LINK = GITHUB_DOMAIN + RELEASES_PATH;

    /**
     * Visible space above the first section, between sections, and below the buttons.
     */
    private static final int SECTION_GAP = 24;

    /**
     * Space a label's text or a button's border leaves inside the component, which already counts toward a visible gap
     * and is subtracted from the inset beside it.
     */
    private static final int INNER_PADDING = 2;

    /**
     * Space above and below the newer version inside its badge. The current version gets the same, so its line is as
     * tall before the badge shows.
     */
    private static final int BADGE_VERTICAL_PADDING = 1;

    /**
     * Scale of the version icons, which cancels the look and feel's own scale so one icon unit is one pixel.
     */
    private static final float ICON_SCALE = 0.80f;

    /**
     * Constructor for the {@link AboutDialog} class.
     *
     * @param view
     *            - The view for the application
     * @param updateChecker
     *            - The checker that resolves the latest version
     */
    public AboutDialog(DhkView view, UpdateChecker updateChecker) {
        super(view, Localizer.getText("about.title"));

        this.updateChecker = updateChecker;
    }

    /**
     * Shows an "About Display Hot Keys" dialog on the AWT event dispatching thread.
     *
     * @param onCloseAction
     *            - The action to run when the dialog closes (not required)
     */
    public void showAboutDialog(Runnable onCloseAction) {
        // A re-initialization rebuilds the dialog without coming through here, so only the user's open looks it up
        updateChecker.findLatestVersion(new Consumer<String>() {
            @Override
            public void accept(String resolvedVersion) {
                latestVersion = resolvedVersion;
                showLatestVersion();
            }
        });

        showDialog(onCloseAction);
    }

    @Override
    public Component getDefaultFocusComponent() {
        return versionLabel;
    }

    @Override
    protected void buildContent(JDialog aboutDialog, JPanel contentPanel) {
        initAboutPanels(contentPanel);
        initAboutComponents();
        initAboutComponentListeners(aboutDialog);
        addAboutComponents(contentPanel);
    }

    /**
     * Initializes panels for an about dialog.
     *
     * @param contentPanel
     *            - The dialog's scrolling content panel to lay the sections out in
     */
    private void initAboutPanels(JPanel contentPanel) {
        mainLayout = new GridBagLayout();
        contentPanel.setLayout(mainLayout);

        mainConstraints = new GridBagConstraints();
        mainConstraints.insets = new Insets(0, 20, 0, 20);
        mainConstraints.anchor = GridBagConstraints.CENTER;
        mainConstraints.gridwidth = 1;

        buttonPanel = new JPanel();
        buttonPanelLayout = new GridBagLayout();
        buttonPanel.setLayout(buttonPanelLayout);

        buttonPanelConstraints = new GridBagConstraints();
        buttonPanelConstraints.anchor = GridBagConstraints.CENTER;
        buttonPanelConstraints.gridwidth = 1;

        infoPanel = new JPanel();
        infoPanelLayout = new GridBagLayout();
        infoPanel.setLayout(infoPanelLayout);

        infoPanelConstraints = new GridBagConstraints();
    }

    /**
     * Initializes components for an about dialog.
     */
    private void initAboutComponents() {
        versionSectionLabel = new JLabel(Localizer.getText("about.version"), SwingConstants.LEFT);
        versionSectionLabel.putClientProperty("FlatLaf.styleClass", "h4");
        versionSeparator = new JSeparator();

        String versionText = VersionRetriever.getVersion();

        if (VersionRetriever.UNKNOWN_VERSION.equals(versionText)) {
            versionText = Localizer.getText("about.unknownVersion");
        }

        versionLabel = new JLabel(versionText, SwingConstants.LEFT);
        versionLabel.setBorder(BorderFactory.createEmptyBorder(BADGE_VERTICAL_PADDING, INNER_PADDING,
                BADGE_VERTICAL_PADDING, INNER_PADDING));

        // The arrow to a newer version follows the text, and the look and feel scales the gap between them
        versionLabel.setHorizontalTextPosition(SwingConstants.LEFT);
        versionLabel.setIconTextGap(6);

        latestVersionLabel = new JLabel();
        latestVersionLabel
                .setBorder(BorderFactory.createEmptyBorder(BADGE_VERTICAL_PADDING, 8, BADGE_VERTICAL_PADDING, 8));
        latestVersionLabel.putClientProperty("FlatLaf.style", "arc: 999");
        latestVersionLabel.setBackground(IconColors.APPLY);
        latestVersionLabel.setForeground(Color.WHITE);
        latestVersionLabel.setVisible(false);

        versionStatusLabel = new JLabel();
        versionStatusLabel.setIconTextGap(5);
        showLatestVersion();

        developerSectionLabel = new JLabel(Localizer.getText("about.originalDeveloper"), SwingConstants.LEFT);
        developerSectionLabel.putClientProperty("FlatLaf.styleClass", "h4");
        developerSeparator = new JSeparator();

        developedByLabel = new JLabel("Jonathan R. Miller", SwingConstants.LEFT);

        legalSectionLabel = new JLabel(Localizer.getText("about.legalNotices"), SwingConstants.LEFT);
        legalSectionLabel.putClientProperty("FlatLaf.styleClass", "h4");
        legalSeparator = new JSeparator();

        legalNoticesLabel = new JLabel(LEGAL_NOTICES, SwingConstants.LEFT);

        licenseButton = new JButton(Localizer.getText("about.license"));
        licenseButton.setFocusPainted(false);
        donateButton = new JButton(Localizer.getText("about.donate"));
        donateButton.setFocusPainted(false);
        releasesButton = new JButton(Localizer.getText("about.releases"));
        releasesButton.setFocusPainted(false);
    }

    /**
     * Shows how the current version compares to the latest one, which a dialog rebuilt by a re-initialization reuses
     * rather than looking it up again. An unknown current version cannot be compared, so it gets no status.
     */
    private void showLatestVersion() {
        // The check can finish before the labels are built, which then show the result as they are built
        if (versionStatusLabel == null) {
            return;
        }

        String currentVersion = VersionRetriever.getVersion();

        if (latestVersion == null) {
            showVersionStatus("/status_checking.svg", IconColors.LIGHT_ACCENT, IconColors.DARK_ACCENT,
                    "about.checkingForUpdates");
        } else if (VersionRetriever.UNKNOWN_VERSION.equals(latestVersion)) {
            showVersionStatus("/status_warning.svg", IconColors.SUN, IconColors.SUN, "about.latestVersionUnknown");
        } else if (VersionRetriever.UNKNOWN_VERSION.equals(currentVersion)) {
            versionStatusLabel.setIcon(null);
            versionStatusLabel.setText(null);
            showLatestVersionBadge();
        } else if (UpdateChecker.isNewerVersion(latestVersion, currentVersion)) {
            showVersionStatus("/status_update.svg", IconColors.APPLY, IconColors.APPLY, "about.updateAvailable");
            showLatestVersionBadge();
        } else {
            showVersionStatus("/status_current.svg", IconColors.APPLY, IconColors.APPLY, "about.upToDate");
        }
    }

    /**
     * Shows a status with its icon at the right end of the version line.
     *
     * @param iconPath
     *            - The path to the black icon resource of the status
     * @param lightColor
     *            - The color of the icon in the light theme
     * @param darkColor
     *            - The color of the icon in the dark theme
     * @param textKey
     *            - The message key of the status text
     */
    private void showVersionStatus(String iconPath, Color lightColor, Color darkColor, String textKey) {
        versionStatusLabel.setIcon(IconLoader.getSvgIcon(iconPath, ICON_SCALE, lightColor, darkColor));
        versionStatusLabel.setText(Localizer.getText(textKey));
    }

    /**
     * Shows the latest version in a badge beside the current one, with an arrow between them.
     */
    private void showLatestVersionBadge() {
        Color arrowColor = UIManager.getColor("Label.disabledForeground");
        versionLabel.setIcon(IconLoader.getSvgIcon("/version_arrow.svg", ICON_SCALE, arrowColor, arrowColor));

        latestVersionLabel.setText(latestVersion);
        latestVersionLabel.setVisible(true);
    }

    /**
     * Initializes listeners for the components in an about dialog.
     *
     * @param aboutDialog
     *            - The about dialog that owns the license dialog its License button opens
     */
    private void initAboutComponentListeners(JDialog aboutDialog) {
        licenseButton.addActionListener(createLicenseActionListener(aboutDialog));
        releasesButton.addActionListener(createReleasesActionListener());

        // The donation provider lives entirely in this controller, so switching providers never touches the dialog
        DonateButtonController donateButtonController = new DonateButtonController(this, donateButton);
        donateButtonController.initController();
        donateButtonController.initListeners();
    }

    /**
     * Creates an action listener that shows the bundled license text in its own dialog over the darkened about dialog.
     *
     * @param aboutDialog
     *            - The about dialog that owns the license dialog and is darkened while the license is open
     *
     * @return An action listener that shows the license dialog
     */
    private ActionListener createLicenseActionListener(JDialog aboutDialog) {
        return new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                // The modal grabs input before a mouse-exit fires, so clear the button's rollover highlight first
                licenseButton.getModel().setRollover(false);
                getDefaultFocusComponent().requestFocusInWindow();

                // Defer the modal show so the button finishes its mouse-release repaint before the modal blocks
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        // The modal license blocks until closed, so the darkening lasts exactly while it is open
                        Component darkeningGlassPane = createDarkeningGlassPane();
                        aboutDialog.setGlassPane(darkeningGlassPane);

                        darkeningGlassPane.setVisible(true);
                        new LicenseDialog(aboutDialog).showLicenseDialog();
                        darkeningGlassPane.setVisible(false);
                    }
                });
            }
        };
    }

    /**
     * Creates an action listener that opens the releases link.
     *
     * @return An action listener that opens the releases link
     */
    private ActionListener createReleasesActionListener() {
        return new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openLinkButtonAction(RELEASES_LINK);
            }
        };
    }

    /**
     * Opens up a link in the user's default web browser.
     *
     * @param link
     *            - The link to open
     */
    private void openLinkButtonAction(String link) {
        getDefaultFocusComponent().requestFocusInWindow();

        try {
            Desktop.getDesktop().browse(new URI(link));
        } catch (IOException | URISyntaxException e) {
            e.printStackTrace();
        }
    }

    /**
     * Adds components to an about dialog.
     *
     * @param contentPanel
     *            - The dialog's scrolling content panel to add the sections to
     */
    private void addAboutComponents(JPanel contentPanel) {
        // An edge adds no padding of its own, so only the padding of the text or button beside it counts toward the gap
        int edgeInset = SECTION_GAP - INNER_PADDING;

        // A heading below text has padding on both sides of its gap, so both are taken out of its inset
        int sectionInset = SECTION_GAP - 2 * INNER_PADDING;

        // The buttons sit below text, so the text's padding and the buttons' border padding both count toward the gap
        buttonPanelConstraints.insets = new Insets(sectionInset, 8, edgeInset, 8);

        buttonPanelConstraints.gridx = 0;
        buttonPanelConstraints.gridy = 0;
        buttonPanel.add(licenseButton, buttonPanelConstraints);

        buttonPanelConstraints.gridx = 1;
        buttonPanelConstraints.gridy = 0;
        buttonPanel.add(donateButton, buttonPanelConstraints);

        buttonPanelConstraints.gridx = 2;
        buttonPanelConstraints.gridy = 0;
        buttonPanel.add(releasesButton, buttonPanelConstraints);

        addInfo(infoPanel, infoPanelConstraints, versionSectionLabel, 0, 0, 3, GridBagConstraints.WEST,
                GridBagConstraints.NONE, new Insets(edgeInset, 8, 4, 8));
        addInfo(infoPanel, infoPanelConstraints, versionSeparator, 0, 1, 3, GridBagConstraints.CENTER,
                GridBagConstraints.HORIZONTAL, new Insets(0, 8, 4, 8));
        addInfo(infoPanel, infoPanelConstraints, versionLabel, 0, 2, 1, GridBagConstraints.WEST,
                GridBagConstraints.NONE, new Insets(4 - BADGE_VERTICAL_PADDING, 8, 0, 0));
        addInfo(infoPanel, infoPanelConstraints, latestVersionLabel, 1, 2, 1, GridBagConstraints.WEST,
                GridBagConstraints.NONE, new Insets(4 - BADGE_VERTICAL_PADDING, 6, 0, 0));

        // The status takes all the spare width, so it ends where the separator does
        infoPanelConstraints.weightx = 1;
        addInfo(infoPanel, infoPanelConstraints, versionStatusLabel, 2, 2, 1, GridBagConstraints.EAST,
                GridBagConstraints.NONE, new Insets(4 - BADGE_VERTICAL_PADDING, 16, 0, 8));
        infoPanelConstraints.weightx = 0;

        addInfo(infoPanel, infoPanelConstraints, developerSectionLabel, 0, 3, 3, GridBagConstraints.WEST,
                GridBagConstraints.NONE, new Insets(sectionInset - BADGE_VERTICAL_PADDING, 8, 4, 8));
        addInfo(infoPanel, infoPanelConstraints, developerSeparator, 0, 4, 3, GridBagConstraints.CENTER,
                GridBagConstraints.HORIZONTAL, new Insets(0, 8, 4, 8));
        addInfo(infoPanel, infoPanelConstraints, developedByLabel, 0, 5, 3, GridBagConstraints.WEST,
                GridBagConstraints.NONE, new Insets(4, 8, 0, 8));

        addInfo(infoPanel, infoPanelConstraints, legalSectionLabel, 0, 6, 3, GridBagConstraints.WEST,
                GridBagConstraints.NONE, new Insets(sectionInset, 8, 4, 8));
        addInfo(infoPanel, infoPanelConstraints, legalSeparator, 0, 7, 3, GridBagConstraints.CENTER,
                GridBagConstraints.HORIZONTAL, new Insets(0, 8, 4, 8));
        addInfo(infoPanel, infoPanelConstraints, legalNoticesLabel, 0, 8, 3, GridBagConstraints.WEST,
                GridBagConstraints.NONE, new Insets(4, 8, 0, 8));

        mainConstraints.gridx = 0;
        mainConstraints.gridy = 0;
        mainConstraints.fill = GridBagConstraints.HORIZONTAL;
        contentPanel.add(infoPanel, mainConstraints);

        mainConstraints.gridx = 0;
        mainConstraints.gridy = 1;
        mainConstraints.fill = GridBagConstraints.NONE;
        contentPanel.add(buttonPanel, mainConstraints);
    }

    /**
     * Adds a component to the given panel at the given grid cell, with its own span, alignment, fill, and spacing.
     *
     * @param panel
     *            - The panel to add the component to
     * @param constraints
     *            - The constraints to fill in for the component, which the panel copies when the component is added
     * @param component
     *            - The component to add
     * @param gridx
     *            - The column the component starts in
     * @param gridy
     *            - The row the component is in
     * @param gridwidth
     *            - The number of columns the component spans
     * @param anchor
     *            - Where the component sits within its cell
     * @param fill
     *            - How the component stretches to fill its cell
     * @param insets
     *            - The space around the component
     */
    private void addInfo(JPanel panel, GridBagConstraints constraints, Component component, int gridx, int gridy,
            int gridwidth, int anchor, int fill, Insets insets) {
        constraints.gridx = gridx;
        constraints.gridy = gridy;
        constraints.gridwidth = gridwidth;
        constraints.anchor = anchor;
        constraints.fill = fill;
        constraints.insets = insets;

        panel.add(component, constraints);
    }

}
