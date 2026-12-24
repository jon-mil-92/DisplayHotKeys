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
#include "com_dhk_display_StableDisplayId.h"
#include "DisplayConfig.h"

#include <algorithm>
#include <cctype>
#include <cwctype>
#include <jni.h>
#include <string>
#include <string_view>
#include <utility>
#include <vector>
#include <windows.h>

using namespace std;

static vector<wstring> copyWideStrings(JNIEnv *env, jobjectArray strings);
static vector<DISPLAYCONFIG_PATH_TARGET_INFO> copyOutputs(JNIEnv *env, jintArray outputs);
static wstring buildBaseId(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo, const wstring &devicePath,
                           const wstring &displayName);
static wstring toModelCode(const wstring &devicePath);
static wstring toIdPart(const wstring &text);
static wstring readSerialNumber(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo, const wstring &modelCode);
static wstring findSavedStableId(const wstring &baseId, const wstring &devicePath,
                                 const vector<pair<wstring, wstring>> &savedDisplays);
static bool hasBaseId(const wstring &stableId, const wstring &baseId);
static wstring findFreeStableId(const wstring &baseId, const vector<wstring> &stableIds,
                                const vector<pair<wstring, wstring>> &savedDisplays);
static bool isDisplayConnected(const wstring &stableId, const vector<pair<wstring, wstring>> &savedDisplays);
static jobjectArray newJavaStringArray(JNIEnv *env, const vector<wstring> &strings);

/**
 * Number of values that identify the output a display is on, which are the low and high part of its adapter's LUID and
 * its target ID on that adapter.
 */
static constexpr size_t OUTPUT_FIELD_COUNT = 3;

/**
 * Largest size in bytes to try for the display key query, which leaves room for later versions of Windows to extend it.
 */
static constexpr UINT32 MAX_DISPLAY_KEY_QUERY_SIZE = 1184;

/**
 * DisplayConfigGetDeviceInfo type value for reading the display key, which is the name Windows saves the settings of a
 * display under. Undocumented but available on Windows 10 and 11; callers must check ERROR_SUCCESS and do without it.
 */
static constexpr int32_t DISPLAYCONFIG_DEVICE_INFO_HEADER_GET_DISPLAY_KEY_TYPE = -7;

/**
 * Characters of the manufacture week, manufacture year, and checksum that follow the serial number in a display key,
 * where an X stands for a hexadecimal digit.
 */
static constexpr wstring_view MANUFACTURE_DATE_PATTERN = L"_XX_XXXX_XX";

/**
 * Size in bytes of the display key query that this version of Windows takes. It starts at the smallest size of any
 * version, which Windows 10 1809 takes, and is corrected by the first query.
 */
static UINT32 displayKeyQuerySize = 932;

/**
 * Resolves the stable ID of each given display, which tells identical displays apart and stays the same on any port.
 * Nothing is stored between calls, so the caller saves the device path of every ID for the next call.
 *
 * @param env
 *            - The JNI environment pointer
 * @param obj
 *            - The calling object instance
 * @param devicePaths
 *            - The device path of each display
 * @param displayNames
 *            - The friendly name of each display, in devicePaths order
 * @param outputs
 *            - The output of each display, OUTPUT_FIELD_COUNT values per display in devicePaths order
 * @param savedStableIds
 *            - The stable ID of each display seen so far
 * @param savedDevicePaths
 *            - The device path each of those displays was last seen on, in savedStableIds order
 *
 * @return The stable ID of each display in devicePaths order, or null on failure
 */
