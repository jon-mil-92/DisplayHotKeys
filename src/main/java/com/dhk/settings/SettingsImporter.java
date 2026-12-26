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
package com.dhk.settings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dhk.model.HotKey;
import com.dhk.model.Key;

/**
 * Imports the settings of another settings file into the in-memory settings file object. Only settings that already
 * exist there are imported, so everything this version or this computer does not have is ignored.
 *
 * @author Jonathan R. Miller
 */
class SettingsImporter {

    private SettingsManager settingsMgr;
    private IniFile importedIni;
    private IniFile ini;

    /**
     * Value written for a missing part of an imported slot or hot key, which validation replaces with the default.
     */
    private static final String INVALID_VALUE = "";

    /**
     * Constructor for the {@link SettingsImporter} class.
     *
     * @param settingsMgr
     *            - The manager for the settings file that receives the settings
     * @param importedIni
     *            - The settings file to import
     */
    SettingsImporter(SettingsManager settingsMgr, IniFile importedIni) {
        this.settingsMgr = settingsMgr;
        this.importedIni = importedIni;
        ini = settingsMgr.getIni();
    }

    /**
     * Imports every setting that both files have. The caller saves the settings and re-initializes the application,
     * which validates them.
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

        // The imported device paths can change which saved display each connected display is
        settingsMgr.updateConnectedDisplays();
        clearConflictingHotKeys();

        return true;
    }

    /**
     * Imports the settings of one section. A slot or hot key is imported as a whole, so its imported and current values
     * never mix, while each global setting and saved display stands on its own.
     *
     * @param section
     *            - The name of the section
     * @param importedSettings
     *            - The settings of that section in the imported file
     *
     * @return True if any setting was imported, otherwise false
     */
    private boolean importSection(String section, Map<String, String> importedSettings) {
        boolean importedAsWhole = !section.equals(SettingsManager.APPLICATION_SECTION)
                && !section.equals(SettingsManager.DISPLAYS_SECTION);
        boolean settingImported = false;

        for (Map.Entry<String, String> setting : ini.getSection(section).entrySet()) {
            String importedValue = importedSettings.get(setting.getKey());

            if (importedValue != null || importedAsWhole) {
                setting.setValue(importedValue != null ? importedValue : INVALID_VALUE);
                settingImported = true;
            }
        }

        return settingImported;
    }

    /**
     * Clears the device path of each saved display the imported file does not have when an imported display took that
     * path over. Its ID would otherwise count as connected there, and its display would be given a new ID.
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
     * Clears every hot key that conflicts with an imported one, since conflicting hot keys can never be recorded
     * either. An imported hot key wins over one the file does not have, and the first of two imported ones wins.
     */
    private void clearConflictingHotKeys() {
        List<String> hotKeySections = SettingsManager.getHotKeySections(settingsMgr.getDisplayConfig().getDisplayIds());
        SettingsValidator validator = new SettingsValidator(settingsMgr);

        // An invalid value could hide a conflict, so the hot keys are repaired before they are compared
        for (String section : hotKeySections) {
            validator.validateHotKey(section);
        }

        for (int sectionIndex = 0; sectionIndex < hotKeySections.size(); sectionIndex++) {
            String section = hotKeySections.get(sectionIndex);

            if (importedIni.getSection(section) == null) {
                continue;
            }

            for (int otherIndex = 0; otherIndex < hotKeySections.size(); otherIndex++) {
                String otherSection = hotKeySections.get(otherIndex);
                boolean sectionWins = otherIndex > sectionIndex || importedIni.getSection(otherSection) == null;

                if (sectionWins && isHotKeyConflict(section, otherSection)) {
                    settingsMgr.saveIniHotKey(otherSection, new HotKey(new ArrayList<>()));
                }
            }
        }
    }

    /**
     * Checks whether two hot keys conflict by the rule for recording one. Neither may hold every key of the other,
     * except that slots of different displays may share an identical hot key.
     *
     * @param section
     *            - The section of the first hot key
     * @param otherSection
     *            - The section of the second hot key
     *
     * @return Whether the two hot keys conflict
     */
    private boolean isHotKeyConflict(String section, String otherSection) {
        HotKey hotKey = settingsMgr.getIniHotKey(section);
        HotKey otherHotKey = settingsMgr.getIniHotKey(otherSection);

        if (!hotKey.overlaps(otherHotKey)) {
            return false;
        }

        List<Key> keys = hotKey.getKeys();
        List<Key> otherKeys = otherHotKey.getKeys();
        boolean identical = keys.containsAll(otherKeys) && otherKeys.containsAll(keys);

        return !identical || !areSlotsOfDifferentDisplays(section, otherSection);
    }

    /**
     * Checks whether two hot key sections are slots that belong to different displays.
     *
     * @param section
     *            - The first section
     * @param otherSection
     *            - The second section
     *
     * @return Whether both sections are slots and their displays differ
     */
    private boolean areSlotsOfDifferentDisplays(String section, String otherSection) {
        int displayIdEnd = section.indexOf(SettingsManager.SLOT_SECTION_INFIX);
        int otherDisplayIdEnd = otherSection.indexOf(SettingsManager.SLOT_SECTION_INFIX);

        return displayIdEnd != -1 && otherDisplayIdEnd != -1
                && !section.substring(0, displayIdEnd).equals(otherSection.substring(0, otherDisplayIdEnd));
    }

}
