package dev.wareworks.content.listdesk;

import java.util.Optional;

/**
 * What a List Desk screen asks the server for (issue #59, spec §5.3 to §5.8). It travels by name in
 * {@code ListDeskActionPayload}, so a build that does not know an action reads it as none and the server drops it.
 */
public enum ListDeskAction {
    /** Append a ghost with amount 1. */
    ADD_ITEM,
    /** Put a ghost in place of the one at an index; the new one starts at amount 1. */
    SET_ITEM,
    /** Remove the line at an index, if it still shows the key the screen saw there. */
    REMOVE,
    /** Set the amount of the line at an index, clamped, if it still shows the key the screen saw there. */
    SET_AMOUNT,
    /** Read the clipboard in the slot into an empty desk. */
    LOAD,
    /** Read the clipboard in the slot in place of the desk's list (the confirmed Load). */
    LOAD_REPLACE,
    /** Write the list onto a blank Create clipboard in the slot. */
    WRITE,
    /** Write the list onto the clipboard in the slot whatever it carries (the confirmed Write). */
    WRITE_OVERWRITE,
    /** Empty the whole list (always confirmed by the screen). */
    CLEAR;

    /** The action called {@code name}, empty for a name this build does not know. */
    public static Optional<ListDeskAction> byName(String name) {
        if (name == null)
            return Optional.empty();
        for (ListDeskAction action : values()) {
            if (action.name().equals(name))
                return Optional.of(action);
        }
        return Optional.empty();
    }
}