JNIEXPORT jobjectArray JNICALL Java_com_dhk_display_StableDisplayId_resolveStableIds(
    JNIEnv *env, jobject obj, jobjectArray devicePaths, jobjectArray displayNames, jintArray outputs,
    jobjectArray savedStableIds, jobjectArray savedDevicePaths) {
    (void) obj;
    vector<wstring> paths = copyWideStrings(env, devicePaths);
    vector<wstring> names = copyWideStrings(env, displayNames);
    vector<DISPLAYCONFIG_PATH_TARGET_INFO> targets = copyOutputs(env, outputs);
    vector<wstring> savedIds = copyWideStrings(env, savedStableIds);
    vector<wstring> savedPaths = copyWideStrings(env, savedDevicePaths);

    if (names.size() != paths.size() || targets.size() != paths.size() || savedPaths.size() != savedIds.size()) {
        return nullptr;
    }

    vector<pair<wstring, wstring>> savedDisplays;

    for (size_t i = 0; i < savedIds.size(); i++) {
        savedDisplays.push_back({savedIds[i], savedPaths[i]});
    }

    vector<wstring> baseIds;
    vector<wstring> stableIds;

    // Every display still on its saved port keeps its ID, so none of the others can take it
    for (size_t i = 0; i < paths.size(); i++) {
        baseIds.push_back(buildBaseId(targets[i], paths[i], names[i]));
        stableIds.push_back(findSavedStableId(baseIds[i], paths[i], savedDisplays));
    }

    // The other displays are new, moved, or reconnected
    for (size_t i = 0; i < paths.size(); i++) {
        if (stableIds[i].empty()) {
            stableIds[i] = findFreeStableId(baseIds[i], stableIds, savedDisplays);
        }
    }

    return newJavaStringArray(env, stableIds);
}

/**
 * Copies an array of strings from the virtual machine, keeping a null element as an empty string so every copied string
 * stays at the same index as its source.
 *
 * @param env
 *            - The JNI environment pointer
 * @param strings
 *            - The strings to copy, which may be null
 *
 * @return The copied strings, or an empty list when there is nothing to copy
 */
static vector<wstring> copyWideStrings(JNIEnv *env, jobjectArray strings) {
    vector<wstring> copiedStrings;
    jsize stringCount = strings != nullptr ? env->GetArrayLength(strings) : 0;
    copiedStrings.reserve((size_t) stringCount);

    for (jsize i = 0; i < stringCount; i++) {
        jstring element = (jstring) env->GetObjectArrayElement(strings, i);
        wstring copiedString;

        if (element != nullptr) {
            copiedString.resize((size_t) env->GetStringLength(element));
            env->GetStringRegion(element, 0, (jsize) copiedString.size(),
                                 reinterpret_cast<jchar *>(copiedString.data()));
            env->DeleteLocalRef(element);
        }

        copiedStrings.push_back(copiedString);
    }

    return copiedStrings;
}

/**
 * Copies the outputs of displays from the virtual machine into path targets, which device info queries identify a
 * display by.
 *
 * @param env
 *            - The JNI environment pointer
 * @param outputs
 *            - The output of each display, OUTPUT_FIELD_COUNT values per display, which may be null
 *
 * @return The path target of each display
 */
static vector<DISPLAYCONFIG_PATH_TARGET_INFO> copyOutputs(JNIEnv *env, jintArray outputs) {
    vector<jint> outputFields(outputs != nullptr ? (size_t) env->GetArrayLength(outputs) : 0);

    if (!outputFields.empty()) {
        env->GetIntArrayRegion(outputs, 0, (jsize) outputFields.size(), outputFields.data());
    }

    vector<DISPLAYCONFIG_PATH_TARGET_INFO> targets(outputFields.size() / OUTPUT_FIELD_COUNT);

    for (size_t i = 0; i < targets.size(); i++) {
        targets[i].adapterId.LowPart = (DWORD) outputFields[i * OUTPUT_FIELD_COUNT];
        targets[i].adapterId.HighPart = outputFields[i * OUTPUT_FIELD_COUNT + 1];
        targets[i].id = (UINT32) outputFields[i * OUTPUT_FIELD_COUNT + 2];
    }

    return targets;
}

/**
 * Builds the ID that every display of the same model, name, and serial number has in common.
 *
 * @param targetInfo
 *            - The path target of the display
 * @param devicePath
 *            - The device path of the display
 * @param displayName
 *            - The friendly name of the display
 *
 * @return The shared ID, which ends with a separator when the serial number could not be read
 */
static wstring buildBaseId(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo, const wstring &devicePath,
                           const wstring &displayName) {
    wstring modelCode = toModelCode(devicePath);

    return toIdPart(modelCode) + L"#" + toIdPart(displayName) + L"#" +
           toIdPart(readSerialNumber(targetInfo, modelCode));
}

