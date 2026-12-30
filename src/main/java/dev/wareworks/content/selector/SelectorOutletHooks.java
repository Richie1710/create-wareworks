package dev.wareworks.content.selector;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.pipes.SmartFluidPipeBlockEntity;
import com.simibubi.create.content.logistics.funnel.FunnelBlockEntity;

import dev.wareworks.util.WareworksLang;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * A plain (not sneaking) click with a Recipe Selector on a funnel or a Smart Fluid Pipe (issue #88, ADR-101 D7, R2).
 * Without it Create's {@code ValueSettingsInputHandler} would take the selector as the block's filter item, or a
 * collecting funnel would swallow it. The listener runs on both sides at {@link EventPriority#HIGH}, ahead of Create's
 * handler (default priority), cancels the click with {@link InteractionResult#FAIL} (so a client does not try the off
 * hand next) and, on the server, says in the action bar what to do instead: sneak to place it, use a brass funnel, or
 * that an Ender selector never drives a funnel or pipe.
 * <p>
 * Only the event's own hand is read. With an empty main hand the click is Create's empty-hand click on the filter, which
 * an armed output selector sets back; a selector in the off hand cannot be caught there and need not be.
 */
public final class SelectorOutletHooks {
    private SelectorOutletHooks() {
    }

    /** Game bus: the plain-click catch, ahead of Create's value box handler. */
    public static void register(IEventBus gameBus) {
        gameBus.addListener(EventPriority.HIGH, SelectorOutletHooks::onRightClickBlock);
    }

    static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        ItemStack held = event.getItemStack();
        if (!(held.getItem() instanceof RecipeSelectorBlockItem item) || event.getEntity().isShiftKeyDown())
            return;
        Level level = event.getLevel();
        if (!level.isLoaded(event.getPos()))
            return;
        BlockEntity blockEntity = level.getBlockEntity(event.getPos());
        if (!(blockEntity instanceof FunnelBlockEntity) && !(blockEntity instanceof SmartFluidPipeBlockEntity))
            return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        if (event.getEntity() instanceof ServerPlayer player)
            player.displayClientMessage(WareworksLang.translateDirect(reasonFor(item, blockEntity)), true);
    }

    private static String reasonFor(BlockItem item, BlockEntity blockEntity) {
        if (item.getBlock() instanceof RecipeSelectorBlock selector && selector.isEnder())
            return WareworksLang.SELECTOR_REFUSED_ENDER_OUTLET;
        if (blockEntity instanceof FunnelBlockEntity) {
            BlockState state = blockEntity.getBlockState();
            if (!AllBlocks.BRASS_FUNNEL.has(state) && !AllBlocks.BRASS_BELT_FUNNEL.has(state))
                return WareworksLang.SELECTOR_REFUSED_OUTLET_NOT_FILTERING;
        }
        return WareworksLang.SELECTOR_SNEAK_TO_PLACE_OUTLET;
    }
}
