package dev.wareworks.content.crane;

import java.util.Objects;
import java.util.Optional;

import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.item.ItemTypeSummaries;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.warehouse.LocationKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;

/**
 * What goggles show about a crane's current job (crane and controller tooltips), as synced to clients: the type, the item
 * <b>type</b> (never item components, so the size is bounded; {@code docs/architecture.md}, goggle data notes), the
 * amount and both rack positions. Reading never throws.
 *
 * @param type       store or retrieve
 * @param item       the item type
 * @param amount     the held amount once picked, before that the planned amount
 * @param source     aisle-local source position
 * @param target     aisle-local target position (changes on a reroute)
 * @param targetKind what kind of location the target is, which a reroute may change together with the position. Synced
 *                   since M17 (issue #12), because the job type alone no longer says what the crane is doing: a
 *                   {@link JobType#STORE} job whose target is an {@link LocationKind#OUTPUT} is the warehouse
 *                   <b>handing items over</b> through an accepting port, and every surface that names the activity —
 *                   goggles and the "Crane Status" display source — has to say so rather than "Storing"
 */
public record CraneJobSummary(JobType type, Item item, int amount, RackPosition source, RackPosition target,
                              LocationKind targetKind) {
    private static final String TYPE = "Type";
    private static final String ITEM = "Item";
    private static final String AMOUNT = "Amount";
    private static final String SOURCE = "Source";
    private static final String TARGET = "Target";
    private static final String X = "X";
    private static final String Y = "Y";
    private static final String SIDE = "Side";
    /**
     * Branch of a rack position, <b>written only when it is not</b> {@link RackPosition#FIRST_BRANCH} (M21, ADR-033).
     * A warehouse with one aisle therefore sends and saves exactly the bytes it did before the field existed.
     */
    private static final String BRANCH = "B";
    private static final String TARGET_KIND = "TargetKind";

    /**
     * Whether the {@code PICK} phase of this job pumps fluid out of a bay into the crane's tank (issue #70): a pour trip
     * to a production station. A tank return trip ({@code TransportJob#tankReturn}) takes the tank's own fluid on at its
     * pick and pumps nothing, so the drawn level stands.
     */
    public boolean pumpsAtPick() {
        return type.carriesFluid() && targetKind != LocationKind.STORAGE;
    }

    public CraneJobSummary {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        // Tolerant, like every other goggle record: a packet without the kind reads as the type's planned target.
        if (targetKind == null || !type.allowsTarget(targetKind))
            targetKind = type.plannedTargetKind();
        amount = Math.max(0, amount);
    }

    /**
     * Whether the crane is handing items <b>out of</b> the warehouse through an accepting port rather than storing them
     * (M17, issue #12): a store job with an output station as its target.
     */
    public boolean handsOver() {
        return type == JobType.STORE && targetKind == LocationKind.OUTPUT;
    }

    /** The summary of {@code job}. */
    public static CraneJobSummary of(TransportJob<ItemKey, RackPosition> job) {
        return new CraneJobSummary(job.type(), job.key().getItem(), job.picked() ? job.heldAmount() : job.plannedAmount(),
                job.source(), job.target(), job.targetKind());
    }

    /** Writes this summary into {@code tag}. Never throws. */
    public void write(CompoundTag tag) {
        tag.putString(TYPE, type.name());
        tag.putString(ITEM, ItemTypeSummaries.itemId(item));
        tag.putInt(AMOUNT, amount);
        tag.put(SOURCE, writeRack(source));
        tag.put(TARGET, writeRack(target));
        tag.putString(TARGET_KIND, targetKind.name());
    }

    /** Reads a summary written by {@link #write}; empty for missing or invalid data. Never throws. */
    public static Optional<CraneJobSummary> read(CompoundTag tag) {
        Optional<JobType> type = JobType.byName(tag.getString(TYPE));
        Optional<Item> item = ItemTypeSummaries.itemById(tag.getString(ITEM));
        Optional<RackPosition> source = readRack(tag.getCompound(SOURCE));
        Optional<RackPosition> target = readRack(tag.getCompound(TARGET));
        if (type.isEmpty() || item.isEmpty() || source.isEmpty() || target.isEmpty())
            return Optional.empty();
        // A missing or unknown kind falls back to the type's planned target in the canonical constructor.
        return Optional.of(new CraneJobSummary(type.get(), item.get(), tag.getInt(AMOUNT), source.get(), target.get(),
                LocationKind.byName(tag.getString(TARGET_KIND)).orElse(null)));
    }

    /**
     * NBT form of a rack position: {@code {X: int, Y: int, Side: "L"|"R", B?: int}}. {@code B} is the branch and is
     * <b>omitted when it is</b> {@link RackPosition#FIRST_BRANCH}, so a one-aisle warehouse writes the same bytes it
     * wrote before M21.
     */
    static CompoundTag writeRack(RackPosition rack) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(X, rack.x());
        tag.putInt(Y, rack.y());
        tag.putString(SIDE, String.valueOf(rack.side().letter()));
        if (rack.branch() != RackPosition.FIRST_BRANCH)
            tag.putInt(BRANCH, rack.branch());
        return tag;
    }

    /**
     * Reads a rack position written by {@link #writeRack}; empty unless it lies within the address limits. A missing
     * {@code B} is {@link RackPosition#FIRST_BRANCH}, which is what every position written before M21 is.
     */
    static Optional<RackPosition> readRack(CompoundTag tag) {
        if (!tag.contains(X, Tag.TAG_INT) || !tag.contains(Y, Tag.TAG_INT))
            return Optional.empty();
        String sideText = tag.getString(SIDE);
        Optional<Side> side = sideText.length() == 1 ? Side.fromLetter(sideText.charAt(0)) : Optional.empty();
        int x = tag.getInt(X);
        int y = tag.getInt(Y);
        int branch = tag.contains(BRANCH, Tag.TAG_INT) ? tag.getInt(BRANCH) : RackPosition.FIRST_BRANCH;
        if (side.isEmpty() || x < 0 || x > AisleGeometry.MAX_LENGTH || y < 0 || y >= AisleGeometry.MAX_HEIGHT
                || branch < RackPosition.FIRST_BRANCH || branch > RackPosition.MAX_BRANCH)
            return Optional.empty();
        return Optional.of(new RackPosition(branch, x, y, side.get()));
    }
}
