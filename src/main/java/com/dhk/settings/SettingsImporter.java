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
package com.dhk.settings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dhk.model.HotKey;
import com.dhk.model.Key;

/**
 * Imports the settings of another settings file into the application's settings. Only settings that the application
 * already has are imported, so settings and displays unknown to this version or this computer are ignored.
 *
 * @author Jonathan R. Miller
 */
class SettingsImporter {

    private SettingsManager settingsMgr;
    private IniFile importedIni;
    private IniFile ini;

    /**
     * Application properties never imported, since they describe this computer and not how the application is set up.
     */
    private static final Set<String> EXCLUDED_PROPERTIES = Set.of(SettingsManager.SELECTED_DISPLAY_PROPERTY,
            SettingsManager.INSTALL_ID_PROPERTY);

    /**
     * Value written for a missing part of an imported slot or hot key, so validation resets it to the default.
     */
    private static final String INVALID_VALUE = "";

    /**
     * Constructor for the {@link SettingsImporter} class.
     *
     * @param settingsMgr
     *            - The settings manager for the application, which holds the settings to import into
     * @param importedIni
     *            - The settings file to import
     */
    SettingsImporter(SettingsManager settingsMgr, IniFile importedIni) {
        this.settingsMgr = settingsMgr;
        this.importedIni = importedIni;
        ini = settingsMgr.getIni();
    }

    /**
     * Imports every setting that both files have. The caller saves the settings, and the re-initialization that follows
     * repairs any invalid value.
     *
     * @return True if any setting was imported, otherwise false
     */
    boolean importSettings() {
        boolean settingImported = false;

        for (String section : ini.getSectionNames()) {
            Map<String, String> importedSettings = importedIni.getSection(section);

            if (importedSettings != null) {
                settingImported |= importSection(section, importedSettings);
            }
        }

        if (!settingImported) {
            return false;
        }

        clearTakenDevicePaths();

        String selectedDevicePath = settingsMgr.getDisplayConfig().getDevicePath(settingsMgr.getIniSelectedDisplay());

        // The imported device paths can change the IDs of the connected displays, which name their hot key sections
        settingsMgr.updateConnectedDisplays();
        keepSelectedDisplay(selectedDevicePath);
        clearConflictingHotKeys();

        return true;
    }

    /**
     * Imports the settings of one section. A slot or hot key is replaced as a whole, so its imported and current values
     * never mix, while each global setting and saved display is imported on its own.
     *
     * @param section
     *            - The name of the section
     * @param importedSettings
     *            - The settings of that section in the imported file
     *
     * @return True if any setting was imported, otherwise false
     */
    private boolean importSection(String section, Map<String, String> importedSettings) {
        boolean importWholeSection = !section.equals(SettingsManager.APPLICATION_SECTION)
                && !section.equals(SettingsManager.DISPLAYS_SECTION);
        boolean settingImported = false;

        for (Map.Entry<String, String> setting : ini.getSection(section).entrySet()) {
            if (EXCLUDED_PROPERTIES.contains(setting.getKey())) {
                continue;
            }

            String importedValue = importedSettings.get(setting.getKey());

            if (importedValue != null) {
                setting.setValue(importedValue);
                settingImported = true;
            } else if (importWholeSection) {
                // The imported file lacks this value, and keeping the current one would mix two slots or two hot keys
                setting.setValue(INVALID_VALUE);
                settingImported = true;
            }
        }

        return settingImported;
    }

    /**
     * Clears the device path of each saved display that the imported file lacks when an imported display has taken that
     * path. Its ID could otherwise count as connected there, and the display would get a new ID when it reconnects.
     */
    private void clearTakenDevicePaths() {
        Map<String, String> savedDevicePaths = ini.getSection(SettingsManager.DISPLAYS_SECTION);
        Map<String, String> importedDevicePaths = importedIni.getSection(SettingsManager.DISPLAYS_SECTION);

        if (savedDevicePaths == null || importedDevicePaths == null) {
            return;
        }

        Set<String> takenDevicePaths = new HashSet<>();

        for (Map.Entry<String, String> savedDisplay : savedDevicePaths.entrySet()) {
            if (importedDevicePaths.containsKey(savedDisplay.getKey())) {
                takenDevicePaths.add(savedDisplay.getValue());
            }
        }

        for (Map.Entry<String, String> savedDisplay : savedDevicePaths.entrySet()) {
            if (!importedDevicePaths.containsKey(savedDisplay.getKey())
                    && takenDevicePaths.contains(savedDisplay.getValue())) {
                savedDisplay.setValue("");
            }
        }
    }

