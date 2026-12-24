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
#include "ArrangeDisplay.h"
#include "DisplayConfig.h"

#include <string>
#include <vector>
#include <windows.h>

using namespace std;

static int findSourceModeIndex(const DISPLAYCONFIG_PATH_INFO &path, const vector<DISPLAYCONFIG_MODE_INFO> &modes);
static void toDesktopFootprint(UINT32 rotation, LONG &width, LONG &height);
static bool placeNeighbor(ReflowRect &neighbor, const ReflowRect &anchor, bool allowCorner);
static LONG alignPerpendicular(bool anchorChanged, bool neighborChanged, LONG anchorOldStart, LONG anchorOldSize,
                               LONG anchorNewStart, LONG anchorNewSize, LONG neighborOldStart, LONG neighborOldSize,
                               LONG neighborNewSize, bool preferTrailingWhenFlush);
static bool isNearlyEqual(LONG first, LONG second, LONG tolerance);
static void pinResizedToStackPartners(vector<ReflowRect> &layout);
static void compactStackedGroups(vector<ReflowRect> &layout);

/**
 * Flags for applying a supplied CCD configuration and persisting it to the Windows display database.
 */
static const UINT32 SDC_SUPPLIED_APPLY_FLAGS = SDC_APPLY | SDC_USE_SUPPLIED_DISPLAY_CONFIG | SDC_SAVE_TO_DATABASE;

/**
 * Pixel tolerance for treating two display edges or centers as intentionally aligned, so small manual-drag or DPI
 * residues snap flush while a genuinely offset (near-diagonal) display is left as-is.
 */
static const LONG ALIGNMENT_TOLERANCE_PX = 80;

/**
 * Pixel tolerance for treating two stacked displays as touching, so a small snapping residue between them heals to
 * flush while a genuinely intended gap is left as a separation.
 */
static const LONG GAP_TOLERANCE_PX = 20;

/**
 * Captures the desktop rectangle (position and source size) of every active display, keyed by stable ID. Call before a
 * resolution or orientation change so the arrangement can be rebuilt around it.
 *
 * @return The stable ID, source-mode position, and source-mode size of each active display
 */
vector<DisplayRect> captureDisplayRects() {
    vector<DisplayRect> rects;
    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (!queryActiveDisplayConfig(paths, modes)) {
        return rects;
    }

    rects.reserve(paths.size());

    for (const DISPLAYCONFIG_PATH_INFO &path : paths) {
        int sourceModeIndex = findSourceModeIndex(path, modes);

        if (sourceModeIndex < 0) {
            continue;
        }

        string stableId = readStableId(path.targetInfo);

        if (stableId.empty()) {
            continue;
        }

        const DISPLAYCONFIG_SOURCE_MODE &source = modes[sourceModeIndex].sourceMode;

        // The source mode is always the unrotated native size, so swap by rotation to get the on-desktop footprint
        LONG width = (LONG) source.width;
        LONG height = (LONG) source.height;
        toDesktopFootprint(path.targetInfo.rotation, width, height);

        rects.push_back({stableId, source.position, (UINT32) width, (UINT32) height});
    }

    return rects;
}

/**
 * Finds the source mode of an active path. A zero-size or offscreen source still counts, since it is part of the
 * arrangement whether or not it is visible.
 *
 * @param path
 *            - The path to find the source mode of
 * @param modes
 *            - The mode array the path indexes into
 *
 * @return The index of the path's source mode, or -1 when the path is inactive or has none
 */
static int findSourceModeIndex(const DISPLAYCONFIG_PATH_INFO &path, const vector<DISPLAYCONFIG_MODE_INFO> &modes) {
    UINT32 sourceModeIndex = path.sourceInfo.modeInfoIdx;

    if ((path.flags & DISPLAYCONFIG_PATH_ACTIVE) == 0 || sourceModeIndex == DISPLAYCONFIG_PATH_MODE_IDX_INVALID ||
        sourceModeIndex >= modes.size() || modes[sourceModeIndex].infoType != DISPLAYCONFIG_MODE_INFO_TYPE_SOURCE) {
        return -1;
    }

    return (int) sourceModeIndex;
}

