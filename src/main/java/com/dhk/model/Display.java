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
package com.dhk.model;

import java.util.List;
import java.util.Map;

/**
 * Defines the model for a Display. The id, active number of hot key slots, array list of hot key slots, and action hot
 * keys are initialized here.
 *
 * @author Jonathan R. Miller
 */
public class Display {

    private String id;
    private int number;
    private int numOfActiveSlots;
    private List<Slot> slots;
    private Map<DisplayAction, HotKey> actionHotKeys;

    /**
     * Constructor for the {@link Display} class.
     *
     * @param id
     *            - The stable ID of the display
     * @param number
     *            - The Windows Display Settings number of the display
     * @param numOfActiveSlots
     *            - The number of active hot key slots for the display
     * @param slots
     *            - The list of active hot key slots for the display
     * @param actionHotKeys
     *            - The hot key of each action for the display
     */
    public Display(String id, int number, int numOfActiveSlots, List<Slot> slots,
            Map<DisplayAction, HotKey> actionHotKeys) {
        this.id = id;
        this.number = number;
        this.numOfActiveSlots = numOfActiveSlots;
        this.slots = slots;
        this.actionHotKeys = actionHotKeys;
    }

    /**
     * Gets the stable ID of the display.
     *
     * @return The stable ID of the display
     */
    public String getId() {
        return id;
    }

    /**
     * Gets the Windows Display Settings number of the display.
     *
     * @return The Windows Display Settings number of the display
     */
    public int getNumber() {
        return number;
    }

    /**
     * Gets the number of active hot key slots for the display.
     *
     * @return The number of active hot key slots for the display
     */
    public int getNumOfActiveSlots() {
        return numOfActiveSlots;
    }

    /**
     * Sets the number of active hot key slots for the display.
     *
     * @param numOfActiveSlots
     *            - The number of active hot key slots for the display
     */
    public void setNumOfActiveSlots(int numOfActiveSlots) {
        this.numOfActiveSlots = numOfActiveSlots;
    }

    /**
     * Gets a requested active hot key slot for the display.
     *
     * @param slotIndex
     *            - The index of the active hot key slot to get
     *
     * @return The requested active hot key slot for the display
     */
    public Slot getSlot(int slotIndex) {
        return slots.get(slotIndex);
    }

    /**
     * Gets the hot key that performs the given action on the display.
     *
     * @param action
     *            - The action to get the hot key for
     *
     * @return The hot key of the given action
     */
    public HotKey getActionHotKey(DisplayAction action) {
        return actionHotKeys.get(action);
    }

    /**
     * Sets the hot key that performs the given action on the display.
     *
     * @param action
     *            - The action to set the hot key for
     * @param hotKey
     *            - The new hot key of the given action
     */
    public void setActionHotKey(DisplayAction action, HotKey hotKey) {
        actionHotKeys.put(action, hotKey);
    }

}
