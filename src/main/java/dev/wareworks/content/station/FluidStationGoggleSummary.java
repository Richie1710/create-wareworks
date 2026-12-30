package dev.wareworks.content.station;

import java.util.Locale;
import java.util.Optional;

import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.stock.RestockOutcome;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * What the goggles of a fluid intake (and from Task 5 a fluid output) show beyond the station's shared summary, as
 * synced to clients (issue #77, ADR-094). The tank contents travel beside it in the block's own client packet; this
 * record holds only the two pieces of server knowledge: the fluid the pipe last offered and the intake refused because
 * it does not travel through its bucket, and why the station waits for a crane.
 * <p>
 * Bounded: one fluid id, one reason name, and for a fluid output (issue #84, ADR-098) a number, one outcome name and one
 * item key. Each is written only while present, so an ordinary station's packet grows by nothing; an intake never has
 * the make fields. Reading never throws.
 *
 * @param refusedFluid the id of the fluid refused at the pipe for having no bucket, {@code ""} for none
 * @param waiting      why the station's fluid waits for a crane, if the dispatch said so
 * @param awaited      whether an open order of the warehouse makes the fluid the intake holds, so a crane collects it
 *                     before other work (issue #82, ADR-096); written only while true
 * @param makingMb     millibuckets the open production orders backed by a fluid output's demand still make for it
 *                     (issue #84, ADR-098); written only while above 0
 * @param makeRefused  why a fluid output with the make option on cannot have its fluid made (issue #84)
 * @param makeAbout    the ingredient that refusal names as missing, with its data components
 */
public record FluidStationGoggleSummary(String refusedFluid, Optional<NoJobReason> waiting, boolean awaited,
        long makingMb, Optional<RestockOutcome> makeRefused, Optional<ItemKey> makeAbout) {
    public static final FluidStationGoggleSummary NONE = new FluidStationGoggleSummary("", Optional.empty());

    private static final String REFUSED = "Refused";
    private static final String WAITING = "Waiting";
    private static final String AWAITED = "Awaited";
    private static final String MAKING = "Making";
    private static final String MAKE_REFUSED = "MakeRefused";
    private static final String MAKE_ABOUT = "MakeAbout";

    public FluidStationGoggleSummary {
        if (refusedFluid == null)
            refusedFluid = "";
        if (waiting == null)
            waiting = Optional.empty();
        makingMb = Math.max(0L, makingMb);
        if (makeRefused == null)
            makeRefused = Optional.empty();
        if (makeAbout == null)
            makeAbout = Optional.empty();
    }

    /** A summary with nothing being made: the shape before issue #84. */
    public FluidStationGoggleSummary(String refusedFluid, Optional<NoJobReason> waiting, boolean awaited) {
        this(refusedFluid, waiting, awaited, 0L, Optional.empty(), Optional.empty());
    }

    /** A summary of a fluid no order waits for: the shape before issue #82. */
    public FluidStationGoggleSummary(String refusedFluid, Optional<NoJobReason> waiting) {
        this(refusedFluid, waiting, false);
    }

    /** This summary with a fluid output's make fields (issue #84, ADR-098). */
    public FluidStationGoggleSummary withMaking(long makingMb, Optional<RestockOutcome> refused,
            Optional<ItemKey> about) {
        return new FluidStationGoggleSummary(refusedFluid, waiting, awaited, makingMb, refused, about);
    }

    public void write(CompoundTag tag, HolderLookup.Provider registries) {
        if (!refusedFluid.isEmpty())
            tag.putString(REFUSED, refusedFluid);
        waiting.ifPresent(reason -> tag.putString(WAITING, reason.name()));
        if (awaited)
            tag.putBoolean(AWAITED, true);
        if (makingMb > 0)
            tag.putLong(MAKING, makingMb);
        makeRefused.ifPresent(outcome -> tag.putString(MAKE_REFUSED, outcome.name()));
        makeAbout.ifPresent(key -> key.saveTo(tag, MAKE_ABOUT, registries));
    }

    public static FluidStationGoggleSummary read(CompoundTag tag, HolderLookup.Provider registries) {
        String refused = tag.getString(REFUSED);
        Optional<NoJobReason> waiting = Optional.empty();
        if (tag.contains(WAITING, Tag.TAG_STRING)) {
            try {
                waiting = Optional.of(NoJobReason.valueOf(tag.getString(WAITING).toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // a reason this build does not know: shown as none
            }
        }
        Optional<RestockOutcome> makeRefused = Optional.empty();
        if (tag.contains(MAKE_REFUSED, Tag.TAG_STRING)) {
            try {
                makeRefused = Optional.of(RestockOutcome.valueOf(tag.getString(MAKE_REFUSED).toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // an outcome this build does not know: shown as none
            }
        }
        Optional<ItemKey> makeAbout = ItemKey.loadFrom(tag, MAKE_ABOUT, registries);
        return new FluidStationGoggleSummary(refused, waiting, tag.getBoolean(AWAITED), tag.getLong(MAKING),
                makeRefused, makeAbout);
    }
}