/**
 * Converts a display's unrotated source-mode size to its on-desktop footprint. The CCD source mode always reports the
 * native (unrotated) size while rotation lives on the target, so a 90°/270° rotation swaps width and height to give the
 * footprint the desktop layout actually occupies.
 *
 * @param rotation
 *            - The target rotation (a DISPLAYCONFIG_ROTATION value) applied to the display
 * @param width
 *            - The source-mode width, swapped with height in place for a 90°/270° rotation
 * @param height
 *            - The source-mode height, swapped with width in place for a 90°/270° rotation
 */
static void toDesktopFootprint(UINT32 rotation, LONG &width, LONG &height) {
    if (rotation != DISPLAYCONFIG_ROTATION_ROTATE90 && rotation != DISPLAYCONFIG_ROTATION_ROTATE270) {
        return;
    }

    LONG swap = width;
    width = height;
    height = swap;
}

/**
 * Preserves the multi-display arrangement after a resolution or orientation change resized one or more displays,
 * reflowing the active configuration and applying it only when a display has to move.
 *
 * @param savedRects
 *            - The desktop rectangle captured for each display before the change
 */
void preserveArrangement(const vector<DisplayRect> &savedRects) {
    // Fewer than two displays have no arrangement to preserve, so the configuration is not even queried
    if (savedRects.size() < 2) {
        return;
    }

    vector<DISPLAYCONFIG_PATH_INFO> paths;
    vector<DISPLAYCONFIG_MODE_INFO> modes;

    if (!queryActiveDisplayConfig(paths, modes) || !updateDisplayArrangement(savedRects, paths, modes)) {
        return;
    }

    UINT32 pathCount = (UINT32) paths.size();
    UINT32 modeCount = (UINT32) modes.size();

    // Keep every display's persisted scaling, since the active paths report the scaling Windows is effectively doing
    vector<DISPLAYCONFIG_PATH_INFO> persistedScalingPaths = paths;

    if (restorePersistedScaling(persistedScalingPaths, queryDatabaseDisplayConfig()) &&
        SetDisplayConfig(pathCount, persistedScalingPaths.data(), modeCount, modes.data(), SDC_SUPPLIED_APPLY_FLAGS) ==
            ERROR_SUCCESS) {
        return;
    }

    // Prefer the exact reflowed layout; only let Windows adjust the remainder when a driver rejects the strict apply
    if (SetDisplayConfig(pathCount, paths.data(), modeCount, modes.data(), SDC_SUPPLIED_APPLY_FLAGS) == ERROR_SUCCESS) {
        return;
    }

    SetDisplayConfig(pathCount, paths.data(), modeCount, modes.data(), SDC_SUPPLIED_APPLY_FLAGS | SDC_ALLOW_CHANGES);
}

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
bool updateDisplayArrangement(const vector<DisplayRect> &savedRects, const vector<DISPLAYCONFIG_PATH_INFO> &paths,
                              vector<DISPLAYCONFIG_MODE_INFO> &modes) {
    // Fewer than two displays have no arrangement to preserve
    if (savedRects.size() < 2) {
        return false;
    }

    size_t displayCount = savedRects.size();

    // Seed the working layout from the captured geometry; new fields start equal to old and are recomputed by the walk
    vector<ReflowRect> layout(displayCount);

    for (size_t displayIndex = 0; displayIndex < displayCount; displayIndex++) {
        const DisplayRect &savedRect = savedRects[displayIndex];
        ReflowRect &rect = layout[displayIndex];

        rect.stableId = savedRect.stableId;
        rect.oldLeft = savedRect.position.x;
        rect.oldTop = savedRect.position.y;
        rect.oldWidth = (LONG) savedRect.width;
        rect.oldHeight = (LONG) savedRect.height;
        rect.newLeft = rect.oldLeft;
        rect.newTop = rect.oldTop;
        rect.newWidth = rect.oldWidth;
        rect.newHeight = rect.oldHeight;
        rect.liveModeIdx = -1;
        rect.changed = false;
        rect.placed = false;
    }

    // One pass over active paths: resolve each stable ID once, recording the matching display's new size and mode
    for (const DISPLAYCONFIG_PATH_INFO &path : paths) {
        int sourceModeIndex = findSourceModeIndex(path, modes);

        if (sourceModeIndex < 0) {
            continue;
        }

        string stableId = readStableId(path.targetInfo);
        const DISPLAYCONFIG_SOURCE_MODE &source = modes[sourceModeIndex].sourceMode;

        // Compare footprints, not raw source sizes, so an orientation flip (which does not resize the source) registers
        LONG newWidth = (LONG) source.width;
        LONG newHeight = (LONG) source.height;
        toDesktopFootprint(path.targetInfo.rotation, newWidth, newHeight);

        for (ReflowRect &rect : layout) {
            if (rect.stableId != stableId) {
                continue;
            }

            rect.newWidth = newWidth;
            rect.newHeight = newHeight;
            rect.changed = (rect.newWidth != rect.oldWidth || rect.newHeight != rect.oldHeight);
            rect.liveModeIdx = sourceModeIndex;
            break;
        }
    }

    // Nothing resized, so the arrangement still matches the desired layout
    bool anyChanged = false;

    for (const ReflowRect &rect : layout) {
        if (rect.changed) {
            anyChanged = true;
            break;
        }
    }

    if (!anyChanged) {
        return false;
    }

    // Anchor the primary (old desktop origin) as the fixed reference, falling back to the first display
    int anchorIndex = 0;

    for (size_t displayIndex = 0; displayIndex < displayCount; displayIndex++) {
        if (layout[displayIndex].oldLeft == 0 && layout[displayIndex].oldTop == 0) {
            anchorIndex = (int) displayIndex;
            break;
        }
    }

    layout[anchorIndex].placed = true;

    // Place edge-adjacent neighbors first so a shared edge wins, then corner-adjacent, until the layout stops growing
    for (int phase = 0; phase < 2; phase++) {
        bool allowCorner = (phase == 1);
        bool progress = true;

        while (progress) {
            progress = false;

            for (size_t placedIndex = 0; placedIndex < displayCount; placedIndex++) {
                if (!layout[placedIndex].placed) {
                    continue;
                }

                for (size_t neighborIndex = 0; neighborIndex < displayCount; neighborIndex++) {
                    if (layout[neighborIndex].placed) {
                        continue;
                    }

                    if (placeNeighbor(layout[neighborIndex], layout[placedIndex], allowCorner)) {
                        layout[neighborIndex].placed = true;
                        progress = true;
                    }
                }
            }
        }
    }

    // Push a resized display flush off any unchanged partner it was stacked with so it grows outward, not over it
    pinResizedToStackPartners(layout);

    // Re-flush displays stacked on the same side of a grown display so no gap opens between them
    compactStackedGroups(layout);

    // Normalize so the display that was primary returns to the desktop origin, keeping the supplied config valid
    LONG originLeft = 0;
    LONG originTop = 0;

    for (const ReflowRect &rect : layout) {
        if (rect.oldLeft == 0 && rect.oldTop == 0) {
            originLeft = rect.newLeft;
            originTop = rect.newTop;
            break;
        }
    }

    // Write the reflowed positions straight into the modes via each display's recorded source-mode index
    bool changed = false;

    for (const ReflowRect &rect : layout) {
        if (rect.liveModeIdx < 0) {
            continue;
        }

        POINTL target = {rect.newLeft - originLeft, rect.newTop - originTop};
        POINTL &current = modes[rect.liveModeIdx].sourceMode.position;

        if (current.x != target.x || current.y != target.y) {
            current = target;
            changed = true;
        }
    }

    return changed;
}

