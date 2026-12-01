package dev.wareworks.content.listdesk;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;

import dev.wareworks.content.station.StationScreenClick;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The List Desk (issue #59, spec §5.1): a desk where a player writes a list of items with amounts as ghosts and copies
 * it onto a Create clipboard, which a warehouse terminal then reads. It stands on its own: <b>no</b> warehouse member,
 * no ticker, no item capability on any face (a hopper could not write anything anyway), and no
 * {@code ClipboardCloneable}, so Create's clipboard copy and paste never takes a click on it.
 * <p>
 * Placed facing the player ({@link #FACING}); the wrench turns it and a sneaking wrench picks it up through
 * {@link ListDeskBlockEntity#destroy}, which drops the clipboard in its slot. The list itself is lost on a break: the
 * loot table is the plain block.
 * <p>
 * <b>Clicks</b> follow the stations' split ({@link StationScreenClick#useItemOnDesk}): a wrench where the player may
 * build, Create's goggles and anything a fake player holds keep their own click; everything else, a clipboard
 * included, reaches {@link #useWithoutItem} and opens the desk's screen.
 */
public class ListDeskBlock extends HorizontalDirectionalBlock implements IBE<ListDeskBlockEntity>, IWrenchable {
    public static final MapCodec<ListDeskBlock> CODEC = simpleCodec(ListDeskBlock::new);

    /** The model's outer bounds: the slanted plate and the clipboard on it reach almost to the top of the cell. */
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 16, 15);

    public ListDeskBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(FACING));
    }

    /** Faces the player who places it, so the plate tilts towards them. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    /** The wrench, goggles and a fake player's item keep their click; everything else opens the screen. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        return StationScreenClick.useItemOnDesk(stack, player);
    }

    /**
     * Opens the desk's screen, with or without an item in the main hand; a sneaking click that gets here is passed on,
     * as at the stations. The answer is consumed on both sides even without a block entity, so the client never goes
     * on to place or use the held item.
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (player.isSecondaryUseActive())
            return InteractionResult.PASS;
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof ListDeskBlockEntity desk)
            desk.openScreen(serverPlayer);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<ListDeskBlockEntity> getBlockEntityClass() {
        return ListDeskBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends ListDeskBlockEntity> getBlockEntityType() {
        return WareworksBlockEntityTypes.LIST_DESK.get();
    }
}
