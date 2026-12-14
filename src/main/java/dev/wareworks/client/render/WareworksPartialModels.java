package dev.wareworks.client.render;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.wareworks.Wareworks;

/**
 * Partial models drawn by this mod's renderers — the animated stacker crane ({@code docs/stacker-crane.md} §7), the
 * pallet a broken rack bay leaves behind ({@code docs/warehouse-system.md} §3.8) and the crane door's curtains
 * (issue #64) — client only.
 * <p>
 * Model files: {@code assets/wareworks/models/block/<folder>/<name>.json}, hand-made Blockbench JSON with Create
 * textures. The crane's are authored like the dock block model: the aisle direction points <b>north</b> (-Z), the crane's right
 * rack side ({@code Side.RIGHT}, the clockwise side) is east (+X), and the crane stands in the block of its aisle position
 * at dock level. {@link StackerCraneRenderer} places and animates them; the dimensions it relies on are in
 * {@link CraneModelLayout}.
 * <p>
 * The fields are strong static references on purpose: Flywheel's partial model registry holds weak values, and partials
 * must exist before model baking. {@link #init()} is therefore called from the {@code WareworksClient} constructor
 * (ADR-013).
 */
public final class WareworksPartialModels {
    /** Chassis on the rail (andesite casing, brass buffers). */
    public static final PartialModel CRANE_BASE = block("base");
    /** One wheel, centred on its axle at the block centre; drawn twice and turned with the travelled distance. */
    public static final PartialModel CRANE_WHEEL = block("wheel");
    /** One block of the mast (industrial iron rails, dark web, rack); stacked mast height times. */
    public static final PartialModel CRANE_MAST_SEGMENT = block("mast_segment");
    /** Mast cap with the hoist drum, on top of the last segment. */
    public static final PartialModel CRANE_MAST_TOP = block("mast_top");
    /** One block of the hoist belt between the carriage and the mast cap. */
    public static final PartialModel CRANE_HOIST_BELT = block("hoist_belt");
    /** Lift carriage: brass guide frame around the mast and the deck carrying the telescopic arm. */
    public static final PartialModel CRANE_CARRIAGE = block("carriage");
    /** First telescopic stage; authored for an extension towards +X, moves half the extension. */
    public static final PartialModel CRANE_ARM_OUTER = block("arm_outer");
    /** Second telescopic stage; authored for an extension towards +X, moves the full extension. */
    public static final PartialModel CRANE_ARM_INNER = block("arm_inner");
    /** Brass handling head at the tip of the inner stage; moves with it. */
    public static final PartialModel CRANE_GRABBER = block("grabber");
    /** The status lamp's lens on the chassis front (issue #65): drawn full-bright in the state's colour. */
    public static final PartialModel CRANE_STATUS_LAMP = block("status_lamp");
    /** The Crane Beacon's bracket, plate, collar and top cap in front of the mast cap (mast cap frame). */
    public static final PartialModel CRANE_BEACON_MOUNT = block("beacon_mount");
    /** The Crane Beacon's dome: tinted with its colour and turned about the block's vertical axis. */
    public static final PartialModel CRANE_BEACON_DOME = block("beacon_dome");
    /** The additive glow around the dome; turns with it. */
    public static final PartialModel CRANE_BEACON_GLOW = block("beacon_glow");
    /** The additive beam the turning beacon throws both ways, stretched to length by the renderer. */
    public static final PartialModel CRANE_BEACON_BEAM = block("beacon_beam");
    /** Crane Fluid Tank (issue #70): the tank with its window across the chassis front, up to the carriage. */
    public static final PartialModel CRANE_TANK_SHELL = block("tank_shell");
    /** The tank's hose from the tank behind the status lamp and along the chassis's east face to the mast foot. */
    public static final PartialModel CRANE_TANK_HOSE_BASE = block("tank_hose_base");
    /** One block of the tank's hose up the mast to the carriage, scaled like the hoist belt. */
    public static final PartialModel CRANE_TANK_HOSE = block("tank_hose");
    /** The carriage's hose from the mast run to the outer stage of an arm on the right side (carriage frame). */
    public static final PartialModel CRANE_TANK_HOSE_CARRIAGE_RIGHT = block("tank_hose_carriage_right");
    /** The carriage's hose from the mast run round the deck to the outer stage of an arm on the left side. */
    public static final PartialModel CRANE_TANK_HOSE_CARRIAGE_LEFT = block("tank_hose_carriage_left");
    /** The hose segment on the outer arm stage's top, moving with it. */
    public static final PartialModel CRANE_TANK_HOSE_OUTER = block("tank_hose_outer");
    /** The hose segment against the inner arm stage's side, moving with it to the nozzle. */
    public static final PartialModel CRANE_TANK_HOSE_INNER = block("tank_hose_inner");
    /** The nozzle at the grabber, moving with the inner stage. */
    public static final PartialModel CRANE_TANK_NOZZLE = block("tank_nozzle");

    /**
     * The deck of a pallet ({@link PalletRenderer}): wooden top boards on three runners, 3 px tall and a block wide,
     * authored from the pallet's own origin corner.
     * <p>
     * It is a partial model rather than a vanilla block state squashed flat, which is what the pallet was drawn as
     * until M28 step 9. A pallet is one of the two things in this mod a player meets as an <b>entity</b>, and the
     * first one they meet after a creeper takes a rack wall apart — so it has to read as a pallet of goods and not as
     * a slab of planks. It is also the one piece of this mod's geometry that was not under the Create-texture rule
     * before, because a block state carries somebody else's textures with it.
     */
    public static final PartialModel PALLET_DECK = PartialModel.of(Wareworks.asResource("block/pallet/deck"));

    /**
     * One block of a crane door curtain (issue #64, {@link CraneDoorRenderer}): slats on the north face of the cell, at
     * most 1 px deep ({@link CraneDoorLayout}); turned half around for the south face and a quarter for an X door.
     */
    public static final PartialModel CRANE_DOOR_CURTAIN =
            PartialModel.of(Wareworks.asResource("block/crane_door/curtain"));
    /** One slat of the curtain, drawn one by one where the rolled-up curtain crosses the top of its stack. */
    public static final PartialModel CRANE_DOOR_SLAT = PartialModel.of(Wareworks.asResource("block/crane_door/slat"));
    /** The 1 px bottom bar an open door leaves at the top of its stack. */
    public static final PartialModel CRANE_DOOR_LIP = PartialModel.of(Wareworks.asResource("block/crane_door/lip"));

    private WareworksPartialModels() {
    }

    private static PartialModel block(String name) {
        return PartialModel.of(Wareworks.asResource("block/stacker_crane/" + name));
    }

    /** Loads this class, so that every partial is created before the first model bake. */
    public static void init() {
        // static initialisation only
    }
}