/**
 * Positions an unplaced neighbor flush against an already-placed anchor, preserving their edge adjacency (or, when
 * allowCorner is set, corner adjacency) so the arrangement survives a resize of either display.
 *
 * @param neighbor
 *            - The unplaced neighbor to position; its new position is written on a match
 * @param anchor
 *            - The already-placed anchor to position against
 * @param allowCorner
 *            - Whether to also match a corner (diagonal) adjacency
 *
 * @return Whether the neighbor was adjacent to the anchor and has been positioned
 */
static bool placeNeighbor(ReflowRect &neighbor, const ReflowRect &anchor, bool allowCorner) {
    // Displays share an edge only when their spans overlap on the axis perpendicular to that edge
    bool verticalOverlap =
        neighbor.oldTop < anchor.oldTop + anchor.oldHeight && anchor.oldTop < neighbor.oldTop + neighbor.oldHeight;
    bool horizontalOverlap =
        neighbor.oldLeft < anchor.oldLeft + anchor.oldWidth && anchor.oldLeft < neighbor.oldLeft + neighbor.oldWidth;

    if (verticalOverlap && neighbor.oldLeft == anchor.oldLeft + anchor.oldWidth) {
        // Neighbor sits to the right; keep it flush and preserve its vertical alignment
        neighbor.newLeft = anchor.newLeft + anchor.newWidth;
        neighbor.newTop =
            alignPerpendicular(anchor.changed, neighbor.changed, anchor.oldTop, anchor.oldHeight, anchor.newTop,
                               anchor.newHeight, neighbor.oldTop, neighbor.oldHeight, neighbor.newHeight, true);
        return true;
    }

    if (verticalOverlap && neighbor.oldLeft + neighbor.oldWidth == anchor.oldLeft) {
        // Neighbor sits to the left
        neighbor.newLeft = anchor.newLeft - neighbor.newWidth;
        neighbor.newTop =
            alignPerpendicular(anchor.changed, neighbor.changed, anchor.oldTop, anchor.oldHeight, anchor.newTop,
                               anchor.newHeight, neighbor.oldTop, neighbor.oldHeight, neighbor.newHeight, true);
        return true;
    }

    if (horizontalOverlap && neighbor.oldTop == anchor.oldTop + anchor.oldHeight) {
        // Neighbor sits below; keep it flush and preserve its horizontal alignment
        neighbor.newTop = anchor.newTop + anchor.newHeight;
        neighbor.newLeft =
            alignPerpendicular(anchor.changed, neighbor.changed, anchor.oldLeft, anchor.oldWidth, anchor.newLeft,
                               anchor.newWidth, neighbor.oldLeft, neighbor.oldWidth, neighbor.newWidth, false);
        return true;
    }

    if (horizontalOverlap && neighbor.oldTop + neighbor.oldHeight == anchor.oldTop) {
        // Neighbor sits above
        neighbor.newTop = anchor.newTop - neighbor.newHeight;
        neighbor.newLeft =
            alignPerpendicular(anchor.changed, neighbor.changed, anchor.oldLeft, anchor.oldWidth, anchor.newLeft,
                               anchor.newWidth, neighbor.oldLeft, neighbor.oldWidth, neighbor.newWidth, false);
        return true;
    }

    if (!allowCorner) {
        return false;
    }

    // Corner (diagonal) adjacency: the spans meet at a single point, so pin both axes to keep that corner touching
    bool touchesRight = (neighbor.oldLeft == anchor.oldLeft + anchor.oldWidth);
    bool touchesLeft = (neighbor.oldLeft + neighbor.oldWidth == anchor.oldLeft);
    bool touchesBelow = (neighbor.oldTop == anchor.oldTop + anchor.oldHeight);
    bool touchesAbove = (neighbor.oldTop + neighbor.oldHeight == anchor.oldTop);

    if ((touchesRight || touchesLeft) && (touchesBelow || touchesAbove)) {
        neighbor.newLeft = touchesRight ? anchor.newLeft + anchor.newWidth : anchor.newLeft - neighbor.newWidth;
        neighbor.newTop = touchesBelow ? anchor.newTop + anchor.newHeight : anchor.newTop - neighbor.newHeight;
        return true;
    }

    return false;
}

