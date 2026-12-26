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

import java.awt.Window;
import java.io.File;
import java.nio.file.Path;

import com.dhk.localization.Localizer;
import com.formdev.flatlaf.util.SystemFileChooser;

/**
 * Shows the Windows file dialogs that choose the settings file to import or export.
 *
 * @author Jonathan R. Miller
 */
public class SettingsFileChooser {

    private Window parentWindow;

    /**
     * Name the exported settings file is given unless the user types another one.
     */
    private static final String DEFAULT_FILE_NAME = "settings.ini";

    /**
     * Extension of the files listed, which is also added to a typed name that has none.
     */
    private static final String FILE_EXTENSION = "ini";

    /**
     * Constructor for the {@link SettingsFileChooser} class.
     *
     * @param parentWindow
     *            - The window the file dialogs belong to
     */
    public SettingsFileChooser(Window parentWindow) {
        this.parentWindow = parentWindow;
    }

    /**
     * Shows the dialog that chooses the settings file to import, and waits for the user to close it.
     *
     * @return The path of the chosen file, or null if the user canceled
     */
    public Path chooseImportPath() {
        SystemFileChooser fileChooser = createFileChooser(Localizer.getText("settings.import"));

        return getChosenPath(fileChooser, fileChooser.showOpenDialog(parentWindow));
    }

    /**
     * Shows the dialog that chooses where to export the settings, and waits for the user to close it. Windows confirms
     * replacing a file that exists.
     *
     * @return The path of the chosen file, or null if the user canceled
     */
    public Path chooseExportPath() {
        SystemFileChooser fileChooser = createFileChooser(Localizer.getText("settings.export"));
        fileChooser.setSelectedFile(new File(DEFAULT_FILE_NAME));

        return getChosenPath(fileChooser, fileChooser.showSaveDialog(parentWindow));
    }

    /**
     * Creates a file dialog that lists only settings files.
     *
     * @param title
     *            - The title of the dialog
     *
     * @return The file dialog
     */
    private SystemFileChooser createFileChooser(String title) {
        SystemFileChooser fileChooser = new SystemFileChooser();
        fileChooser.setDialogTitle(title);

        // The built-in "All Files" choice is not translated into every language of the application
        fileChooser.setAcceptAllFileFilterUsed(false);
        fileChooser.setFileFilter(
                new SystemFileChooser.FileNameExtensionFilter(Localizer.getText("settings.fileType"), FILE_EXTENSION));
        fileChooser.putPlatformProperty(SystemFileChooser.WINDOWS_DEFAULT_EXTENSION, FILE_EXTENSION);

        return fileChooser;
    }

    /**
     * Gets the path a closed file dialog was left with.
     *
     * @param fileChooser
     *            - The closed file dialog
     * @param answer
     *            - The option the dialog closed with
     *
     * @return The path of the chosen file, or null if the user canceled
     */
    private Path getChosenPath(SystemFileChooser fileChooser, int answer) {
        return answer == SystemFileChooser.APPROVE_OPTION ? fileChooser.getSelectedFile().toPath() : null;
    }

}
