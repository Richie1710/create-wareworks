package dev.wareworks.content.controller;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.job.PlannerInput;
import dev.wareworks.core.production.FluidSupply;
import dev.wareworks.core.production.MadeFluidRoom;
import dev.wareworks.core.production.ProductionPlanInput;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.warehouse.FluidRoute;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;

/**
 * What one warehouse controller can deliver of fluid to a production plan (issue #55, ADR-089): the production planner's
 * {@link FluidSupply} over the controller's own fluid accounting.
 * <p>
 * <b>One container per fluid: its bucket.</b> A fluid cell is delivered in the fluid's own bucket item, and only when
 * that bucket is <i>exactly</i> what an empty bucket fills to ({@code FillRecipes}: emptied and refilled on probes), so the
 * millibuckets one container holds are the measured content, never a constant. A fluid without a bucket, an unknown id
 * (a removed mod) and a fluid whose bucket does not refill cleanly all answer "cannot be delivered", which the planner
 * turns into a named refusal and never into a crash.
 * <p>
 * The fluid a plan may claim is {@link WarehouseControllerBlockEntity#availableFluidTo}: what the bays hold, less what
 * open fill requests and open fluid lines already owe ({@link WarehouseControllerBlockEntity#fillLedger()}), behind the
 * fluid keeper rule's reserve for the taker's {@code access}. Answers are remembered per fluid for this one plan, so the
 * planner's repeated walks see one consistent world and the ledger is built once per fluid.
 * <p>
 * <b>The route of a new fluid line</b> (issue #70, ADR-093) is answered here too ({@link #route}): by tank when a crane
 * with a tank of this warehouse reaches the station and a bay holding the fluid
 * ({@link WarehouseControllerBlockEntity#tankCraneServes}) or, for a fluid a pattern makes, a bay it can land in
 * ({@link WarehouseControllerBlockEntity#tankCraneServesMade}, issue #82), by bucket otherwise; and so is the fluid
 * already standing in a station's compartment that a tank line may count on first ({@link #usableMb}). Both are
 * remembered per question for this one plan as well, and so is the room the bays have for a fluid a plan makes
 * ({@link #roomMb}, issue #82).
 * <p>
 * Server thread only.
 */