    /**
     * Keeps the display on the given device path selected, since the imported device paths can change its ID.
     *
     * @param selectedDevicePath
     *            - The device path of the display selected before the import, or an empty string when it has none
     */
    private void keepSelectedDisplay(String selectedDevicePath) {
        if (selectedDevicePath.isEmpty()) {
            return;
        }

        for (String displayId : settingsMgr.getDisplayConfig().getDisplayIds()) {
            if (selectedDevicePath.equals(settingsMgr.getDisplayConfig().getDevicePath(displayId))) {
                settingsMgr.saveIniSelectedDisplay(displayId);
            }
        }
    }

    /**
     * Clears every hot key that conflicts with an imported one, since recording does not allow a conflict either. An
     * imported hot key wins over one the imported file lacks, and the first of two imported ones wins.
     */
    private void clearConflictingHotKeys() {
        List<String> hotKeySections = SettingsManager.getHotKeySections(settingsMgr.getDisplayConfig().getDisplayIds());
        SettingsValidator validator = new SettingsValidator(settingsMgr);

        // An invalid value could hide a conflict, so the hot keys are repaired before they are compared
        for (String hotKeySection : hotKeySections) {
            validator.validateHotKey(hotKeySection);
        }

        for (int sectionIndex = 0; sectionIndex < hotKeySections.size(); sectionIndex++) {
            String hotKeySection = hotKeySections.get(sectionIndex);

            if (importedIni.getSection(hotKeySection) == null) {
                continue;
            }

            for (int otherSectionIndex = 0; otherSectionIndex < hotKeySections.size(); otherSectionIndex++) {
                String otherHotKeySection = hotKeySections.get(otherSectionIndex);
                boolean hotKeyWins = otherSectionIndex > sectionIndex
                        || importedIni.getSection(otherHotKeySection) == null;

                if (hotKeyWins && isHotKeyConflict(hotKeySection, otherHotKeySection)) {
                    settingsMgr.saveIniHotKey(otherHotKeySection, new HotKey(new ArrayList<>()));
                }
            }
        }
    }

    /**
     * Checks whether two hot keys conflict by the same rule as recording one. They conflict when either holds every key
     * of the other, except that slots of different displays may share an identical hot key.
     *
     * @param hotKeySection
     *            - The section of the first hot key
     * @param otherHotKeySection
     *            - The section of the second hot key
     *
     * @return Whether the two hot keys conflict
     */
    private boolean isHotKeyConflict(String hotKeySection, String otherHotKeySection) {
        HotKey hotKey = settingsMgr.getIniHotKey(hotKeySection);
        HotKey otherHotKey = settingsMgr.getIniHotKey(otherHotKeySection);

        if (!hotKey.overlaps(otherHotKey)) {
            return false;
        }

        List<Key> keys = hotKey.getKeys();
        List<Key> otherKeys = otherHotKey.getKeys();
        boolean identicalHotKeys = keys.containsAll(otherKeys) && otherKeys.containsAll(keys);

        return !identicalHotKeys || !canShareHotKey(hotKeySection, otherHotKeySection);
    }

    /**
     * Checks whether two hot key sections can share an identical hot key, which only slots of different displays can.
     *
     * @param hotKeySection
     *            - The section of the first hot key
     * @param otherHotKeySection
     *            - The section of the second hot key
     *
     * @return Whether the two sections can share an identical hot key
     */
    private boolean canShareHotKey(String hotKeySection, String otherHotKeySection) {
        int displayIdEnd = hotKeySection.indexOf(SettingsManager.SLOT_SECTION_INFIX);
        int otherDisplayIdEnd = otherHotKeySection.indexOf(SettingsManager.SLOT_SECTION_INFIX);

        return displayIdEnd != -1 && otherDisplayIdEnd != -1
                && !hotKeySection.substring(0, displayIdEnd).equals(otherHotKeySection.substring(0, otherDisplayIdEnd));
    }

}
