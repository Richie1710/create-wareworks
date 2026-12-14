package dev.wareworks.content.crane;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.content.crane.head.HeldItems;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemTypeSummaries;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.StorageAddress;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CraneThroughput;
import dev.wareworks.core.crane.RemainingTrip;
import dev.wareworks.core.inventory.KeyCount;
import dev.wareworks.util.CraneTrafficLang;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.lang.LangBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * What the goggle tooltip of a stacker crane shows and what M4 rendering needs besides the pose, as synced to clients:
 * phase, pause reason, the current job, the held items by item <b>type</b> and the aisle letters of the warehouse the
 * linked controller runs.
 * <p>
 * <b>One letter per branch</b> (M21, ADR-033). A warehouse is a rail network of straight branches, each with its own
 * aisle letter, and a crane drives all of them — so a job "from the input on aisle A to a rack on aisle B" has to say
 * so. Before M21 there was a single letter here, which was right because there was a single aisle; with a warehouse
 * that bends it would name every rack of every aisle with the letter of the one at the dock.
 * <p>
 * The synced size is bounded: a few enum names, at most {@value #MAX_HELD_ENTRIES} item ids, one job summary, at most
 * {@link StorageAddress#AISLE_COUNT} letters (a warehouse can never have more branches than the address format has
 * letters) and the ten ints of a {@link CraneThroughput}; no item components ever leave the server. Reading never
 * throws.
 *
 * @param phase        state machine phase
 * @param pauseReason  why the crane is paused, {@link CranePauseReason#NONE} if it is not
 * @param job          the current job
 * @param held         held item types with amounts, at most {@value #MAX_HELD_ENTRIES}
 * @param aisleLetters the aisle letter of each branch of the linked warehouse, branch {@value
 *                     RackPosition#FIRST_BRANCH} first; {@value #NO_LETTER} for a branch without one, and an empty
 *                     string without a controller (for addresses)
 * @param throughput   what the machine got done in the rolling minute behind it (M25, issue #16, ADR-039), or empty
 *                     when nothing has been measured, nothing worked and nothing was delivered — a measurement with
 *                     nothing in it is normalised away here, so a parked crane's tooltip and its update tag are
 *                     byte-for-byte what they were before this feature
 * @param traffic      what this crane's goggles say about the other cranes of its warehouse (issue #14, ADR-075):
 *                     its number, why it waits and for whom, the rails it has reserved. Empty for a warehouse of one
 *                     crane, which therefore syncs exactly what it did up to 0.17.1 ({@link CraneTrafficInfo})
 */
public record CraneGoggleInfo(CranePhase phase, CranePauseReason pauseReason, Optional<CraneJobSummary> job,
                              List<KeyCount<Item>> held, String aisleLetters,
                              Optional<CraneThroughput> throughput, Optional<CraneTrafficInfo> traffic) {
    /** Most held entries synced. */
    public static final int MAX_HELD_ENTRIES = 4;
    /** Stands for a branch that carries no aisle letter, so the letters of the branches behind it stay readable. */
    public static final char NO_LETTER = '?';
    public static final CraneGoggleInfo NONE = new CraneGoggleInfo(CranePhase.IDLE, CranePauseReason.NONE,
            Optional.empty(), List.of(), "", Optional.empty(), Optional.empty());

    private static final String PHASE = "Phase";
    private static final String PAUSE = "Pause";
    private static final String JOB = "Job";
    private static final String HELD = "Held";
    private static final String ITEM = "Item";
    private static final String COUNT = "Count";
    /**
     * Save and packet key of the aisle letters. Up to 0.5.0 this held the single letter of the single aisle, which is
     * exactly what the first character means now, so a crane saved then reads back with the same address.
     */
    private static final String LETTER = "Letter";
    /** Save and packet key of the throughput, as {@link CraneThroughput#pack()} (M25, issue #16). */
    private static final String THROUGHPUT = "Throughput";
    /**
     * Packet key of the traffic info, as {@link CraneTrafficInfo#pack()} (issue #14). Written only for a crane of a
     * warehouse with several cranes.
     */
    private static final String TRAFFIC = "Traffic";

    public CraneGoggleInfo {
        if (phase == null)
            phase = CranePhase.IDLE;
        if (pauseReason == null)
            pauseReason = CranePauseReason.NONE;
        if (job == null)
            job = Optional.empty();
        held = held == null ? List.of() : List.copyOf(held.subList(0, Math.min(held.size(), MAX_HELD_ENTRIES)));
        aisleLetters = sanitizeLetters(aisleLetters);
        // A window that holds nothing worth showing is no window: the status and pause lines already say that the
        // machine is standing still, and the mod's rule is to leave a zero out entirely rather than print it.
        throughput = throughput == null ? Optional.empty() : throughput.filter(measured -> !measured.isEmpty());
        if (traffic == null)
            traffic = Optional.empty();
    }

    /** The summary of a crane of a warehouse with one crane, which has nothing to say about other cranes. */
    public CraneGoggleInfo(CranePhase phase, CranePauseReason pauseReason, Optional<CraneJobSummary> job,
                           List<KeyCount<Item>> held, String aisleLetters, Optional<CraneThroughput> throughput) {
        this(phase, pauseReason, job, held, aisleLetters, throughput, Optional.empty());
    }

    /**
     * This summary with {@code measured} as its throughput — {@code null} or a window with nothing in it meaning none.
     * Returns {@code this} when nothing changes, so the common case (nobody is watching the dock) allocates nothing.
     */
    public CraneGoggleInfo withThroughput(@Nullable CraneThroughput measured) {
        Optional<CraneThroughput> wanted = measured == null || measured.isEmpty() ? Optional.empty()
                : Optional.of(measured);
        return wanted.equals(throughput) ? this
                : new CraneGoggleInfo(phase, pauseReason, job, held, aisleLetters, wanted, traffic);
    }

    /**
     * The letters as they are synced: at most {@link StorageAddress#AISLE_COUNT} of them, anything that is not an aisle
     * letter as {@value #NO_LETTER}, and no trailing placeholders — so a warehouse of one lettered aisle syncs the one
     * character it always did, and a broken packet can never make an address out of a stray byte.
     */
    private static String sanitizeLetters(String letters) {
        if (letters == null || letters.isEmpty())
            return "";
        int length = Math.min(letters.length(), StorageAddress.AISLE_COUNT);
        while (length > 0 && !StorageAddress.isValidAisle(letters.charAt(length - 1)))
            length--;
        StringBuilder sanitized = new StringBuilder(length);
        for (int branch = 0; branch < length; branch++) {
            char letter = letters.charAt(branch);
            sanitized.append(StorageAddress.isValidAisle(letter) ? letter : NO_LETTER);
        }
        return sanitized.toString();
    }

    /** The aisle letter of one branch, empty when that branch has none (or the warehouse has no such branch). */
    public Optional<Character> letterOf(int branch) {
        if (branch < 0 || branch >= aisleLetters.length())
            return Optional.empty();
        char letter = aisleLetters.charAt(branch);
        return StorageAddress.isValidAisle(letter) ? Optional.of(letter) : Optional.empty();
    }

    /** The aisle letter of the branch at the dock — the whole warehouse of every build that never bends. */
    public Optional<Character> aisleLetter() {
        return letterOf(RackPosition.FIRST_BRANCH);
    }

    /**
     * The text of one rail of the warehouse, {@code A-07} with the letter of its branch, otherwise the letter-less
     * {@code 07}: where another crane holds the rails, and where a reserved stretch starts and ends (issue #14).
     */
    public String railAddress(int branch, int x) {
        String position = String.format(Locale.ROOT, "%02d", Math.max(0, x));
        return letterOf(branch).map(letter -> letter + "-" + position).orElse(position);
    }

    /** Held items by item type (in pick order), capped at {@value #MAX_HELD_ENTRIES} entries. */
    public static List<KeyCount<Item>> heldByType(HeldItems items) {
        List<KeyCount<Item>> result = new ArrayList<>();
        for (HeldItems.Entry entry : items.entries()) {
            if (result.size() >= MAX_HELD_ENTRIES)
                break;
            result.add(new KeyCount<>(entry.key().getItem(), entry.count()));
        }
        return result;
    }

    /** Total held amount over the synced entries. */
    public long heldCount() {
        long total = 0;
        for (KeyCount<Item> entry : held)
            total += entry.count();
        return total;
    }

    /**
     * The address text of a rack position: {@code A-03-07R} with the letter of the branch the position is <b>on</b>,
     * otherwise the letter-less {@code 03-07R}.
     */
    public String address(RackPosition rack) {
        Optional<Character> letter = letterOf(rack.branch());
        if (letter.isPresent() && rack.y() < StorageAddress.MAX_LEVEL)
            return StorageAddress.of(letter.get(), rack).format();
        return String.format(Locale.ROOT, "%02d-%02d%c", rack.y() + 1, rack.x(), rack.side().letter());
    }

    /**
     * Adds the crane lines for goggles (client only): status, pause reason, current job with its route and, if
     * {@code withHeld}, the held items or "Grabber empty" — and the throughput headline, if one was measured.
     * <p>
     * The short form of {@link #addGoggleLines(List, int, boolean, boolean, boolean)}: no breakdown, and therefore no
     * question about whether the warehouse bends.
     */
    public void addGoggleLines(List<Component> tooltip, int indent, boolean withHeld) {
        addGoggleLines(tooltip, indent, withHeld, false, false);
    }

    /**
     * Adds the crane lines for goggles (client only).
     *
     * @param withHeld whether to list what the handling head carries
     * @param detailed whether to add the throughput breakdown and the trip counts below the headline; the dock shows
     *                 them, the controller shows the headline alone because its tooltip is already long
     * @param bending  whether the warehouse has more than one aisle, which decides whether the breakdown names the
     *                 turning share at all: a straight aisle structurally never yaws, so the term would be a permanent
     *                 {@code 0 %} there
     */
    public void addGoggleLines(List<Component> tooltip, int indent, boolean withHeld, boolean detailed,
            boolean bending) {
        addGoggleLines(tooltip, indent, withHeld, detailed, bending, OptionalLong.empty());
    }

    /**
     * Adds the crane lines for goggles (client only), with what a crane of a warehouse with several says about the
     * others in the detailed form (issue #14, ADR-075 §15.1): why it waits and for whom right under its status, the
     * time its job still takes and the rails it has reserved under the job, and a mast note under the held items. A
     * crane without {@link #traffic} draws exactly the lines it always drew.
     *
     * @param remainingTicks what the current job still takes ({@code core.crane.RemainingTrip}), worked out by the
     *                       caller from the pose it has; shown for a crane of a warehouse with several
     */
    public void addGoggleLines(List<Component> tooltip, int indent, boolean withHeld, boolean detailed,
            boolean bending, OptionalLong remainingTicks) {
        Optional<CraneTrafficInfo> shownTraffic = detailed ? traffic : Optional.empty();
        WareworksLang.craneStatus(traffic.flatMap(CraneTrafficLang::statusKey)
                .orElse(WareworksLang.cranePhaseKey(phase))).forGoggles(tooltip, indent);
        if (pauseReason != CranePauseReason.NONE)
            WareworksLang.cranePaused(pauseReason.langKey()).forGoggles(tooltip, indent);
        shownTraffic.flatMap(info -> CraneTrafficLang.trafficLine(info, railAddress(info.heldBranch(), info.heldX())))
                .ifPresent(line -> line.forGoggles(tooltip, indent));
        job.ifPresent(summary -> {
            WareworksLang.craneJob(summary.type(), summary.targetKind(), summary.item(), summary.amount())
                    .forGoggles(tooltip, indent);
            WareworksLang.craneRoute(address(summary.source()), address(summary.target())).forGoggles(tooltip,
                    indent + 1);
            if (shownTraffic.isPresent() && remainingTicks.isPresent())
                CraneTrafficLang.tripLeft(RemainingTrip.seconds(remainingTicks.getAsLong()),
                        shownTraffic.get().line().isWaiting()).forGoggles(tooltip, indent + 1);
        });
        shownTraffic.filter(CraneTrafficInfo::hasReservation)
                .ifPresent(info -> CraneTrafficLang.reserved(railAddress(info.fromBranch(), info.fromX()),
                        railAddress(info.toBranch(), info.toX())).forGoggles(tooltip, indent + 1));
        if (withHeld)
            addHeldLines(tooltip, indent);
        shownTraffic.filter(info -> info.servedLevels() > 0)
                .ifPresent(info -> CraneTrafficLang.mastServed(info.servedLevels()).forGoggles(tooltip, indent));
        // Last, and only when something was really measured: the numbers answer "is the machine my bottleneck", which
        // is the question a player asks after reading what it is doing right now, not before.
        throughput.ifPresent(measured -> CraneThroughputLines.addGoggleLines(tooltip, indent, measured, detailed,
                bending));
    }

    /**
     * The dock's goggle line for a fitted Crane Beacon: {@code "Beacon: <colour>"}, the colour as the name of the dye
     * whose colour it is exactly (one dye on an undyed beacon), otherwise as {@code #RRGGBB}, drawn in that colour.
     */
    public static LangBuilder beaconLine(ItemStack beacon) {
        int color = CraneBeaconItem.colorOf(beacon);
        Component name = null;
        for (DyeColor dye : DyeColor.values())
            if ((dye.getTextureDiffuseColor() & 0xFFFFFF) == color) {
                name = Component.translatable("color.minecraft." + dye.getName());
                break;
            }
        if (name == null)
            name = Component.literal(String.format(Locale.ROOT, "#%06X", color));
        return WareworksLang.translate(WareworksLang.GOGGLES_CRANE_BEACON,
                name.copy().withStyle(style -> style.withColor(color))).style(ChatFormatting.GRAY);
    }

    /**
     * The dock's goggle line for a fitted Crane Fluid Tank (issue #70): {@code "Tank: Lava 750 / 4000 mB"}, or
     * {@code "Tank: empty"}.
     */
    public static LangBuilder tankLine(CraneTank tank) {
        Optional<FluidKey> fluid = tank.fluid();
        if (fluid.isEmpty())
            return WareworksLang.translate(WareworksLang.GOGGLES_CRANE_TANK_EMPTY).style(ChatFormatting.DARK_GRAY);
        return WareworksLang.translate(WareworksLang.GOGGLES_CRANE_TANK,
                WareworksLang.builder().add(fluid.get().hoverName().copy()).style(ChatFormatting.WHITE),
                WareworksLang.number(tank.millibuckets()).style(ChatFormatting.GOLD),
                WareworksLang.number(CraneTank.CAPACITY_MB)).style(ChatFormatting.GRAY);
    }

    private void addHeldLines(List<Component> tooltip, int indent) {
        if (held.isEmpty()) {
            WareworksLang.translate(WareworksLang.GOGGLES_CRANE_HEAD_EMPTY).style(ChatFormatting.DARK_GRAY)
                    .forGoggles(tooltip, indent);
            return;
        }
        WareworksLang.translate(WareworksLang.GOGGLES_CRANE_HOLDING).style(ChatFormatting.GRAY).forGoggles(tooltip,
                indent);
        for (KeyCount<Item> entry : held)
            WareworksLang.itemCount(entry.key(), entry.count()).forGoggles(tooltip, indent + 1);
    }

    /** Writes this summary into {@code tag}. Never throws. */
    public void write(CompoundTag tag) {
        tag.putString(PHASE, phase.name());
        tag.putString(PAUSE, pauseReason.name());
        job.ifPresent(summary -> {
            CompoundTag jobTag = new CompoundTag();
            summary.write(jobTag);
            tag.put(JOB, jobTag);
        });
        ListTag heldTag = new ListTag();
        for (KeyCount<Item> entry : held) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putString(ITEM, ItemTypeSummaries.itemId(entry.key()));
            entryTag.putLong(COUNT, entry.count());
            heldTag.add(entryTag);
        }
        tag.put(HELD, heldTag);
        if (!aisleLetters.isEmpty())
            tag.putString(LETTER, aisleLetters);
        // Omitted entirely while nothing was measured, which is every dock nobody has looked at through goggles and
        // every crane that has stood still for a minute (M25, issue #16).
        throughput.ifPresent(measured -> tag.putIntArray(THROUGHPUT, measured.pack()));
        // Only a crane of a warehouse with several cranes has one (issue #14), so one crane's tag is unchanged.
        traffic.ifPresent(info -> tag.putIntArray(TRAFFIC, info.pack()));
    }

    /** Reads a summary written by {@link #write}. Never throws; invalid data reads as empty values. */
    public static CraneGoggleInfo read(CompoundTag tag) {
        List<KeyCount<Item>> held = new ArrayList<>();
        ListTag heldTag = tag.getList(HELD, Tag.TAG_COMPOUND);
        for (int i = 0; i < heldTag.size() && held.size() < MAX_HELD_ENTRIES; i++) {
            CompoundTag entryTag = heldTag.getCompound(i);
            long count = entryTag.getLong(COUNT);
            if (count > 0)
                ItemTypeSummaries.itemById(entryTag.getString(ITEM)).ifPresent(item -> held.add(new KeyCount<>(item, count)));
        }
        return new CraneGoggleInfo(CranePhase.byName(tag.getString(PHASE)).orElse(CranePhase.IDLE),
                CranePauseReason.byName(tag.getString(PAUSE)),
                tag.contains(JOB, Tag.TAG_COMPOUND) ? CraneJobSummary.read(tag.getCompound(JOB)) : Optional.empty(), held,
                tag.getString(LETTER),
                tag.contains(THROUGHPUT, Tag.TAG_INT_ARRAY) ? CraneThroughput.unpack(tag.getIntArray(THROUGHPUT))
                        : Optional.empty(),
                tag.contains(TRAFFIC, Tag.TAG_INT_ARRAY) ? CraneTrafficInfo.unpack(tag.getIntArray(TRAFFIC))
                        : Optional.empty());
    }
}
