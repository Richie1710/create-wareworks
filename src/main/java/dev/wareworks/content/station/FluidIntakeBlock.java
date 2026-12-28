package dev.wareworks.content.station;

import com.mojang.serialization.MapCodec;

import dev.wareworks.registry.WareworksBlockEntityTypes;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * The fluid intake (issue #77, ADR-094): fluid enters the warehouse here without a bucket. It stands in the rack wall
 * facing the aisle like a warehouse input; a player's pipe fills it on any other face, and a crane with a Crane Fluid
 * Tank pumps it empty into a Fluid Bay. Not to be confused with the terminal's "intake port", which is the side of a
 * terminal that faces the aisle (ADR-022).
 * <p>
 * Everything else — placement facing the player, the wrench rotation, no ticker, removal — is
 * {@link WarehouseStationBlock}'s; the buffer and its rules are {@link FluidIntakeBlockEntity}'s.
 */
public class FluidIntakeBlock extends WarehouseStationBlock<FluidIntakeBlockEntity> {
    public static final MapCodec<FluidIntakeBlock> CODEC = simpleCodec(FluidIntakeBlock::new);

    public FluidIntakeBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    public Class<FluidIntakeBlockEntity> getBlockEntityClass() {
        return FluidIntakeBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends FluidIntakeBlockEntity> getBlockEntityType() {
        return WareworksBlockEntityTypes.FLUID_INTAKE.get();
    }
}
