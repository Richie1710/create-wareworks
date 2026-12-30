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

    /**
     * The relative lang key of the goggle line for {@code status} in this role. An output selector faces a funnel or a
     * pipe and no machine, so the three statuses whose machine text names "the machine" have a text of their own
     * there ({@code gui.recipe_selector.status.outlet_<name>}); every other status reads the same in both roles
     * ({@link RecipeSelectorStatus#langKey()}).
     */
    public String statusKey(RecipeSelectorStatus status) {
        if (this == OUTLET) {
            switch (status) {
                case MACHINE_NOT_LOADED:
                    return OUTLET_STATUS_NOT_LOADED;
                case FILTER_ITEM:
                    return OUTLET_STATUS_FILTER_ITEM;
                case CONTESTED:
                    return OUTLET_STATUS_CONTESTED;
                default:
                    break;
            }
        }
        return status.langKey();
    }

    /** {@code "The funnel or pipe is not loaded"}: an output selector whose funnel or pipe is in an unloaded chunk. */
    public static final String OUTLET_STATUS_NOT_LOADED = "gui.recipe_selector.status.outlet_not_loaded";
    /** {@code "A filter item in the funnel or pipe blocks the Recipe Selector"}: never overwritten by a selector. */
    public static final String OUTLET_STATUS_FILTER_ITEM = "gui.recipe_selector.status.outlet_filter_item";
    /** {@code "Something else sets this filter too"}: another selector or another mod writes the output's filter. */
    public static final String OUTLET_STATUS_CONTESTED = "gui.recipe_selector.status.outlet_contested";
}