/**
 * Computes a neighbor's aligned coordinate on the axis perpendicular to a shared edge, preserving the alignment it
 * had with the anchor through the resize and clamping it to keep at least a one-pixel shared edge.
 *
 * @param anchorChanged
 *            - Whether the anchor resized, so alignment is reproduced rather than the exact offset preserved
 * @param neighborChanged
 *            - Whether the neighbor resized, so it grows outward off the overlap instead of following the anchor
 * @param anchorOldStart
 *            - The anchor's old start coordinate on this axis (old top or left)
 * @param anchorOldSize
 *            - The anchor's old size on this axis (old height or width)
 * @param anchorNewStart
 *            - The anchor's new start coordinate on this axis
 * @param anchorNewSize
 *            - The anchor's new size on this axis
 * @param neighborOldStart
 *            - The neighbor's old start coordinate on this axis
 * @param neighborOldSize
 *            - The neighbor's old size on this axis, used to detect the original alignment
 * @param neighborNewSize
 *            - The neighbor's new size on this axis, used to place it
 * @param preferTrailingWhenFlush
 *            - Whether same-size, edge-flush displays keep their trailing edges aligned (bottom/right) not leading
 *
 * @return The neighbor's new start coordinate on this axis
 */
static LONG alignPerpendicular(bool anchorChanged, bool neighborChanged, LONG anchorOldStart, LONG anchorOldSize,
                               LONG anchorNewStart, LONG anchorNewSize, LONG neighborOldStart, LONG neighborOldSize,
                               LONG neighborNewSize, bool preferTrailingWhenFlush) {
    LONG result;

    // Reproduce the alignment when either display resized; otherwise keep the exact offset
    bool useAlignment = anchorChanged || neighborChanged;

    if (!useAlignment) {
        // Neither display resized, so the neighbor keeps its exact offset
        result = anchorNewStart + (neighborOldStart - anchorOldStart);
    } else {
        // Detect the original alignment from the old geometry, then place with the new sizes
        LONG neighborOldEnd = neighborOldStart + neighborOldSize;
        LONG anchorOldEnd = anchorOldStart + anchorOldSize;
        LONG neighborOldCenter = 2 * neighborOldStart + neighborOldSize;
        LONG anchorOldCenter = 2 * anchorOldStart + anchorOldSize;

        bool leadingAligned = isNearlyEqual(neighborOldStart, anchorOldStart, ALIGNMENT_TOLERANCE_PX);
        bool trailingAligned = isNearlyEqual(neighborOldEnd, anchorOldEnd, ALIGNMENT_TOLERANCE_PX);

        if (preferTrailingWhenFlush && leadingAligned && trailingAligned) {
            // Both edges were flush (same size): keep trailing edges aligned so a grown display stays bottom aligned
            result = (anchorNewStart + anchorNewSize) - neighborNewSize;
        } else if (leadingAligned) {
            // Leading-edge-aligned (top or left): keep the leading edges flush regardless of the sizes
            result = anchorNewStart;
        } else if (trailingAligned) {
            // Trailing-edge-aligned (bottom or right): keep the trailing edges flush regardless of the sizes
            result = (anchorNewStart + anchorNewSize) - neighborNewSize;
        } else if (isNearlyEqual(neighborOldCenter, anchorOldCenter, 2 * ALIGNMENT_TOLERANCE_PX)) {
            // Centered on the anchor (doubled tolerance matches the doubled centers): keep it centered in the new span
            result = anchorNewStart + (anchorNewSize - neighborNewSize) / 2;
        } else if (neighborOldCenter < anchorOldCenter) {
            if (neighborChanged) {
                // Neighbor grew, offset toward the leading edge, so pin its trailing edge and grow outward
                result = (anchorNewStart + anchorNewSize) - neighborNewSize + (neighborOldEnd - anchorOldEnd);
            } else {
                // Only the anchor grew, so keep the neighbor's distance from the anchor's leading edge (its bias)
                result = anchorNewStart + (neighborOldStart - anchorOldStart);
            }
        } else {
            if (neighborChanged) {
                // Neighbor grew, offset toward the trailing edge, so pin its leading edge and grow outward
                result = anchorNewStart + (neighborOldStart - anchorOldStart);
            } else {
                // Only the anchor grew, so keep the neighbor's distance from the anchor's trailing edge (its bias)
                result = (anchorNewStart + anchorNewSize) - neighborNewSize + (neighborOldEnd - anchorOldEnd);
            }
        }
    }

    // Keep at least a one-pixel shared edge with the anchor's new span so the neighbor stays connected and reachable
    LONG minStart = anchorNewStart - neighborNewSize + 1;
    LONG maxStart = anchorNewStart + anchorNewSize - 1;

    if (result < minStart) {
        result = minStart;
    } else if (result > maxStart) {
        result = maxStart;
    }

    return result;
}

