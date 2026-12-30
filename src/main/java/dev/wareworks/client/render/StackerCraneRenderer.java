package dev.wareworks.client.render;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import com.simibubi.create.foundation.blockEntity.renderer.SafeBlockEntityRenderer;
import com.simibubi.create.foundation.render.RenderTypes;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.engine_room.flywheel.lib.transform.TransformStack;
import dev.wareworks.config.WareworksClientConfig;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.WarehouseLayout;
import dev.wareworks.content.crane.ClientDockIndex;
import dev.wareworks.content.crane.CraneBeaconItem;
import dev.wareworks.content.crane.CraneJobSummary;
import dev.wareworks.content.crane.CraneTank;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity.DrawnLamps;
import dev.wareworks.content.crane.StackerCraneBlockEntity.DrawnPose;
import dev.wareworks.content.crane.StackerCraneBlockEntity.DrawnTank;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CraneLampState;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.crane.TankFillAnimation;
import dev.wareworks.core.inventory.KeyCount;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.createmod.catnip.platform.NeoForgeCatnipServices;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Renders the moving stacker crane of a dock ({@code docs/stacker-crane.md} §7, ADR-007/ADR-013).
 * <p>
 * A plain {@link SafeBlockEntityRenderer} without a Flywheel visualizer, so the same code draws the crane with a Flywheel
 * backend, with {@code /flywheel backend off} and in Ponder. Everything is relative to the dock block: the whole machine
 * stands at the world offset of its pose on the warehouse's rails ({@code WarehouseLayout#railOffset}), the carriage,
 * hoist belt end and arm are lifted by {@code posY}, the arm stages and the grabber extend towards the arm side, and the
 * held item types lie on the inner stage. Everything is interpolated between the previous and the current client tick:
 * the lift, the arm and the yaw from the pose itself ({@link StackerCraneBlockEntity#renderPose}), the position along
 * the rails from the two poses' world offsets ({@link StackerCraneBlockEntity#renderOffset}), because at a corner the
 * machine is renamed onto the next aisle and the {@code x} before and after belong to different lines of blocks.
 * <p>
 * The partials are authored with the aisle direction north ({@link WareworksPartialModels}); <b>one</b> rotation about the
 * block centre turns them to the direction the machine faces — {@link CranePose#yaw()}, in quarter turns clockwise from
 * north — so every part from the bogies up to the held items turns together and a corner looks like a machine swinging
 * round rather than like a snap (M21, ADR-033). The arm is turned half around for the left side. Every part is lit with
 * the light of the block it is in; parts that enter a rack use the brighter of their own and the carriage's block, so they
 * are not black inside solid rack blocks. Mast segments, the mast cap and hoist belt pieces take the brightest block they
 * reach into ({@code CraneLight#span}), so a cap ending just below a wall above a crane door is not black (issue #66).
 * The drive cog turns with the kinetic angle through Create's static helpers (not
 * {@code KineticBlockEntityRenderer#renderSafe}, which draws nothing while Flywheel is active).
 * <p>
 * All block geometry goes into one {@link RenderType#cutoutMipped()} consumer first; held items are rendered last, because
 * item rendering requests other render types from the buffer source.
 * <p>
 * Crane lights (issue #65): the status lamp on the chassis and a fitted Crane Beacon on the mast head are part of that
 * cutout batch, drawn full-bright ({@link LightTexture#FULL_BRIGHT}, no diffuse shading) and tinted at run time like
 * Create's Nixie tubes; their glows and the beacon's beam come after the held items in Create's additive layer
 * ({@link RenderTypes#additive()}), only within {@value #GLOW_VIEW_DISTANCE} blocks of the camera. That layer writes
 * depth, so translucent terrain behind a glow (drawn later) is missing in the glow's few pixels; a layer without depth
 * writes was tried and is worse: glass and water drawn later grey out a beam in front of them (issue #65, the
 * {@code cranelights} scenario). Each half of the beam ends at the first block that stops light ({@link BeamReach}), so
 * it does not shine through a wall; glass and water let it pass. No light level of the world changes. The client
 * config {@code showCraneLights} turns all of it off ({@link WareworksClientConfig}).
 * <p>
 * Crane Fluid Tank (issue #70, design §5.6): a fitted tank fills the chassis front up to the carriage with its window
 * to the aisle direction, and hides the drive cog behind it; one hose runs from it behind the status lamp and along
 * the chassis's east face to the mast, up the mast's front east corner to the carriage in pieces like the hoist
 * belt, over the carriage to the arm's side (its own model per side, since the arm is turned for the left and the
 * mast is not) and along both arm stages to a nozzle at the grabber. The fluid in the window is Create's fluid box,
 * drawn after the held items like the glows, at the level {@link TankFillAnimation} gives.
 */
public class StackerCraneRenderer extends SafeBlockEntityRenderer<StackerCraneBlockEntity> {
    /** Vanilla's block entity view distance, measured from the dock. */
    private static final int BASE_VIEW_DISTANCE = 64;
    private static final float HALF_TURN_DEGREES = 180.0F;
    private static final float QUARTER_TURN_DEGREES = 90.0F;
    private static final float QUARTER_TURN_RADIANS = (float) (Math.PI / 2.0);
    /** Hoist belt and tank hose pieces shorter than this (blocks) are not drawn. */
    private static final double MIN_BELT_PIECE = 1.0E-3;
    /** Offset from a part's lower bound to the point whose block gives its light. */
    private static final double BLOCK_HALF = 0.5;
    private static final int ITEM_SEED = 0;
    /** Glows and the beam are drawn only this close to the camera, a bit closer than Create's Nixie tube glow (96). */
    private static final int GLOW_VIEW_DISTANCE = 64;
    /** The lens of a status lamp that is off: a dark glass in the world's light. */
    private static final int LAMP_OFF_COLOR = 0x3A3A3A;
    /**
     * Brightness of the beam against the dome's colour, in percent: a faint fan (the model fades it outwards). At 30 the
     * default amber came out brown at night and the beam read as a wooden slat (the {@code cranelights} scenario).
     */
    private static final int BEAM_BRIGHTNESS_PERCENT = 45;
    /** Brightness of the glows against the lens colour, in percent. */
    private static final int GLOW_BRIGHTNESS_PERCENT = 80;
    private static final float DEGREES_TO_RADIANS = (float) (Math.PI / 180.0);
    private static final float[] WHEEL_AXLES_Z_PX = {CraneModelLayout.FRONT_WHEEL_Z_PX, CraneModelLayout.REAR_WHEEL_Z_PX};

    private static final float HALF_TURN_RADIANS = (float) Math.PI;
    /** The drawn beam stops this short of the wall face it reaches, so its end face never lies in the wall's plane. */
    private static final float BEAM_WALL_GAP = 1.0E-3F;
    /** A beam half shorter than this (blocks, a pixel) is not drawn: a wall stands at the dome. */
    private static final float MIN_BEAM_LENGTH = 1.0F / 16.0F;

    private final ItemRenderer itemRenderer;
    /** The beam's wall lookup, reused every frame. Render thread only. */
    private final BeamCells beamCells = new BeamCells();
    /** One display stack per held item type; the synced held data has item types only. Render thread only. */
    private final Map<Item, ItemStack> displayStacks = new IdentityHashMap<>();
    /**
     * One display stack per fluid a tank shows, handed only to Create's fluid renderer, which never writes it (the
     * {@link FluidBayRenderer}'s rule). Render thread only; bounded by the fluids a world has.
     */
    private final Map<FluidKey, FluidStack> tankDisplayStacks = new HashMap<>();

    public StackerCraneRenderer(BlockEntityRendererProvider.Context context) {
        itemRenderer = context.getItemRenderer();
    }

    @Override
    protected void renderSafe(StackerCraneBlockEntity crane, float partialTicks, PoseStack ms, MultiBufferSource buffer,
            int light, int overlay) {
        Level level = crane.getLevel();
        if (level == null)
            return;
        // Crane doors find the cranes through this index; a Ponder level may never call the dock's onLoad (issue #64).
        ClientDockIndex.add(level, crane);
        BlockState state = crane.getBlockState();
        CranePose pose = crane.renderPose(partialTicks);
        WarehouseLayout warehouse = crane.warehouse();
        int mastHeight = crane.geometry().height();
        // Where the machine really is and which way it really points, both read off the rails it is named on. The
        // position is interpolated through the rails, not through pose.x(): at a corner the machine is renamed onto
        // the next aisle, where the same number means another block (M21, ADR-033).
        Vec3 offset = crane.renderOffset(partialTicks);
        if (crane.isRecordingDrawn())
            crane.recordDrawnPose(new DrawnPose(crane.getBlockPos().offset((int) Math.round(offset.x), 0,
                    (int) Math.round(offset.z)), pose.yaw(), level.getGameTime()));
        Direction armSide = warehouse.sideDirection(pose.branch(), pose.side());
        CraneLight lights = new CraneLight(level, crane.getBlockPos(), offset, armSide, pose);
        VertexConsumer geometry = buffer.getBuffer(RenderType.cutoutMipped());

        ms.pushPose();
        ms.translate(offset.x, offset.y, offset.z);
        // One rotation for the whole machine. A yaw between two quarters is a turn in progress, and every part below
        // rides this transform, so the tower swings as one body.
        TransformStack.of(ms).center().rotateYDegrees(-(float) (pose.yaw() * QUARTER_TURN_DEGREES)).uncenter();

        boolean tank = crane.hasTank();
        renderBase(crane, state, pose, lights, ms, geometry);
        renderMast(state, pose, mastHeight, tank, lights, ms, geometry);
        // Ponder's clock in a Ponder scene (it stands still while the game is paused), the client's otherwise.
        int blinkTicks = AnimationTickHolder.getTicks(level);
        Lamps lamps = WareworksClientConfig.showCraneLights() ? Lamps.of(crane, level, blinkTicks) : null;
        boolean glows = lamps != null && glowInView(level, crane.getBlockPos(), offset, partialTicks);
        if (lamps != null)
            renderLamps(lamps, state, mastHeight, lights, ms, geometry);
        boolean beam = glows && lamps.hasBeacon() && lamps.beaconLit() && lamps.beam();
        // The beam is drawn geometry: each half ends at the first block that stops light (ADR-092), measured in the
        // world from the dome's centre along the half's real direction.
        float beamYaw = 0.0F;
        float beamFront = 0.0F;
        float beamBack = 0.0F;
        if (beam) {
            beamYaw = lamps.beaconRadians() - (float) (pose.yaw() * QUARTER_TURN_RADIANS);
            BlockPos dock = crane.getBlockPos();
            double domeX = dock.getX() + offset.x + BLOCK_HALF;
            double domeZ = dock.getZ() + offset.z + BLOCK_HALF;
            int beamY = (int) Math.floor(dock.getY() + offset.y + CraneModelLayout.mastTopY(mastHeight)
                    + pixels(CraneModelLayout.BEACON_BEAM_Y_PX));
            double frontX = -Math.sin(beamYaw);
            double frontZ = -Math.cos(beamYaw);
            beamCells.at(level, beamY);
            beamFront = (float) BeamReach.reach(domeX, domeZ, frontX, frontZ,
                    CraneModelLayout.BEACON_BEAM_LENGTH_SCALE, beamCells);
            beamBack = (float) BeamReach.reach(domeX, domeZ, -frontX, -frontZ,
                    CraneModelLayout.BEACON_BEAM_LENGTH_SCALE, beamCells);
            beamCells.release();
        }
        if (crane.isRecordingDrawn())
            crane.recordDrawn(lamps == null ? DrawnLamps.hidden(blinkTicks, partialTicks)
                    : new DrawnLamps(true, lamps.status(), lamps.hasBeacon(), lamps.beacon(), lamps.beaconLit(),
                            beam, beamYaw, beamFront, beamBack, blinkTicks, partialTicks));

        ms.pushPose();
        ms.translate(0.0, pose.y(), 0.0);
        int carriageLight = lights.carriage();
        part(WareworksPartialModels.CRANE_CARRIAGE, state).light(carriageLight).renderInto(ms, geometry);
        // The carriage carries the hose from the mast run to the arm's side, before the arm is turned for the left.
        if (tank)
            part(pose.side() == Side.LEFT ? WareworksPartialModels.CRANE_TANK_HOSE_CARRIAGE_LEFT
                    : WareworksPartialModels.CRANE_TANK_HOSE_CARRIAGE_RIGHT, state).light(carriageLight)
                    .renderInto(ms, geometry);
        if (pose.side() == Side.LEFT)
            TransformStack.of(ms).center().rotateYDegrees(HALF_TURN_DEGREES).uncenter();
        float outer = (float) CraneModelLayout.outerStageOffset(pose.arm());
        float inner = (float) CraneModelLayout.innerStageOffset(pose.arm());
        int headLight = lights.head(inner, carriageLight);
        part(WareworksPartialModels.CRANE_ARM_OUTER, state).translate(outer, 0.0F, 0.0F)
                .light(lights.head(outer, carriageLight)).renderInto(ms, geometry);
        part(WareworksPartialModels.CRANE_ARM_INNER, state).translate(inner, 0.0F, 0.0F).light(headLight)
                .renderInto(ms, geometry);
        part(WareworksPartialModels.CRANE_GRABBER, state).translate(inner, 0.0F, 0.0F).light(headLight)
                .renderInto(ms, geometry);
        if (tank) {
            // One hose segment on each stage, the inner one against the inner stage's side, and the nozzle at the
            // grabber (issue #70, design §5.6).
            part(WareworksPartialModels.CRANE_TANK_HOSE_OUTER, state).translate(outer, 0.0F, 0.0F)
                    .light(lights.head(outer, carriageLight)).renderInto(ms, geometry);
            part(WareworksPartialModels.CRANE_TANK_HOSE_INNER, state).translate(inner, 0.0F, 0.0F).light(headLight)
                    .renderInto(ms, geometry);
            part(WareworksPartialModels.CRANE_TANK_NOZZLE, state).translate(inner, 0.0F, 0.0F).light(headLight)
                    .renderInto(ms, geometry);
        }
        // Last: item rendering ends the shared cutout batch.
        renderHeldItems(level, crane.goggleInfo().held(), inner, headLight, ms, buffer);
        ms.popPose();

        // After the items too: the fluid is drawn in Create's fluid render type.
        if (tank)
            renderTankFluid(crane, level, partialTicks, lights.base(), ms, buffer);
        else if (crane.isRecordingDrawn())
            crane.recordDrawnTank(new DrawnTank(false, null, 0, level.getGameTime()));

        // After the items as well: the additive layer is another render type of the buffer source.
        if (glows)
            renderGlows(lamps, state, mastHeight, beamFront, beamBack, ms, buffer.getBuffer(RenderTypes.additive()));
        ms.popPose();
    }

    /**
     * The status lamp and, with a beacon fitted, its mount and dome, into the shared cutout batch. A lit lens is drawn
     * full-bright in its colour; a lamp that is off is a dark lens and a beacon without power its own colour, both in
     * the world's light.
     */
    private static void renderLamps(Lamps lamps, BlockState state, int mastHeight, CraneLight lights, PoseStack ms,
            VertexConsumer geometry) {
        SuperByteBuffer lens = part(WareworksPartialModels.CRANE_STATUS_LAMP, state);
        if (lamps.status() != 0)
            lens.light(LightTexture.FULL_BRIGHT).disableDiffuse().color(lamps.status());
        else
            lens.light(lights.base()).color(LAMP_OFF_COLOR);
        lens.renderInto(ms, geometry);
        if (!lamps.hasBeacon())
            return;
        float mastTop = (float) CraneModelLayout.mastTopY(mastHeight);
        int headLight = lights.span(mastTop, mastTop + pixels(CraneModelLayout.MAST_TOP_HEIGHT_PX));
        part(WareworksPartialModels.CRANE_BEACON_MOUNT, state).translate(0.0F, mastTop, 0.0F).light(headLight)
                .renderInto(ms, geometry);
        SuperByteBuffer dome = part(WareworksPartialModels.CRANE_BEACON_DOME, state).translate(0.0F, mastTop, 0.0F)
                .rotateCentered(lamps.beaconRadians(), Direction.UP);
        if (lamps.beaconLit())
            dome.light(LightTexture.FULL_BRIGHT).disableDiffuse();
        else
            dome.light(headLight);
        dome.color(lamps.beacon()).renderInto(ms, geometry);
    }

    /**
     * The additive glows of the lit status lamp and beacon, and the turning beacon's beam: one half model drawn forward
     * and turned half around, each stretched to its own length in blocks ({@code beamFront}, {@code beamBack}), so its
     * fade ends where a wall stops it.
     */
    private static void renderGlows(Lamps lamps, BlockState state, int mastHeight, float beamFront, float beamBack,
            PoseStack ms, VertexConsumer additive) {
        if (lamps.status() != 0) {
            ms.pushPose();
            ms.translate(pixels(CraneModelLayout.STATUS_LAMP_GLOW_X_PX), pixels(CraneModelLayout.STATUS_LAMP_Y_PX),
                    pixels(CraneModelLayout.STATUS_LAMP_Z_PX));
            // Create's 1 px glow cube, centred on its origin, scaled in pixels (NixieTubeRenderer#drawTube).
            part(AllPartialModels.SIGNAL_COMPUTER_WHITE_GLOW, state)
                    .scale(CraneModelLayout.STATUS_LAMP_GLOW_WIDTH_PX, CraneModelLayout.STATUS_LAMP_GLOW_HEIGHT_PX,
                            CraneModelLayout.STATUS_LAMP_GLOW_DEPTH_PX)
                    .light(LightTexture.FULL_BRIGHT).disableDiffuse()
                    .color(CraneLampColors.scaled(lamps.status(), GLOW_BRIGHTNESS_PERCENT)).renderInto(ms, additive);
            ms.popPose();
        }
        if (!lamps.hasBeacon() || !lamps.beaconLit())
            return;
        float mastTop = (float) CraneModelLayout.mastTopY(mastHeight);
        part(WareworksPartialModels.CRANE_BEACON_GLOW, state).translate(0.0F, mastTop, 0.0F)
                .rotateCentered(lamps.beaconRadians(), Direction.UP).light(LightTexture.FULL_BRIGHT).disableDiffuse()
                .color(CraneLampColors.scaled(lamps.beacon(), GLOW_BRIGHTNESS_PERCENT)).renderInto(ms, additive);
        if (!lamps.beam())
            return;
        int beamColor = CraneLampColors.scaled(lamps.beacon(), BEAM_BRIGHTNESS_PERCENT);
        renderBeamHalf(state, mastTop, lamps.beaconRadians(), beamFront - BEAM_WALL_GAP, beamColor, ms, additive);
        renderBeamHalf(state, mastTop, lamps.beaconRadians() + HALF_TURN_RADIANS, beamBack - BEAM_WALL_GAP, beamColor, ms,
                additive);
    }

    /** One half of the beam, turned by {@code radians} and {@code length} blocks long (nothing when a wall is at the dome). */
    private static void renderBeamHalf(BlockState state, float mastTop, float radians, float length, int color,
            PoseStack ms, VertexConsumer additive) {
        if (length < MIN_BEAM_LENGTH)
            return;
        part(WareworksPartialModels.CRANE_BEACON_BEAM, state).translate(0.0F, mastTop, 0.0F)
                .rotateCentered(radians, Direction.UP)
                .translate((float) BLOCK_HALF, 0.0F, (float) BLOCK_HALF)
                .scale(1.0F, 1.0F, length)
                .translate((float) -BLOCK_HALF, 0.0F, (float) -BLOCK_HALF)
                .light(LightTexture.FULL_BRIGHT).disableDiffuse()
                .color(color).renderInto(ms, additive);
    }

    /**
     * Whether the beam passes a block at the beam's height ({@link BeamReach.Cells}): one per renderer, reused every
     * frame (render thread only), and let go of its level after each crane.
     */
    private static final class BeamCells implements BeamReach.Cells {
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private Level level;
        private int y;

        void at(Level level, int y) {
            this.level = level;
            this.y = y;
        }

        void release() {
            level = null;
        }

        /** A block whose shape is a full, light-tight cube stops the beam (stone does; glass, water and leaves not). */
        @Override
        public boolean stops(int x, int z) {
            cursor.set(x, y, z);
            return level.getBlockState(cursor).isSolidRender(level, cursor);
        }
    }

    /**
     * Whether the crane is close enough to the camera for its glows. A Ponder scene or any other level that is not the
     * one the player is in is always close enough: its coordinates are not the camera's world.
     */
    private static boolean glowInView(Level level, BlockPos dock, Vec3 offset, float partialTicks) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != level || minecraft.cameraEntity == null)
            return true;
        Vec3 machine = Vec3.atBottomCenterOf(dock).add(offset);
        return minecraft.cameraEntity.getEyePosition(partialTicks).distanceToSqr(machine)
                < (double) GLOW_VIEW_DISTANCE * GLOW_VIEW_DISTANCE;
    }

    /**
     * What the lamps of one crane show this frame ({@link CraneLampColors}): the status lamp's colour (0 when off), the
     * beacon's colour, whether it glows, its turn and its beam.
     */
    private record Lamps(int status, boolean hasBeacon, int beacon, boolean beaconLit, float beaconRadians,
            boolean beam) {
        static Lamps of(StackerCraneBlockEntity crane, Level level, int blinkTicks) {
            CraneLampState lamp = crane.lampState();
            int status = CraneLampColors.statusColor(lamp, blinkTicks);
            ItemStack fitted = crane.beacon();
            if (fitted.isEmpty())
                return new Lamps(status, false, 0, false, 0.0F, false);
            return new Lamps(status, true, CraneLampColors.beaconColor(lamp, CraneBeaconItem.colorOf(fitted)),
                    CraneLampColors.beaconLit(lamp), CraneLampColors.beaconAngle(lamp, blinkTicks,
                            AnimationTickHolder.getPartialTicks(level)) * DEGREES_TO_RADIANS,
                    CraneLampColors.beamVisible(lamp));
        }
    }

    /**
     * Chassis, both wheels (turned by the travelled distance) and the drive cog (turned with the kinetic network); with
     * a Crane Fluid Tank fitted the tank and its hose to the mast foot instead of the cog, which the tank hides.
     */
    private static void renderBase(StackerCraneBlockEntity crane, BlockState state, CranePose pose, CraneLight lights,
            PoseStack ms, VertexConsumer geometry) {
        int baseLight = lights.base();
        part(WareworksPartialModels.CRANE_BASE, state).light(baseLight).renderInto(ms, geometry);
        // The odometer, not pose.x(): a hand-over at a corner renames the position without moving the machine, so a
        // wheel driven by x alone would spin backwards at every corner (ADR-033).
        float wheelAngle = (float) CraneModelLayout.wheelAngle(crane.wheelOdometer());
        for (float wheelZ : WHEEL_AXLES_Z_PX) {
            part(WareworksPartialModels.CRANE_WHEEL, state)
                    .translate(0.0F, pixels(CraneModelLayout.WHEEL_AXLE_Y_PX - CraneModelLayout.BLOCK_CENTER_PX),
                            pixels(wheelZ - CraneModelLayout.BLOCK_CENTER_PX))
                    .rotateCentered(wheelAngle, Direction.EAST).light(baseLight).renderInto(ms, geometry);
        }
        boolean tank = crane.hasTank();
        if (tank) {
            part(WareworksPartialModels.CRANE_TANK_SHELL, state).light(baseLight).renderInto(ms, geometry);
            part(WareworksPartialModels.CRANE_TANK_HOSE_BASE, state).light(baseLight).renderInto(ms, geometry);
        }
        // A fitted tank takes the chassis front the cog stands on, and behind it is the chassis: the cog is hidden.
        if (!CraneModelLayout.drawsDriveCog(tank))
            return;
        // Create's cog turns about Y: scale it about its centre, stand it up facing the aisle direction, move it in front
        // of the chassis; the kinetic spin is applied to the model first.
        SuperByteBuffer cog = part(AllPartialModels.SHAFTLESS_COGWHEEL, state)
                .translate(0.0F, pixels(CraneModelLayout.DRIVE_COG_Y_PX - CraneModelLayout.BLOCK_CENTER_PX),
                        pixels(CraneModelLayout.DRIVE_COG_Z_PX - CraneModelLayout.BLOCK_CENTER_PX))
                .rotateCentered(QUARTER_TURN_RADIANS, Direction.EAST).center().scale(CraneModelLayout.DRIVE_COG_SCALE)
                .uncenter();
        float angle = KineticBlockEntityRenderer.getAngleForBe(crane, crane.getBlockPos(), Direction.Axis.Y);
        KineticBlockEntityRenderer.kineticRotationTransform(cog, crane, Direction.Axis.Y, angle, baseLight)
                .renderInto(ms, geometry);
    }

    /**
     * Mast segments on the chassis, the cap on top and the hoist belt from the carriage up to the cap; with a tank the
     * hose from the chassis top up to the carriage, in pieces of a block like the belt.
     */
    private static void renderMast(BlockState state, CranePose pose, int mastHeight, boolean tank, CraneLight lights,
            PoseStack ms, VertexConsumer geometry) {
        float mastBase = pixels(CraneModelLayout.MAST_BASE_Y_PX);
        for (int segment = 0; segment < mastHeight; segment++) {
            part(WareworksPartialModels.CRANE_MAST_SEGMENT, state).translate(0.0F, mastBase + segment, 0.0F)
                    .light(lights.span(mastBase + segment, mastBase + segment + 1.0)).renderInto(ms, geometry);
        }
        float mastTop = (float) CraneModelLayout.mastTopY(mastHeight);
        part(WareworksPartialModels.CRANE_MAST_TOP, state).translate(0.0F, mastTop, 0.0F)
                .light(lights.span(mastTop, mastTop + pixels(CraneModelLayout.MAST_TOP_HEIGHT_PX)))
                .renderInto(ms, geometry);

        renderPieces(WareworksPartialModels.CRANE_HOIST_BELT, state, CraneModelLayout.hoistBeltBottomY(pose.y()),
                CraneModelLayout.hoistBeltLength(pose.y(), mastHeight), lights, ms, geometry);
        if (tank)
            renderPieces(WareworksPartialModels.CRANE_TANK_HOSE, state, pixels(CraneModelLayout.TANK_HOSE_BASE_Y_PX),
                    CraneModelLayout.tankHoseLength(pose.y()), lights, ms, geometry);
    }

    /** One-block pieces of {@code partial} from {@code bottom} up, {@code length} blocks in all, the last one scaled. */
    private static void renderPieces(PartialModel partial, BlockState state, double bottom, double length,
            CraneLight lights, PoseStack ms, VertexConsumer geometry) {
        int wholePieces = (int) Math.floor(length);
        for (int piece = 0; piece <= wholePieces; piece++) {
            double pieceLength = Math.min(1.0, length - piece);
            if (pieceLength < MIN_BELT_PIECE)
                break;
            double pieceBottom = bottom + piece;
            part(partial, state).translate(0.0F, (float) pieceBottom, 0.0F).scale(1.0F, (float) pieceLength, 1.0F)
                    .light(lights.span(pieceBottom, pieceBottom + pieceLength)).renderInto(ms, geometry);
        }
    }

    /**
     * The fluid in the tank's window (issue #70, design §5.6): Create's fluid box in the window's cavity, its top at the
     * share of {@link CraneTank#CAPACITY_MB} the tank shows ({@link TankFillAnimation}): rising evenly while the crane
     * pumps at a fluid bay, falling while it pours into a station by what the station really takes (the server's
     * {@link StackerCraneBlockEntity#clientPourPreviewMb() pour preview}, synced with the phase), else what was synced.
     * Recorded for a watcher ({@link DrawnTank}).
     */
    private void renderTankFluid(StackerCraneBlockEntity crane, Level level, float partialTicks, int light,
            PoseStack ms, MultiBufferSource buffer) {
        CraneTank tank = crane.tank();
        Optional<FluidKey> fluid = tank.fluid();
        int saved = tank.millibuckets();
        Optional<CraneJobSummary> job = crane.goggleInfo().job().filter(summary -> summary.type().carriesFluid());
        CranePhase phase = crane.craneState().phase();
        boolean pumping = job.isPresent() && phase == CranePhase.PICK && job.get().pumpsAtPick();
        boolean pouring = job.isPresent() && phase == CranePhase.DROP && fluid.isPresent();
        int jobMb = 0;
        if (pumping)
            jobMb = job.get().amount();
        else if (pouring)
            jobMb = TankFillAnimation.pouredMb(saved, crane.clientPourPreviewMb());
        // A paused or stopped crane's phase clock stands, and so does the level: no share of a tick that will not come.
        float phasePartial = crane.clientPhaseClockRuns() ? partialTicks : 0.0F;
        int shown = TankFillAnimation.shownMb(saved, jobMb, pumping, pouring, crane.clientPhaseTicks(),
                crane.clientTransferStartTicks(), WareworksConfig.transferTicks(), phasePartial);
        // A pump into an empty tank shows the bay's fluid, which the job's key (its filled bucket) names.
        Optional<FluidKey> shownFluid = fluid.isPresent() || !pumping ? fluid
                : FluidContainers.contents(ItemKey.of(job.get().item())).map(FluidContainers.Contents::fluid);
        if (crane.isRecordingDrawn())
            crane.recordDrawnTank(new DrawnTank(true, shownFluid.orElse(null), shown, level.getGameTime()));
        if (shown <= 0 || shownFluid.isEmpty())
            return;
        FluidStack display = tankDisplayStacks.computeIfAbsent(shownFluid.get(), key -> key.toStack(1));
        if (display.isEmpty())
            return;
        float top = CraneModelLayout.tankFluidTopPx(shown, CraneTank.CAPACITY_MB);
        float bottom = CraneModelLayout.TANK_FLUID_MIN_Y_PX;
        // A gas fills the window from the top down: renderFluidBox's invertGasses turns the box about its own centre
        // and leaves it where it is, so the box itself hangs from the window's top (as in FluidBayRenderer).
        if (display.getFluid().getFluidType().isLighterThanAir()) {
            float height = top - bottom;
            top = CraneModelLayout.TANK_FLUID_MAX_Y_PX;
            bottom = top - height;
        }
        NeoForgeCatnipServices.FLUID_RENDERER.renderFluidBox(display,
                pixels(CraneModelLayout.TANK_FLUID_MIN_X_PX), pixels(bottom),
                pixels(CraneModelLayout.TANK_FLUID_MIN_Z_PX), pixels(CraneModelLayout.TANK_FLUID_MAX_X_PX), pixels(top),
                pixels(CraneModelLayout.TANK_FLUID_MAX_Z_PX), buffer, ms, light, false, true);
    }

    /**
     * Held item types on the inner stage (in the arm frame: extension towards +X, the stage already moved by {@code inner}):
     * up to one model per slot, and a second, turned copy on top for larger amounts.
     */
    private void renderHeldItems(Level level, List<KeyCount<Item>> held, float inner, int itemLight, PoseStack ms,
            MultiBufferSource buffer) {
        int slots = Math.min(held.size(), CraneModelLayout.ITEM_SLOT_X_PX.length);
        for (int slot = 0; slot < slots; slot++) {
            KeyCount<Item> entry = held.get(slot);
            ItemStack stack = displayStacks.computeIfAbsent(entry.key(), ItemStack::new);
            if (stack.isEmpty())
                continue;
            BakedModel model = itemRenderer.getModel(stack, level, null, ITEM_SEED);
            boolean blockModel = model.isGui3d();
            float halfHeight = (blockModel ? CraneModelLayout.BLOCK_ITEM_SIZE_PX : CraneModelLayout.FLAT_ITEM_THICKNESS_PX)
                    * CraneModelLayout.ITEM_SCALE / 2.0F;
            float stackStep = blockModel ? CraneModelLayout.BLOCK_ITEM_STACK_PX : CraneModelLayout.FLAT_ITEM_STACK_PX;
            int copies = entry.count() >= CraneModelLayout.SECOND_ITEM_COPY_MIN_COUNT ? 2 : 1;
            for (int copy = 0; copy < copies; copy++) {
                ms.pushPose();
                ms.translate(pixels(CraneModelLayout.ITEM_SLOT_X_PX[slot]) + inner,
                        pixels(CraneModelLayout.ITEM_REST_Y_PX + halfHeight + copy * stackStep),
                        pixels(CraneModelLayout.ITEM_Z_PX));
                ms.mulPose(Axis.YP.rotationDegrees(copy * CraneModelLayout.ITEM_STACK_YAW_DEGREES));
                if (!blockModel)
                    ms.mulPose(Axis.XP.rotationDegrees(QUARTER_TURN_DEGREES)); // lie flat on the stage
                ms.scale(CraneModelLayout.ITEM_SCALE, CraneModelLayout.ITEM_SCALE, CraneModelLayout.ITEM_SCALE);
                itemRenderer.render(stack, ItemDisplayContext.FIXED, false, ms, buffer, itemLight, OverlayTexture.NO_OVERLAY,
                        model);
                ms.popPose();
            }
        }
    }

    private static SuperByteBuffer part(PartialModel partial, BlockState state) {
        return CachedBuffers.partial(partial, state);
    }

    private static float pixels(float modelPixels) {
        return modelPixels / CraneModelLayout.PIXELS_PER_BLOCK;
    }

    /** The crane moves far from the dock: render it even when the dock's chunk section is culled. */
    @Override
    public boolean shouldRenderOffScreen(StackerCraneBlockEntity crane) {
        return true;
    }

    /**
     * Whether this dock's crane is close enough to draw: vanilla's 64 blocks beyond <b>this</b> warehouse's own
     * bounds, not beyond what the configuration would allow any warehouse (M21 review fix).
     * <p>
     * The distance is measured from the dock, and since a warehouse may bend (ADR-033) the machine can be a whole
     * network away from it — so the bound has to cover the network rather than one aisle. Taken from the config caps
     * ({@link #getViewDistance}) that is 336 blocks on the defaults, at which distance the test never fires and an
     * L of eleven rails re-transforms its whole machine every frame to draw it a pixel tall. The dock's own render
     * bounds are exactly the network's ({@code StackerCraneBlockEntity#createRenderBoundingBox}) and are cached and
     * invalidated when the rails change, so asking them is both cheaper and tighter.
     */
    @Override
    public boolean shouldRender(StackerCraneBlockEntity crane, Vec3 cameraPos) {
        return crane.getRenderBoundingBox().inflate(BASE_VIEW_DISTANCE).contains(cameraPos);
    }

    /**
     * Distance from the dock within which the crane renders, for the callers that do not go through
     * {@link #shouldRender}: vanilla's 64 blocks beyond the farthest point the crane can reach. Since a warehouse may
     * bend (M21, ADR-033) that is no longer one aisle length but the network's reach — bounded by
     * {@code aisle.maxBranches} aisles of {@code aisle.maxAisleLength}, and never more than
     * {@code aisle.maxNetworkRails} rails in all, whichever is smaller. Deliberately the conservative fallback: it
     * must never cull a machine that is really in view, which is why the tight answer lives in {@link #shouldRender}.
     */
    @Override
    public int getViewDistance() {
        return craneViewDistance();
    }

    /**
     * {@link #getViewDistance()} as a static value, for the renderers that must be visible at least as far as a crane
     * (the crane door, issue #64).
     */
    public static int craneViewDistance() {
        int reach = Math.min(WareworksConfig.maxNetworkRails(),
                WareworksConfig.maxBranches() * WareworksConfig.maxAisleLength());
        return BASE_VIEW_DISTANCE + reach + WareworksConfig.maxMastHeight();
    }


    /**
     * Light of the blocks the crane parts are in at one pose. {@code offset} is the machine's world offset from the
     * dock block — which follows the rails round a corner — and {@code up} is measured from the dock's floor;
     * {@code armSide} is the world direction the arm points in on the aisle the crane stands on.
     */
    private record CraneLight(Level level, BlockPos dock, Vec3 offset, Direction armSide, CranePose pose) {
        /** Chassis and wheels: the aisle block the crane stands in. */
        int base() {
            return column(BLOCK_HALF);
        }

        /** Carriage and arm stages: the block of the carriage at its level. */
        int carriage() {
            return column(pose.y() + BLOCK_HALF);
        }

        /** A part of the crane column {@code up} blocks above the dock's floor. */
        int column(double up) {
            return at(0.0, up);
        }

        /**
         * A part of the crane column from {@code bottom} to {@code top} blocks above the dock's floor: the brightest
         * block it reaches into. A part's middle can lie on a block boundary or in the wall above a crane door, whose
         * inside is dark, while the part itself is in the open door (issue #66).
         */
        int span(double bottom, double top) {
            int first = CraneModelLayout.firstCell(bottom);
            int last = CraneModelLayout.lastCell(bottom, top);
            int light = column(first + BLOCK_HALF);
            for (int cell = first + 1; cell <= last; cell++)
                light = SuperByteBuffer.maxLight(light, column(cell + BLOCK_HALF));
            return light;
        }

        /**
         * A part of the arm moved {@code offset} blocks towards the arm side: the brighter of the carriage block
         * ({@code carriageLight}) and the block the moved part is in (a rack block may be solid and dark inside).
         */
        int head(double reach, int carriageLight) {
            return SuperByteBuffer.maxLight(carriageLight, at(reach, pose.y() + BLOCK_HALF));
        }

        private int at(double lateral, double up) {
            BlockPos pos = BlockPos.containing(
                    dock.getX() + BLOCK_HALF + offset.x + armSide.getStepX() * lateral,
                    dock.getY() + offset.y + up,
                    dock.getZ() + BLOCK_HALF + offset.z + armSide.getStepZ() * lateral);
            return LevelRenderer.getLightColor(level, pos);
        }
    }
}
