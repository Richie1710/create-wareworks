package dev.wareworks.content.crane;

import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * The Crane Door part's item (issue #64, design §5.1): a part is only placed on a Crane Door Sill or another part, and
 * copies its axis ({@link CraneDoorBlock#getStateForPlacement}); anywhere else it is refused with a message. A click
 * into a cell that cannot take a block at all is left to vanilla, which refuses it without a message. A Schematicannon
 * or {@code /setblock} writes states directly and is not refused.
 */
public class CraneDoorItem extends BlockItem {
    public CraneDoorItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!context.canPlace())
            return super.place(context);
        if (!CraneDoorPlacement.supportsDoorPart(level.getBlockState(pos.below()))) {
            if (!level.isClientSide)
                CraneDoorPlacement.refuse(level, pos, context.getPlayer(), WareworksLang.CRANE_DOOR_NEEDS_SUPPORT);
            return InteractionResult.FAIL;
        }
        return super.place(context);
    }
}