/**
 * Reports whether two coordinates are within the given tolerance of each other.
 *
 * @param first
 *            - The first coordinate
 * @param second
 *            - The second coordinate
 * @param tolerance
 *            - The maximum difference that still counts as equal
 *
 * @return Whether the two coordinates are within tolerance
 */
static bool isNearlyEqual(LONG first, LONG second, LONG tolerance) {
    return (first - second <= tolerance) && (second - first <= tolerance);
}

/**
 * Re-flushes a resized display against an unchanged neighbor it was stacked flush with, so it grows outward instead of
 * riding over that neighbor when the per-member reflow aligns it to a perpendicular side-anchor whose edge coincided
 * with its own. Pure integer work.
 *
 * @param layout
 *            - The reflow working set, updated in place for any resized display that rode into an unchanged partner
 */
static void pinResizedToStackPartners(vector<ReflowRect> &layout) {
    size_t displayCount = layout.size();

    for (size_t memberIndex = 0; memberIndex < displayCount; memberIndex++) {
        ReflowRect &member = layout[memberIndex];

        // Only a resized, non-anchor display can ride into a partner; the origin anchor stays fixed
        if (!member.changed || (member.oldLeft == 0 && member.oldTop == 0)) {
            continue;
        }

        for (size_t partnerIndex = 0; partnerIndex < displayCount; partnerIndex++) {
            if (partnerIndex == memberIndex || layout[partnerIndex].changed) {
                continue;
            }

            const ReflowRect &partner = layout[partnerIndex];

            bool horizontalOverlap = partner.oldLeft < member.oldLeft + member.oldWidth &&
                                     member.oldLeft < partner.oldLeft + partner.oldWidth;
            bool verticalOverlap =
                partner.oldTop < member.oldTop + member.oldHeight && member.oldTop < partner.oldTop + partner.oldHeight;

            if (horizontalOverlap &&
                isNearlyEqual(partner.oldTop + partner.oldHeight, member.oldTop, GAP_TOLERANCE_PX) &&
                member.newTop < partner.newTop + partner.newHeight) {
                // Partner sits directly above and the member rode up into it, so flush the member below the partner
                member.newTop = partner.newTop + partner.newHeight;
            } else if (horizontalOverlap &&
                       isNearlyEqual(member.oldTop + member.oldHeight, partner.oldTop, GAP_TOLERANCE_PX) &&
                       member.newTop + member.newHeight > partner.newTop) {
                // Partner sits directly below and the member grew down into it, so flush the member above the partner
                member.newTop = partner.newTop - member.newHeight;
            } else if (verticalOverlap &&
                       isNearlyEqual(partner.oldLeft + partner.oldWidth, member.oldLeft, GAP_TOLERANCE_PX) &&
                       member.newLeft < partner.newLeft + partner.newWidth) {
                // Partner sits directly left and the member rode into it, so flush the member to the partner's right
                member.newLeft = partner.newLeft + partner.newWidth;
            } else if (verticalOverlap &&
                       isNearlyEqual(member.oldLeft + member.oldWidth, partner.oldLeft, GAP_TOLERANCE_PX) &&
                       member.newLeft + member.newWidth > partner.newLeft) {
                // Partner sits directly right and the member grew into it, so flush the member to the partner's left
                member.newLeft = partner.newLeft - member.newWidth;
            }
        }
    }
}

