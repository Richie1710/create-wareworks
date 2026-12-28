package dev.wareworks.content.station;

import java.util.Locale;
import java.util.Optional;

import dev.wareworks.core.job.NoJobReason;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * What the goggles of a fluid intake (and from Task 5 a fluid output) show beyond the station's shared summary, as
 * synced to clients (issue #77, ADR-094). The tank contents travel beside it in the block's own client packet; this
 * record holds only the two pieces of server knowledge: the fluid the pipe last offered and the intake refused because
 * it does not travel through its bucket, and why the station waits for a crane.
 * <p>
 * Bounded: one fluid id and one reason name. Both are written only while present, so an ordinary station's packet
 * grows by nothing. Reading never throws.
 *
 * @param refusedFluid the id of the fluid refused at the pipe for having no bucket, {@code ""} for none
 * @param waiting      why the station's fluid waits for a crane, if the dispatch said so
 */
public record FluidStationGoggleSummary(String refusedFluid, Optional<NoJobReason> waiting) {
    public static final FluidStationGoggleSummary NONE = new FluidStationGoggleSummary("", Optional.empty());

    private static final String REFUSED = "Refused";
    private static final String WAITING = "Waiting";

    public FluidStationGoggleSummary {
        if (refusedFluid == null)
            refusedFluid = "";
        if (waiting == null)
            waiting = Optional.empty();
    }

    public void write(CompoundTag tag) {
        if (!refusedFluid.isEmpty())
            tag.putString(REFUSED, refusedFluid);
        waiting.ifPresent(reason -> tag.putString(WAITING, reason.name()));
    }

    public static FluidStationGoggleSummary read(CompoundTag tag) {
        String refused = tag.getString(REFUSED);
        Optional<NoJobReason> waiting = Optional.empty();
        if (tag.contains(WAITING, Tag.TAG_STRING)) {
            try {
                waiting = Optional.of(NoJobReason.valueOf(tag.getString(WAITING).toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // a reason this build does not know: shown as none
            }
        }
        return new FluidStationGoggleSummary(refused, waiting);
    }
}
