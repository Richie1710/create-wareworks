package dev.wareworks.content.crane;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.wareworks.config.WareworksConfig;
import dev.wareworks.core.address.Heading;
import dev.wareworks.core.cranedoor.CraneDoorOpening;
import dev.wareworks.core.cranedoor.CraneDoorStack;
import dev.wareworks.core.cranedoor.CraneDoorStack.Cell;
import dev.wareworks.core.cranedoor.DoorCrane;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The block entity of every crane door block, sill and part alike (issue #64, design §5.1, §5.3). Client state only:
 * nothing is saved and nothing is synced, because for the game the door is always a closed full block.
 * <p>
 * The lowest block of a stack (its <b>lead</b>, {@link CraneDoorStack#isLead}) draws the curtains of the whole stack
 * ({@code client.render.CraneDoorRenderer}). On every client tick a lead re-reads its column, at most
 * {@code maxMastHeight + 1} blocks up and, for a part, as many down to find a rail below ({@link CraneDoorStack#railBelow});
 * then it steps its opening animation towards {@link CraneDoorOpening#desired} for the cranes on its line, which it takes
 * from {@link ClientDockIndex}, never from a search of the world. Without any rail below a stack stays closed.
 * <p>
 * Each frame the renderer draws exactly {@link #openness(float)}: the animation, but never less open than
 * {@link CraneDoorOpening#required} for the cranes at the exact position they are drawn at in that frame.
 */
public class CraneDoorBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation {
    private static final float SOUND_VOLUME = 0.35F;
    private static final float SOUND_PITCH = 1.0F;
    /** Frames {@link #recordDrawn} keeps after a {@link #resetDrawn()}; later frames are only counted. */
    private static final int MAX_RECORDED_FRAMES = 256;

    /** What the renderer computed for one frame. */
    public record Frame(double displayed, double required) {
    }

    /** One frame the renderer drew for this lead, with the partial tick it was computed at (dev hook). */
    public record DrawnFrame(double displayed, double required, float partialTicks) {
    }

    private boolean scanned;
    private boolean isLead;
    private int stackHeight;
    private double prevAnimated;
    private double animated;
    private int highestNeed;
    private Cell belowCell = Cell.OTHER;
    private boolean railBelow;

    /** Partial tick of the last {@link #frame(float)}, recorded with the next {@link #recordDrawn}. */
    private float lastFramePartialTicks;
    /** Whether a dev watcher asked for draw records ({@link #resetDrawn()}); nothing is kept before that. */
    private boolean recordingDrawn;
    private final List<DrawnFrame> drawn = new ArrayList<>();
    private int drawnCount;

    public CraneDoorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        // none: the door saves, syncs and filters nothing
    }

    /** Create's ticker runs on both sides; only the client animates. */
    @Override
    public void tick() {
        super.tick();
        if (level == null || !level.isClientSide)
            return;
        scan();
        if (!isLead) {
            prevAnimated = 0.0;
            animated = 0.0;
            return;
        }
        List<DoorCrane> cranes = cranesNow(1.0F);
        prevAnimated = animated;
        animated = CraneDoorOpening.step(animated, CraneDoorOpening.desired(cranes, stackHeight));
        highestNeed = CraneDoorOpening.highestNeed(cranes, stackHeight, highestNeed);
        Vec3 centre = Vec3.atCenterOf(worldPosition).add(0.0, (stackHeight - 1) / 2.0, 0.0);
        if (prevAnimated <= 0.0 && animated > 0.0)
            AllSoundEvents.FROGPORT_OPEN.playAt(level, centre, SOUND_VOLUME, SOUND_PITCH, false);
        else if (prevAnimated >= 1.0 && animated < 1.0)
            AllSoundEvents.FROGPORT_CLOSE.playAt(level, centre, SOUND_VOLUME, SOUND_PITCH, false);
    }

    /**
     * Re-reads the column: whether this block leads a stack, the stack's height (at most {@code maxMastHeight + 1}
     * block reads up) and, for a lead part, whether a rail lies below (at most as many reads down).
     */
    private void scan() {
        if (level == null)
            return;
        int max = WareworksConfig.maxMastHeight() + 1;
        ColumnReader column = new ColumnReader(level, worldPosition, max);
        BlockState own = column.at(0);
        BlockState below = column.at(-1);
        Cell ownCell = cellOf(own);
        Cell newBelow = cellOf(below);
        boolean lead = CraneDoorStack.isLead(ownCell, newBelow, axisOrNull(below), axisOrNull(own));
        int height = 0;
        boolean rail = false;
        if (lead) {
            Heading.Axis axis = axisOrNull(own);
            height = CraneDoorStack.height(offset -> cellOf(column.at(offset)), offset -> axisOrNull(column.at(offset)),
                    axis, max);
            rail = ownCell == Cell.SILL || CraneDoorStack.railBelow(distance -> cellOf(column.at(-distance)), max);
        }
        boolean heightChanged = height != stackHeight;
        isLead = lead;
        stackHeight = height;
        belowCell = newBelow;
        railBelow = rail;
        scanned = true;
        if (heightChanged)
            invalidateRenderBoundingBox();
    }

    /** Reads each block of this column ({@code -max .. max} from the origin) at most once per scan. */
    private static final class ColumnReader {
        private final Level level;
        private final BlockPos origin;
        private final int max;
        private final BlockState[] read;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        ColumnReader(Level level, BlockPos origin, int max) {
            this.level = level;
            this.origin = origin;
            this.max = max;
            this.read = new BlockState[2 * max + 1];
        }

        BlockState at(int offset) {
            if (offset < -max || offset > max)
                throw new IllegalArgumentException("outside the column: " + offset);
            BlockState state = read[offset + max];
            if (state == null) {
                state = level.getBlockState(cursor.setWithOffset(origin, 0, offset, 0));
                read[offset + max] = state;
            }
            return state;
        }
    }

    /** What {@code state} is to a door stack: sill, part, open rail or dock, air, or anything else. */
    public static Cell cellOf(BlockState state) {
        if (state.getBlock() instanceof CraneDoorSillBlock)
            return Cell.SILL;
        if (state.getBlock() instanceof CraneDoorBlock)
            return Cell.PART;
        if (WarehouseRailBlock.isOpenRail(state) || state.getBlock() instanceof StackerCraneBlock)
            return Cell.RAIL;
        if (state.isAir())
            return Cell.AIR;
        return Cell.OTHER;
    }

    /** The door axis of a sill or part, as {@code core}'s axis; {@code null} for any other block. */
    @Nullable
    private static Heading.Axis axisOrNull(BlockState state) {
        if (!CraneDoorPlacement.supportsDoorPart(state))
            return null;
        return CraneDoorPlacement.axisOf(state) == Direction.Axis.X ? Heading.Axis.X : Heading.Axis.Z;
    }

    /** Scans the column once if no client tick has yet (the first frame after loading). */
    private void ensureScanned() {
        if (!scanned && level != null && level.isClientSide)
            scan();
    }

    /** Client: whether this block leads its stack and draws its curtains. */
    public boolean isLead() {
        ensureScanned();
        return isLead;
    }

    /** Client: the height of the stack this block leads, in cells ({@code 0} unless it leads). */
    public int stackHeight() {
        ensureScanned();
        return stackHeight;
    }

    /** The door's travel axis. */
    public Direction.Axis doorAxis() {
        BlockState state = getBlockState();
        return CraneDoorPlacement.supportsDoorPart(state) ? CraneDoorPlacement.axisOf(state) : Direction.Axis.Z;
    }

    /** Client: what is directly below this block (for the goggles' "no sill" hint). */
    public Cell belowCell() {
        ensureScanned();
        return belowCell;
    }

    /** Client: whether a rail lies below the stack this block leads (a sill lead always has one). */
    public boolean railBelow() {
        ensureScanned();
        return railBelow;
    }

    /** Client: the highest stack height a crane seen near this door since it was loaded needs ({@code 0}: none). */
    public int highestNeed() {
        return highestNeed;
    }

    /** Client: the animation value of the last client tick, {@code 0..1}. */
    public double animated() {
        return animated;
    }

    /**
     * The cranes as this stack sees them at {@code partialTicks}: each loaded dock's machine at the exact position its
     * renderer draws it ({@code dock + renderOffset}), measured from this cell's centre along and across the door's
     * axis; the velocity is the last tick's movement along the axis. Empty unless this block leads a stack with a rail
     * below.
     */
    public List<DoorCrane> cranesNow(float partialTicks) {
        ensureScanned();
        if (level == null || !isLead || !railBelow || stackHeight < 1)
            return List.of();
        List<StackerCraneBlockEntity> docks = ClientDockIndex.docks(level);
        if (docks.isEmpty())
            return List.of();
        boolean alongX = doorAxis() == Direction.Axis.X;
        List<DoorCrane> cranes = new ArrayList<>(docks.size());
        for (StackerCraneBlockEntity dock : docks) {
            int mastHeight = dock.geometry().height();
            if (mastHeight < 1)
                continue;
            BlockPos dockPos = dock.getBlockPos();
            Vec3 offset = dock.renderOffset(partialTicks);
            // Both cell centres carry the same +0.5, so the difference of the block corners is the centre distance.
            double dx = dockPos.getX() + offset.x - worldPosition.getX();
            double dz = dockPos.getZ() + offset.z - worldPosition.getZ();
            double along = alongX ? dx : dz;
            double across = alongX ? dz : dx;
            if (!Double.isFinite(along) || !Double.isFinite(across)
                    || Math.abs(across) >= CraneDoorOpening.LINE_HALF_WIDTH)
                continue;
            int base = (int) Math.round(dockPos.getY() + offset.y) - worldPosition.getY();
            Vec3 now = dock.renderOffset(1.0F);
            Vec3 before = dock.renderOffset(0.0F);
            double velocity = alongX ? now.x - before.x : now.z - before.z;
            if (!Double.isFinite(velocity))
                velocity = 0.0;
            cranes.add(new DoorCrane(along, across, base, mastHeight, velocity));
        }
        return cranes;
    }

    /** Client: what the renderer draws this frame, and what the fixed rule requires of it. */
    public Frame frame(float partialTicks) {
        lastFramePartialTicks = partialTicks;
        if (!isLead())
            return new Frame(0.0, 0.0);
        double required = CraneDoorOpening.required(cranesNow(partialTicks), stackHeight);
        double animatedThisFrame = Mth.lerp(partialTicks, prevAnimated, animated);
        return new Frame(CraneDoorOpening.displayed(animatedThisFrame, required), required);
    }

    /**
     * How far open the stack is drawn at {@code partialTicks}, {@code 0..1}:
     * {@code displayed(lerp(prev, animated), required(cranesNow(partialTicks), stackHeight))}.
     */
    public double openness(float partialTicks) {
        return frame(partialTicks).displayed();
    }

    /**
     * Client, without reading the world beyond this column: the block entity of the lead of the stack this block
     * belongs to (itself for a lead), walking down at most {@code maxMastHeight + 1} blocks; {@code null} if this block
     * is no door block or no lead is found. For the goggles, which ask only while a player looks at the block, so every
     * block of one stack says the same.
     */
    @Nullable
    public CraneDoorBlockEntity goggleLead() {
        if (level == null)
            return null;
        int max = WareworksConfig.maxMastHeight() + 1;
        BlockPos.MutableBlockPos cursor = worldPosition.mutable();
        BlockState own = level.getBlockState(cursor);
        for (int step = 0; step < max; step++) {
            BlockState below = level.getBlockState(cursor.move(Direction.DOWN));
            if (CraneDoorStack.isLead(cellOf(own), cellOf(below), axisOrNull(below), axisOrNull(own)))
                return level.getBlockEntity(cursor.move(Direction.UP)) instanceof CraneDoorBlockEntity lead ? lead
                        : null;
            own = below;
        }
        return null;
    }

    /** The lead's render bounds cover its whole stack. */
    @Override
    protected AABB createRenderBoundingBox() {
        return new AABB(worldPosition).expandTowards(0.0, Math.max(0, stackHeight - 1), 0.0);
    }

    // --- dev hooks (the cranedoor screenshot scenario) ----------------------------------------------------------

    /**
     * Render thread only: the renderer drew {@code displayed} while the fixed rule required {@code required}; kept with
     * the partial tick of the frame ({@link #frame(float)}) once a watcher has called {@link #resetDrawn()}, never
     * before, so a normal client keeps nothing.
     */
    public void recordDrawn(double displayed, double required) {
        if (!recordingDrawn)
            return;
        drawnCount++;
        if (drawn.size() < MAX_RECORDED_FRAMES)
            drawn.add(new DrawnFrame(displayed, required, lastFramePartialTicks));
    }

    /** The frames recorded since the last {@link #resetDrawn()} (at most {@value #MAX_RECORDED_FRAMES}). */
    public List<DrawnFrame> drawnSinceReset() {
        return List.copyOf(drawn);
    }

    /** How many frames were drawn since the last {@link #resetDrawn()}, also past the recorded ones. */
    public int drawnCountSinceReset() {
        return drawnCount;
    }

    /** Forgets the recorded frames and starts recording. */
    public void resetDrawn() {
        recordingDrawn = true;
        drawn.clear();
        drawnCount = 0;
    }
}