final class ControllerFluidSupply implements FluidSupply<ItemKey>, ProductionPlanInput.FluidRouting<RackPosition>,
        ProductionPlanInput.StationResidue<RackPosition> {
    private final WarehouseControllerBlockEntity controller;
    private final StockAccess access;
    private final Map<String, Optional<Delivery<ItemKey>>> known = new HashMap<>();
    private final Map<StationFluid, FluidRoute> routes = new HashMap<>();
    private final Map<StationFluid, Long> residues = new HashMap<>();
    private final Map<String, Long> rooms = new HashMap<>();

    /** One fluid at one station: the key of the remembered route and residue answers. */
    private record StationFluid(String fluid, RackPosition station) {
    }

    ControllerFluidSupply(WarehouseControllerBlockEntity controller, StockAccess access) {
        this.controller = Objects.requireNonNull(controller, "controller");
        this.access = Objects.requireNonNull(access, "access");
    }

    @Override
    public Optional<Delivery<ItemKey>> delivery(String fluidId) {
        return known.computeIfAbsent(Objects.requireNonNull(fluidId, "fluidId"), this::measure);
    }

    @Override
    public FluidRoute route(String fluidId, RackPosition station) {
        Objects.requireNonNull(fluidId, "fluidId");
        Objects.requireNonNull(station, "station");
        return routes.computeIfAbsent(new StationFluid(fluidId, station), key -> PatternFluids.resolve(fluidId)
                .map(FluidKey::of).filter(fluid -> tankServes(station, fluid))
                .map(fluid -> FluidRoute.TANK).orElse(FluidRoute.BUCKET));
    }

    /**
     * By tank when a tank crane reaches the station and a bay holding the fluid, or — for a fluid a pattern of this aisle
     * makes (issue #82) and the bays do not hold at all — a bay the made fluid can land in ({@link FluidRoute#forNewLine}).
     * A fluid no pattern makes keeps the rule of issue #70.
     */
    private boolean tankServes(RackPosition station, FluidKey fluid) {
        return FluidRoute.forNewLine(controller.tankCraneServes(station, fluid), controller.fluidStockOf(fluid) > 0L,
                controller.producibleFluids().contains(fluid),
                () -> controller.tankCraneServesMade(station, fluid)) == FluidRoute.TANK;
    }

    @Override
    public long usableMb(String fluidId, RackPosition station) {
        Objects.requireNonNull(fluidId, "fluidId");
        Objects.requireNonNull(station, "station");
        return residues.computeIfAbsent(new StationFluid(fluidId, station), key -> PatternFluids.resolve(fluidId)
                .map(fluid -> controller.tankResidue(FluidKey.of(fluid), station)).orElse(0L));
    }

    /** The fluid's own bucket, whether or not it refills cleanly; empty for an unknown fluid or one without a bucket. */
    @Override
    public Optional<ItemKey> bucketOf(String fluidId) {
        return PatternFluids.resolve(Objects.requireNonNull(fluidId, "fluidId")).map(Fluid::getBucket)
                .filter(bucket -> bucket != Items.AIR).map(ItemKey::of);
    }

    /**
     * Millibuckets of the fluid the bays can still take in (issue #82, ADR-096): the room of every bay a tank may return
     * it to ({@link WarehouseControllerBlockEntity#tankReturnBays}), capped by a fluid keeper's maximum
     * ({@link WarehouseControllerBlockEntity#fluidKeeperHeadroom}), less what open fluid orders still owe of it and what
     * the Fluid Intakes hold of it with no collect trip planned yet ({@link MadeFluidRoom}): that fluid lands in the same
     * room. Whether a tank crane exists does not matter here: an order made without one waits for one. 0 for an unknown
     * fluid.
     */
    @Override
    public long roomMb(String fluidId) {
        return rooms.computeIfAbsent(Objects.requireNonNull(fluidId, "fluidId"), id -> PatternFluids.resolve(id)
                .map(fluid -> {
                    FluidKey key = FluidKey.of(fluid);
                    long room = 0L;
                    for (PlannerInput.TankBay<RackPosition> bay : controller.tankReturnBays(key))
                        room = saturatedAdd(room, bay.millibuckets());
                    return MadeFluidRoom.roomMb(room, controller.fluidKeeperHeadroom(key),
                            controller.outstandingFluid(id), controller.uncollectedAtIntakes(key));
                }).orElse(0L));
    }

    @Override
    public boolean paused(String fluidId) {
        return controller.isFluidProductionPaused(Objects.requireNonNull(fluidId, "fluidId"));
    }

    @Override
    public int bufferSlots() {
        return WareworksConfig.productionBufferSlots();
    }

    @Override
    public int stackSize(ItemKey key) {
        return key.getMaxStackSize();
    }

    private static long saturatedAdd(long a, long b) {
        long sum = a + b;
        return ((a ^ sum) & (b ^ sum)) < 0L ? Long.MAX_VALUE : sum;
    }

    private Optional<Delivery<ItemKey>> measure(String fluidId) {
        Optional<Fluid> resolved = PatternFluids.resolve(fluidId);
        if (resolved.isEmpty())
            return Optional.empty();
        Fluid fluid = resolved.get();
        Item bucket = fluid.getBucket();
        if (bucket == Items.AIR)
            return Optional.empty();
        ItemKey filled = ItemKey.of(bucket);
        FluidKey fluidKey = FluidKey.of(fluid);
        return controller.fillRecipe(filled).filter(recipe -> recipe.fluid().equals(fluidKey))
                .map(recipe -> new Delivery<>(filled, recipe.emptyKey(), recipe.millibuckets(),
                        controller.availableFluidTo(access, fluidKey)));
    }
}
