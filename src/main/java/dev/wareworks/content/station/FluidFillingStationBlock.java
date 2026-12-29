package dev.wareworks.content.station;

import com.mojang.serialization.MapCodec;

import dev.wareworks.registry.WareworksBlockEntityTypes;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * The fluid filling station (ADR-095): the player's own empty containers (buckets, glass bottles, any item Create's
 * Spout fills) are filled here from the warehouse's fluid stock, which a crane with a Crane Fluid Tank brings. It stands
 * in the rack wall facing the aisle like a fluid output, with the crane's port on the aisle side and an open chamber
 * with a nozzle on the player's side.
 * <p>
 * Everything else (placement facing the player, the wrench rotation, no ticker, removal) is
 * {@link WarehouseStationBlock}'s; the slots, the selected fluid and the fill are
 * {@link FluidFillingStationBlockEntity}'s.
 */
public class FluidFillingStationBlock extends WarehouseStationBlock<FluidFillingStationBlockEntity> {
    public static final MapCodec<FluidFillingStationBlock> CODEC = simpleCodec(FluidFillingStationBlock::new);

    public FluidFillingStationBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    public Class<FluidFillingStationBlockEntity> getBlockEntityClass() {
        return FluidFillingStationBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends FluidFillingStationBlockEntity> getBlockEntityType() {
        return WareworksBlockEntityTypes.FLUID_FILLING_STATION.get();
    }
}
