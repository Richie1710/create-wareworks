package dev.wareworks.content.crane;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.core.job.JobType;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;

/**
 * The stacker crane dock's upgrade slot (crane lights, issue #70): one invisible slot that holds one
 * {@link CraneBeaconItem} and one {@link CraneFluidTankItem} at the same time.
 * <p>
 * <b>Fitting</b> is a click with the item on the dock ({@link #fit}, from the item's {@code onItemUseFirst}, so it
 * comes before the dock's own use). It passes the same protection checks as a rack upgrade kit
 * ({@code BayUpgrades#mayChange}): the level's {@code mayInteract}, the player's {@code mayUseItemAt} and adventure
 * mode, then the place event ({@code EventHooks#onBlockPlace}) claim mods and loggers hook. A dock that already has
 * one of that kind refuses a second one in the action bar and nothing is used up; a crane at work may get one. A
 * creative player keeps the item in hand. A tank keeping fluid moves it into the dock's tank as it is fitted.
 * <p>
 * <b>Taking out</b> is the wrench's job ({@code StackerCraneBlock#onWrenched}: a fitted upgrade comes out instead of
 * the aisle turning, the last fitted first, after the same checks as fitting; {@code #onSneakWrenched}: all out
 * first, then the dock is taken, which Create guards with its break event). A tank whose crane is on a pour trip stays
 * ({@link WareworksLang#CRANE_TANK_BUSY}) and the other upgrade is tried; a tank holding fluid comes out as an item
 * keeping it. Breaking the dock drops both in {@code StackerCraneBlockEntity#destroy}. A beacon moves between hand
 * and slot as the very stack, so it keeps its colour.
 */
public final class CraneUpgrades {
    private CraneUpgrades() {
    }

