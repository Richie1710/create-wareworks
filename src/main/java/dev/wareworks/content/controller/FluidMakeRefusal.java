package dev.wareworks.content.controller;

import java.util.Objects;
import java.util.Optional;

import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.stock.RestockOutcome;

/**
 * Why a Fluid Output with the make option on cannot have its fluid made (issue #84, ADR-098): the outcome of its last
 * make evaluation and the ingredient that outcome names as missing. Derived, never saved; refreshed by the evaluation and
 * dropped when the output's need falls below 1, an order is started for it, or its demand id is renewed.
 * <p>
 * The goggles compare only {@link #outcome} and {@link #about}; {@link #atTick} is the server tick the refusal was made,
 * used only to throttle the evaluation of pulses (plan P7), never synced or shown.
 *
 * @param outcome one of {@code WareworksLang#FLUID_MAKE_REASONS}
 * @param about   the missing ingredient the outcome names, with its data components
 * @param atTick  the server tick of the evaluation that made this refusal
 */
public record FluidMakeRefusal(RestockOutcome outcome, Optional<ItemKey> about, long atTick) {
    public FluidMakeRefusal {
        Objects.requireNonNull(outcome, "outcome");
        if (about == null)
            about = Optional.empty();
    }

    /** Whether {@code other} shows the same in the goggles: the same outcome about the same ingredient. */
    public boolean showsAs(FluidMakeRefusal other) {
        return other != null && outcome == other.outcome && about.equals(other.about);
    }
}
