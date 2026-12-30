package dev.wareworks.content.selector;

import java.util.Locale;

/**
 * What a local Recipe Selector sets for its station (issue #88, ADR-101): the machine's recipe filter, or the filter of
 * one of the station's outputs (a brass funnel, a brass belt funnel or a Smart Fluid Pipe). Saved by {@link #name()},
 * so a constant is never renamed; a save without a role is a machine selector.
 */
public enum SelectorRole {
    /** The station's machine selector (ADR-085): the one that decides when a line may switch. */
    MACHINE,
    /** An output selector: follows the machine's line key and never decides a switch itself. */
    OUTLET;

    /** The role saved as {@code name}; unknown or absent reads as {@link #MACHINE}. */
    public static SelectorRole byName(String name) {
        if (name == null)
            return MACHINE;
        String upper = name.toUpperCase(Locale.ROOT);
        for (SelectorRole role : values()) {
            if (role.name().equals(upper))
                return role;
        }
        return MACHINE;
    }
}
