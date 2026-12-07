package dev.wareworks.content.crane;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The stacker crane dock's upgrade slot (crane lights): one invisible slot, today for the {@link CraneBeaconItem}.
 * <p>
 * <b>Fitting</b> is a click with the beacon on the dock ({@link #fit}, from {@code CraneBeaconItem#onItemUseFirst}, so
 * it comes before the dock's own use). It passes the same protection checks as a rack upgrade kit
 * ({@code BayUpgrades#mayChange}): the level's {@code mayInteract}, the player's {@code mayUseItemAt} and adventure
 * mode. A dock that already has a beacon refuses a second one in the action bar and nothing is used up; a crane at
 * work may get one. A creative player keeps the beacon in hand.
 * <p>
 * <b>Taking out</b> is the wrench's job ({@code StackerCraneBlock#onWrenched}: a fitted beacon comes out instead of the
 * aisle turning; {@code #onSneakWrenched}: out first, then the dock is taken). Breaking the dock drops the beacon in
 * {@code StackerCraneBlockEntity#destroy}. The item moves between hand and slot as the very stack, so it keeps its
 * colour.
 */
public final class CraneUpgrades {
    private CraneUpgrades() {
    }

    /**
     * The beacon's click: runs on both sides, changes the world on the server only. Anything that is not a crane dock
     * passes.
     */
    public static InteractionResult fit(ItemStack beacon, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (player == null || !(level.getBlockEntity(pos) instanceof StackerCraneBlockEntity dock))
            return InteractionResult.PASS;
        if (!dock.beacon().isEmpty())
            return refuse(level, player, WareworksLang.CRANE_BEACON_ALREADY_FITTED);
        if (level.isClientSide)
            return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer))
            return InteractionResult.FAIL;
        if (!mayChange(serverPlayer, serverLevel, pos, context.getClickedFace(), beacon))
            return refuse(level, player, WareworksLang.CRANE_BEACON_NOT_ALLOWED);
        dock.setBeacon(beacon);
        if (!player.hasInfiniteMaterials())
            beacon.shrink(1);
        level.playSound(null, pos, SoundEvents.LANTERN_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);
        return InteractionResult.SUCCESS;
    }

    /**
     * Server: takes the fitted beacon out of {@code dock} and gives it to {@code player} (dropped at their feet when
     * the inventory is full), or drops it at the dock without a player.
     *
     * @return false when no beacon was fitted
     */
    public static boolean takeOut(StackerCraneBlockEntity dock, @Nullable Player player) {
        ItemStack beacon = dock.beacon();
        Level level = dock.getLevel();
        if (beacon.isEmpty() || level == null || level.isClientSide)
            return false;
        ItemStack taken = beacon.copy();
        dock.setBeacon(ItemStack.EMPTY);
        giveBack(level, dock.getBlockPos(), taken, player);
        level.playSound(null, dock.getBlockPos(), SoundEvents.LANTERN_BREAK, SoundSource.BLOCKS, 1.0F, 1.0F);
        return true;
    }

    /**
     * Server: gives a beacon taken out of the dock at {@code pos} to {@code player} (dropped at their feet when the
     * inventory is full), or drops it at the dock without a player.
     */
    public static void giveBack(Level level, BlockPos pos, ItemStack beacon, @Nullable Player player) {
        if (beacon.isEmpty())
            return;
        if (player != null)
            player.getInventory().placeItemBackInInventory(beacon);
        else
            Block.popResource(level, pos, beacon);
    }

    /**
     * Whether {@code player} may change the dock at {@code pos}: the same checks as {@code BayUpgrades#mayChange}
     * (the level's own check, the player's build check for this item and face, adventure mode). The beacon changes the
     * clicked dock itself, so {@code mayUseItemAt} is handed the position in front of the clicked face.
     */
    private static boolean mayChange(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face,
            ItemStack beacon) {
        return level.mayInteract(player, pos) && player.mayUseItemAt(pos.relative(face), face, beacon)
                && !player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer());
    }

    /**
     * Fails the click and tells a real player why, on the server only (the client predicts the same answer and says
     * nothing). A Deployer's fake player is refused silently.
     */
    private static InteractionResult refuse(Level level, Player player, String relativeKey) {
        if (!level.isClientSide && !(player instanceof FakePlayer))
            player.displayClientMessage(WareworksLang.translateDirect(relativeKey), true);
        return InteractionResult.FAIL;
    }
}
