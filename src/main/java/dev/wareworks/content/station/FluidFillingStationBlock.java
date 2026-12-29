package dev.wareworks.content.station;

import com.mojang.serialization.MapCodec;

import dev.wareworks.registry.WareworksBlockEntityTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The fluid filling station (ADR-095): the player's own empty containers (buckets, glass bottles, any item Create's
 * Spout fills) are filled here from the warehouse's fluid stock, which a crane with a Crane Fluid Tank brings. It stands
 * in the rack wall facing the aisle like a fluid output, with the crane's port on the aisle side and an open chamber
 * with a nozzle on the player's side.
 * <p>
 * A right-click opens the station's screen whatever is in the hand (ADR-060, {@link StationScreenClick}); containers go
 * in through the screen's input slot, funnels and hoppers. A sneaking click uses the held item.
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

    /** Lets the items that act on the station keep their click (the wrench); everything else opens the screen. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        return StationScreenClick.useItemOn(stack, player);
    }

    /** Opens the station's screen, with or without an item in the main hand; a sneaking click is passed on. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (player.isSecondaryUseActive())
            return InteractionResult.PASS;
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof FluidFillingStationBlockEntity station)
            station.openScreen(serverPlayer);
        return InteractionResult.sidedSuccess(level.isClientSide);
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