/**
 * Gets the manufacturer and product code of a display from its device path, such as GSMC0C8.
 *
 * @param devicePath
 *            - The device path of the display
 *
 * @return The model code, or empty when the device path holds none
 */
static wstring toModelCode(const wstring &devicePath) {
    size_t codeStart = devicePath.find(L'#');

    if (codeStart == wstring::npos) {
        return wstring();
    }

    codeStart++;

    return devicePath.substr(codeStart, devicePath.find(L'#', codeStart) - codeStart);
}

/**
 * Reduces text to the lowercase letters and digits that a stable display ID is made of.
 *
 * @param text
 *            - The text to reduce
 *
 * @return The letters and digits of the text, in lowercase
 */
static wstring toIdPart(const wstring &text) {
    wstring idPart;
    idPart.reserve(text.size());

    for (wchar_t character : text) {
        if (character < 128 && isalnum((unsigned char) character)) {
            idPart.push_back((wchar_t) tolower((unsigned char) character));
        }
    }

    return idPart;
}

/**
 * Reads the serial number of a display out of its display key, such as GSMC0C816843009_01_07E6_64. The rest of the key
 * can change, because it holds a checksum and also the port while an identical display is connected.
 *
 * @param targetInfo
 *            - The path target of the display
 * @param modelCode
 *            - The manufacturer and product code of the display, which the serial number follows
 *
 * @return The serial number, or empty when it could not be read
 */
static wstring readSerialNumber(const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo, const wstring &modelCode) {
    UINT32 displayKeyQuery[MAX_DISPLAY_KEY_QUERY_SIZE / sizeof(UINT32)] = {};
    DISPLAYCONFIG_DEVICE_INFO_HEADER *header = (DISPLAYCONFIG_DEVICE_INFO_HEADER *) displayKeyQuery;
    header->type = (DISPLAYCONFIG_DEVICE_INFO_TYPE) DISPLAYCONFIG_DEVICE_INFO_HEADER_GET_DISPLAY_KEY_TYPE;
    header->size = displayKeyQuerySize;
    header->adapterId = targetInfo.adapterId;
    header->id = targetInfo.id;

    LONG queryResult = DisplayConfigGetDeviceInfo(header);

    // Each version of Windows takes a single size and rejects every other one as an invalid parameter
    while (queryResult == ERROR_INVALID_PARAMETER && header->size < MAX_DISPLAY_KEY_QUERY_SIZE) {
        header->size += sizeof(UINT32);
        queryResult = DisplayConfigGetDeviceInfo(header);
    }

    if (queryResult != ERROR_SUCCESS) {
        return wstring();
    }

    displayKeyQuerySize = header->size;

    // The key directly follows the header
    wstring displayKey = (const WCHAR *) (header + 1);
    size_t codeStart = displayKey.find(modelCode);

    if (modelCode.empty() || codeStart == wstring::npos) {
        return wstring();
    }

    auto serialStart = displayKey.begin() + codeStart + modelCode.size();
    auto serialEnd = search(serialStart, displayKey.end(), MANUFACTURE_DATE_PATTERN.begin(),
                            MANUFACTURE_DATE_PATTERN.end(), [](wchar_t character, wchar_t expected) {
                                return expected == L'X' ? iswxdigit(character) != 0 : character == expected;
                            });

    return serialEnd == displayKey.end() ? wstring() : wstring(serialStart, serialEnd);
}

/**
 * Finds the ID saved for a display on the port it is on now.
 *
 * @param baseId
 *            - The ID that every display of the same model, name, and serial number has in common
 * @param devicePath
 *            - The device path of the display
 * @param savedDisplays
 *            - The stable ID and device path of each display seen so far
 *
 * @return The saved stable display ID, or empty when the display was last seen on another port or never
 */
static wstring findSavedStableId(const wstring &baseId, const wstring &devicePath,
                                 const vector<pair<wstring, wstring>> &savedDisplays) {
    for (const auto &[stableId, savedDevicePath] : savedDisplays) {
        if (savedDevicePath == devicePath && hasBaseId(stableId, baseId)) {
            return stableId;
        }
    }

    return wstring();
}