    /**
     * The click of a Crane Beacon or a Crane Fluid Tank: runs on both sides, changes the world on the server only.
     * Anything that is not a crane dock passes, and so does any other item.
     */
    public static InteractionResult fit(ItemStack stack, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (player != null && stack.getItem() instanceof CraneFluidTankItem
                && level.getBlockEntity(pos) instanceof FluidOutputBlockEntity output)
            return fitStockTank(output, stack, context);
        if (player == null || !(level.getBlockEntity(pos) instanceof StackerCraneBlockEntity dock))
            return InteractionResult.PASS;
        boolean tank = stack.getItem() instanceof CraneFluidTankItem;
        if (!tank && !(stack.getItem() instanceof CraneBeaconItem))
            return InteractionResult.PASS;
        if (tank ? dock.hasTank() : !dock.beacon().isEmpty())
            return refuse(level, player, tank ? WareworksLang.CRANE_TANK_ALREADY_FITTED
                    : WareworksLang.CRANE_BEACON_ALREADY_FITTED);
        if (level.isClientSide)
            return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer))
            return InteractionResult.FAIL;
        if (!mayChange(serverPlayer, serverLevel, pos, context.getClickedFace(), stack))
            return refuse(level, player, WareworksLang.CRANE_BEACON_NOT_ALLOWED);
        if (placeCancelled(serverPlayer, serverLevel, pos, context.getClickedFace()))
            return refuse(level, player, WareworksLang.CRANE_BEACON_NOT_ALLOWED);
        if (tank)
            dock.setFluidTankItem(stack);
        else
            dock.setBeacon(stack);
        if (!player.hasInfiniteMaterials())
            stack.shrink(1);
        level.playSound(null, pos, tank ? SoundEvents.COPPER_PLACE : SoundEvents.LANTERN_PLACE, SoundSource.BLOCKS,
                1.0F, 1.0F);
        return InteractionResult.SUCCESS;
    }

    /**
     * A Crane Fluid Tank clicked on a fluid output (issue #77, ADR-094): it becomes the output's stock tank
     * ({@link FluidOutputBlockEntity#fitTank}), after the same protection checks as on a dock. A second tank, a filled
     * tank whose fluid is not the filter's, and (without a filter) a fluid the output cannot ask for are refused in the
     * action bar ({@link FluidOutputBlockEntity#tankRefusal}), and the hand keeps the tank. The output's filter slot and
     * amount box let the tank through ({@code bypassesInput}), so a click on them fits the tank too.
     */
    private static InteractionResult fitStockTank(FluidOutputBlockEntity output, ItemStack stack,
            UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        Optional<Component> refusal = output.tankRefusal(stack);
        if (refusal.isPresent())
            return refuse(level, player, refusal.get());
        if (level.isClientSide)
            return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer))
            return InteractionResult.FAIL;
        if (!mayChange(serverPlayer, serverLevel, pos, context.getClickedFace(), stack)
                || placeCancelled(serverPlayer, serverLevel, pos, context.getClickedFace()))
            return refuse(level, player, WareworksLang.CRANE_BEACON_NOT_ALLOWED);
        InteractionResult fitted = output.fitTank(stack, player);
        if (fitted.consumesAction())
            level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);
        return fitted;
    }

    /**
     * The wrench's click on a fluid output with a stock tank fitted ({@code FluidOutputBlock#onWrenched}): the tank
     * comes out as one item keeping the stock's fluid ({@link FluidOutputBlockEntity#takeTank}), after the same checks
     * as fitting it; the output does not turn. Unlike a dock's tank it comes out at any time: the output then orders
     * under a fresh demand id, and a crane carrying a refill pours it back into a bay.
     *
     * @return {@link InteractionResult#PASS} without a stock tank (the wrench turns the output),
     *         {@link InteractionResult#FAIL} when the protection keeps it
     */
    public static InteractionResult takeOut(FluidOutputBlockEntity output, UseOnContext context) {
        Level level = output.getLevel();
        if (level == null || !output.stockFitted())
            return InteractionResult.PASS;
        if (level.isClientSide)
            return InteractionResult.SUCCESS;
        BlockPos pos = output.getBlockPos();
        Player player = context.getPlayer();
        if (player != null) {
            if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer))
                return InteractionResult.FAIL;
            Direction face = context.getClickedFace();
            if (!mayChange(serverPlayer, serverLevel, pos, face, context.getItemInHand())
                    || placeCancelled(serverPlayer, serverLevel, pos, face))
                return refuse(level, player, WareworksLang.CRANE_BEACON_NOT_ALLOWED);
        }
        giveBack(level, pos, output.takeTank(), player);
        level.playSound(null, pos, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, 1.0F, 1.0F);
        return InteractionResult.SUCCESS;
    }

    /**
     * The wrench's click on a dock with something fitted ({@code StackerCraneBlock#onWrenched}): runs on both sides,
     * changes the world on the server only. The last fitted upgrade comes out first; a tank whose crane has a pour job
     * is skipped (the player is told why, {@link WareworksLang#CRANE_TANK_BUSY}) and the other upgrade is tried. A
     * tank comes out as one item keeping the fluid it holds. Taking out passes the same checks as fitting
     * ({@link #mayChange} with the held wrench, then the place event), since it changes the same dock the same way; a
     * refusal keeps everything in the dock and tells a real player why. Without a player the item drops at the dock.
     *
     * @return {@link InteractionResult#PASS} when nothing is fitted (the wrench turns the aisle),
     *         {@link InteractionResult#FAIL} when nothing may come out (the aisle does not turn either)
     */
    public static InteractionResult takeOut(StackerCraneBlockEntity dock, UseOnContext context) {
        Level level = dock.getLevel();
        if (level == null || (dock.beacon().isEmpty() && !dock.hasTank()))
            return InteractionResult.PASS;
        if (level.isClientSide)
            return InteractionResult.SUCCESS;
        BlockPos pos = dock.getBlockPos();
        Player player = context.getPlayer();
        boolean tankBusy = dock.hasTank() && dock.currentJob().filter(job -> job.type().carriesFluid()).isPresent();
        boolean tankFirst = dock.tankComesOutFirst();
        boolean takeTank = dock.hasTank() && !tankBusy && (tankFirst || dock.beacon().isEmpty());
        boolean takeBeacon = !takeTank && !dock.beacon().isEmpty();
        // Told only when the busy tank is the upgrade that would have come out, and only to a player the protection
        // lets change this dock: then either nothing comes out, or the beacon comes out instead.
        boolean tellBusy = tankBusy && tankFirst && player != null;
        if (!takeTank && !takeBeacon && !tellBusy)
            return InteractionResult.FAIL;
        if (player != null) {
            if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer))
                return InteractionResult.FAIL;
            Direction face = context.getClickedFace();
            if (!mayChange(serverPlayer, serverLevel, pos, face, context.getItemInHand())
                    || placeCancelled(serverPlayer, serverLevel, pos, face))
                return refuse(level, player, WareworksLang.CRANE_BEACON_NOT_ALLOWED);
        }
        if (!takeTank && !takeBeacon)
            return refuse(level, player, WareworksLang.CRANE_TANK_BUSY);
        if (tellBusy)
            refuse(level, player, WareworksLang.CRANE_TANK_BUSY);
        ItemStack taken;
        if (takeTank) {
            taken = dock.fluidTankItemWithContent();
            dock.setFluidTankItem(ItemStack.EMPTY);
        } else {
            taken = dock.beacon().copy();
            dock.setBeacon(ItemStack.EMPTY);
        }
        giveBack(level, pos, taken, player);
        level.playSound(null, pos, takeTank ? SoundEvents.COPPER_BREAK : SoundEvents.LANTERN_BREAK,
                SoundSource.BLOCKS, 1.0F, 1.0F);
        return InteractionResult.SUCCESS;
    }

    /**
     * Server: gives an upgrade taken out of the dock at {@code pos} to {@code player} (dropped at their feet when the
     * inventory is full), or drops it at the dock without a player.
     */
    public static void giveBack(Level level, BlockPos pos, ItemStack upgrade, @Nullable Player player) {
        if (upgrade.isEmpty())
            return;
        if (player != null)
            player.getInventory().placeItemBackInInventory(upgrade);
        else
            Block.popResource(level, pos, upgrade);
    }

    /**
     * Whether {@code player} may change the dock at {@code pos}: the same checks as {@code BayUpgrades#mayChange}
     * (the level's own check, the player's build check for this item and face, adventure mode). An upgrade changes the
     * clicked dock itself, so {@code mayUseItemAt} is handed the position in front of the clicked face.
     */
    private static boolean mayChange(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face,
            ItemStack stack) {
        return level.mayInteract(player, pos) && player.mayUseItemAt(pos.relative(face), face, stack)
                && !player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer());
    }

    /**
     * Posts the place event a rack upgrade kit posts ({@code BayUpgrades#use}), so claim mods and loggers can refuse a
     * change of the dock. The dock's block does not change, so the snapshot is the standing dock and nothing has to be
     * undone when the event is cancelled: this runs before the slot changes.
     *
     * @return whether another mod cancelled the change
     */
    private static boolean placeCancelled(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face) {
        return EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, pos), face);
    }

    /**
     * Fails the click and tells a real player why, on the server only (the client predicts the same answer and says
     * nothing). A Deployer's fake player is refused silently.
     */
    private static InteractionResult refuse(Level level, Player player, String relativeKey) {
        return refuse(level, player, WareworksLang.translateDirect(relativeKey));
    }

    private static InteractionResult refuse(Level level, Player player, Component message) {
        if (!level.isClientSide && !(player instanceof FakePlayer))
            player.displayClientMessage(message, true);
        return InteractionResult.FAIL;
    }
}