/**
 * Keeps a resized display's same-side flush stack intact instead of letting the per-member reflow split or drift it.
 * Re-flushes the stack and repositions it as one unit so its centered/leading/trailing alignment survives. Pure
 * integer work over the reflow set.
 *
 * @param layout
 *            - The reflow working set, updated in place for any stacked side-neighbors that need re-flushing
 */
static void compactStackedGroups(vector<ReflowRect> &layout) {
    size_t displayCount = layout.size();
    vector<int> group;

    for (size_t anchorIndex = 0; anchorIndex < displayCount; anchorIndex++) {
        const ReflowRect &anchor = layout[anchorIndex];

        // Only a display that resized can split its side-neighbors
        if (!anchor.changed) {
            continue;
        }

        // Sides 0/1 = right/left of anchor (stack along Y); 2/3 = below/above (stack along X)
        for (int side = 0; side < 4; side++) {
            bool vertical = (side <= 1);
            group.clear();

            for (size_t memberIndex = 0; memberIndex < displayCount; memberIndex++) {
                if (memberIndex == anchorIndex) {
                    continue;
                }

                const ReflowRect &member = layout[memberIndex];
                bool adjacent = false;
                bool flushToNewEdge = false;

                if (side == 0) {
                    bool overlap = member.oldTop < anchor.oldTop + anchor.oldHeight &&
                                   anchor.oldTop < member.oldTop + member.oldHeight;
                    adjacent = overlap && member.oldLeft == anchor.oldLeft + anchor.oldWidth;
                    flushToNewEdge = member.newLeft == anchor.newLeft + anchor.newWidth;
                } else if (side == 1) {
                    bool overlap = member.oldTop < anchor.oldTop + anchor.oldHeight &&
                                   anchor.oldTop < member.oldTop + member.oldHeight;
                    adjacent = overlap && member.oldLeft + member.oldWidth == anchor.oldLeft;
                    flushToNewEdge = member.newLeft + member.newWidth == anchor.newLeft;
                } else if (side == 2) {
                    bool overlap = member.oldLeft < anchor.oldLeft + anchor.oldWidth &&
                                   anchor.oldLeft < member.oldLeft + member.oldWidth;
                    adjacent = overlap && member.oldTop == anchor.oldTop + anchor.oldHeight;
                    flushToNewEdge = member.newTop == anchor.newTop + anchor.newHeight;
                } else {
                    bool overlap = member.oldLeft < anchor.oldLeft + anchor.oldWidth &&
                                   anchor.oldLeft < member.oldLeft + member.oldWidth;
                    adjacent = overlap && member.oldTop + member.oldHeight == anchor.oldTop;
                    flushToNewEdge = member.newTop + member.newHeight == anchor.newTop;
                }

                // A genuine stack member sits on the same anchor side and is flush to its new edge
                if (adjacent && flushToNewEdge) {
                    group.push_back((int) memberIndex);
                }
            }

            // A lone side-neighbor has no stack-mate to stay flush with
            if (group.size() < 2) {
                continue;
            }

            // Order the small group along the stacking axis
            for (size_t groupIndex = 1; groupIndex < group.size(); groupIndex++) {
                int sortedIndex = group[groupIndex];
                LONG sortedStart = vertical ? layout[sortedIndex].oldTop : layout[sortedIndex].oldLeft;
                size_t insertIndex = groupIndex;

                // Shift every member that starts further along the axis up by one to open this member's place
                while (insertIndex > 0) {
                    const ReflowRect &preceding = layout[group[insertIndex - 1]];

                    if ((vertical ? preceding.oldTop : preceding.oldLeft) <= sortedStart) {
                        break;
                    }

                    group[insertIndex] = group[insertIndex - 1];
                    insertIndex--;
                }

                group[insertIndex] = sortedIndex;
            }

            // Lay each near-flush member against its predecessor so no gap opens
            bool singleFlushRun = true;

            for (size_t groupIndex = 1; groupIndex < group.size(); groupIndex++) {
                ReflowRect &previous = layout[group[groupIndex - 1]];
                ReflowRect &current = layout[group[groupIndex]];

                /*
                 * Treat members within the alignment tolerance of touching as one rigid stack and heal the small gap.
                 * Windows snapping rarely leaves a stack pixel-perfect flush (a few px of residue is common), so an
                 * exact test would miss real stacks and skip the realign; a gap wider than the tolerance is a genuine
                 * separation and is left alone
                 */
                LONG previousEnd =
                    vertical ? previous.oldTop + previous.oldHeight : previous.oldLeft + previous.oldWidth;
                LONG currentStart = vertical ? current.oldTop : current.oldLeft;
                bool flush = isNearlyEqual(currentStart, previousEnd, GAP_TOLERANCE_PX);

                if (!flush) {
                    singleFlushRun = false;
                } else if (vertical) {
                    current.newTop = previous.newTop + previous.newHeight;
                } else {
                    current.newLeft = previous.newLeft + previous.newWidth;
                }
            }

            if (!singleFlushRun) {
                continue;
            }

            /*
             * Reposition the flush stack as one unit against the anchor so a stack that was centered (or leading,
             * trailing, or near-diagonal) keeps that relationship after the anchor resizes. The per-member reflow only
             * sees each member's own alignment and loses the group's, so drive the whole run through alignPerpendicular
             */
            ReflowRect &first = layout[group.front()];
            ReflowRect &last = layout[group.back()];

            LONG groupOldStart = vertical ? first.oldTop : first.oldLeft;
            LONG groupOldEnd = vertical ? last.oldTop + last.oldHeight : last.oldLeft + last.oldWidth;
            LONG groupOldSize = groupOldEnd - groupOldStart;
            LONG groupNewSize = vertical ? (last.newTop + last.newHeight) - first.newTop
                                         : (last.newLeft + last.newWidth) - first.newLeft;

            LONG anchorOldStart = vertical ? anchor.oldTop : anchor.oldLeft;
            LONG anchorOldSize = vertical ? anchor.oldHeight : anchor.oldWidth;
            LONG anchorNewStart = vertical ? anchor.newTop : anchor.newLeft;
            LONG anchorNewSize = vertical ? anchor.newHeight : anchor.newWidth;

            // Right/left stacks prefer trailing edges when flush; above/below do not (as in placeNeighbor)
            bool preferTrailingWhenFlush = vertical;

            LONG groupNewStart =
                alignPerpendicular(true, false, anchorOldStart, anchorOldSize, anchorNewStart, anchorNewSize,
                                   groupOldStart, groupOldSize, groupNewSize, preferTrailingWhenFlush);

            LONG shift = groupNewStart - (vertical ? first.newTop : first.newLeft);

            for (int index : group) {
                if (vertical) {
                    layout[index].newTop += shift;
                } else {
                    layout[index].newLeft += shift;
                }
            }
        }
    }
}