/**
 * Checks whether a stable ID is the given shared ID, with or without a number after it. Without a serial number, every
 * ID of the model and name counts, so a display keeps its ID should Windows ever stop reporting serial numbers.
 *
 * @param stableId
 *            - The stable display ID to check
 * @param baseId
 *            - The ID that every display of the same model, name, and serial number has in common
 *
 * @return Whether the ID is one that those displays can have
 */
static bool hasBaseId(const wstring &stableId, const wstring &baseId) {
    return stableId == baseId || stableId.starts_with(baseId.ends_with(L'#') ? baseId : baseId + L" (");
}

/**
 * Finds the first ID with the given shared ID that no other display has, which is one that no display was given yet and
 * whose saved display is not connected. A display that moved or reconnected gets its own ID back this way.
 *
 * @param baseId
 *            - The ID that every display of the same model, name, and serial number has in common
 * @param stableIds
 *            - The stable IDs already given to displays, where a display without one yet has an empty string
 * @param savedDisplays
 *            - The stable ID and device path of each display seen so far
 *
 * @return The free stable display ID
 */
static wstring findFreeStableId(const wstring &baseId, const vector<wstring> &stableIds,
                                const vector<pair<wstring, wstring>> &savedDisplays) {
    wstring stableId = baseId;

    for (int number = 2; find(stableIds.begin(), stableIds.end(), stableId) != stableIds.end() ||
                         isDisplayConnected(stableId, savedDisplays);
         number++) {
        stableId = baseId + L" (" + to_wstring(number) + L")";
    }

    return stableId;
}

/**
 * Checks whether the display with the given stable ID is still connected on its saved port, whether or not it is turned
 * on. A different display that took over the port does not count.
 *
 * @param stableId
 *            - The stable display ID to check
 * @param savedDisplays
 *            - The stable ID and device path of each display seen so far
 *
 * @return Whether the display is connected
 */
static bool isDisplayConnected(const wstring &stableId, const vector<pair<wstring, wstring>> &savedDisplays) {
    auto savedDisplay =
        find_if(savedDisplays.begin(), savedDisplays.end(),
                [&stableId](const pair<wstring, wstring> &display) { return display.first == stableId; });

    if (savedDisplay == savedDisplays.end()) {
        return false;
    }

    for (const DISPLAYCONFIG_PATH_TARGET_INFO &targetInfo : queryNumberedTargets()) {
        DISPLAYCONFIG_TARGET_DEVICE_NAME targetName = readTargetName(targetInfo);

        if (savedDisplay->second == targetName.monitorDevicePath) {
            return hasBaseId(
                stableId, buildBaseId(targetInfo, targetName.monitorDevicePath, targetName.monitorFriendlyDeviceName));
        }
    }

    return false;
}

/**
 * Copies strings into a new String array for the virtual machine.
 *
 * @param env
 *            - The JNI environment pointer
 * @param strings
 *            - The strings to copy
 *
 * @return The new String array, or null if it could not be allocated
 */
static jobjectArray newJavaStringArray(JNIEnv *env, const vector<wstring> &strings) {
    jclass stringClass = env->FindClass("java/lang/String");

    if (stringClass == nullptr) {
        return nullptr;
    }

    jobjectArray javaStringArray = env->NewObjectArray((jsize) strings.size(), stringClass, nullptr);
    env->DeleteLocalRef(stringClass);

    if (javaStringArray == nullptr) {
        return nullptr;
    }

    for (jsize i = 0; i < (jsize) strings.size(); i++) {
        jstring javaString =
            env->NewString(reinterpret_cast<const jchar *>(strings[i].c_str()), (jsize) strings[i].size());

        if (javaString == nullptr) {
            env->DeleteLocalRef(javaStringArray);
            return nullptr;
        }

        env->SetObjectArrayElement(javaStringArray, i, javaString);
        env->DeleteLocalRef(javaString);
    }

    return javaStringArray;
}
