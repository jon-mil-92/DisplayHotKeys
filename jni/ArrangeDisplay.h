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
#pragma once

#include <vector>
#include <windows.h>

/**
 * A display's path target paired with its captured desktop rectangle (source-mode position and size), used to preserve
 * the multi-display arrangement across a resolution or orientation change that resizes one display.
 */
struct DisplayRect {
    /**
     * The path target of the display the rectangle belongs to.
     */
    DISPLAYCONFIG_PATH_TARGET_INFO targetInfo;

    /**
     * The desktop position (top-left virtual-desktop coordinate) of the display's source mode.
     */
    POINTL position;

    /**
     * The on-desktop footprint width of the display (its source-mode width, swapped for a 90°/270° rotation).
     */
    UINT32 width;

    /**
     * The on-desktop footprint height of the display (its source-mode height, swapped for a 90°/270° rotation).
     */
    UINT32 height;
};

/**
 * Working geometry for one display during an arrangement reflow: its old and new rectangle, its live source-mode index,
 * and whether the reflow has changed or placed it.
 */
struct ReflowRect {
    /**
     * The path target of the display this geometry belongs to.
     */
    DISPLAYCONFIG_PATH_TARGET_INFO targetInfo;

    /**
     * The captured left (x) position before the change.
     */
    LONG oldLeft;

    /**
     * The captured top (y) position before the change.
     */
    LONG oldTop;

    /**
     * The captured on-desktop footprint width before the change.
     */
    LONG oldWidth;

    /**
     * The captured on-desktop footprint height before the change.
     */
    LONG oldHeight;

    /**
     * The reflowed left (x) position to apply.
     */
    LONG newLeft;

    /**
     * The reflowed top (y) position to apply.
     */
    LONG newTop;

    /**
     * The new on-desktop footprint width (differs from the old width only for a changed display).
     */
    LONG newWidth;

    /**
     * The new on-desktop footprint height (differs from the old height only for a changed display).
     */
    LONG newHeight;

    /**
     * Index of this display's source mode in the mode array being reflowed, or -1 if the display is not active in it.
     */
    int liveModeIdx;

    /**
     * Whether this display's size changed, so its edges use alignment rather than a rigid offset.
     */
    bool changed;

    /**
     * Whether the reflow has already positioned this display.
     */
    bool placed;
};

/**
 * Captures the desktop rectangle (position and source size) of every active display, keyed by path target. Call before
 * a resolution or orientation change so the arrangement can be rebuilt around it.
 *
 * @return The path target, source-mode position, and source-mode size of each active display
 */
std::vector<DisplayRect> captureDisplayRects();

/**
 * Preserves the multi-display arrangement after a resolution or orientation change resized one or more displays,
 * reflowing the active configuration and applying it only when a display has to move.
 *
 * @param savedRects
 *            - The desktop rectangle captured for each display before the change
 */
void preserveArrangement(const std::vector<DisplayRect> &savedRects);

/**
 * Reflows the arrangement in the given configuration so every display keeps its relative position and alignment around
 * the displays whose size differs from the captured one. The primary stays anchored at the desktop origin.
 *
 * @param savedRects
 *            - The desktop rectangle captured for each display before the change
 * @param paths
 *            - The active paths of the configuration, carrying each display's rotation
 * @param modes
 *            - The modes of the configuration, whose source-mode positions are rewritten for the reflowed layout
 *
 * @return Whether any display's position was rewritten
 */
bool updateDisplayArrangement(const std::vector<DisplayRect> &savedRects,
                              const std::vector<DISPLAYCONFIG_PATH_INFO> &paths,
                              std::vector<DISPLAYCONFIG_MODE_INFO> &modes);
