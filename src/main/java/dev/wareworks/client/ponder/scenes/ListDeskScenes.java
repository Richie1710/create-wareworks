package dev.wareworks.client.ponder.scenes;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.equipment.clipboard.ClipboardContent;
import com.simibubi.create.content.equipment.clipboard.ClipboardOverrides.ClipboardType;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dev.wareworks.content.listdesk.ListDeskBlock;
import dev.wareworks.content.station.TerminalDisplaySide;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.registry.WareworksBlocks;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.EntityElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Ponder scene of the List Desk (issue #59): a list of items and amounts written onto a Clipboard without a warehouse,
 * then put into a Warehouse Terminal's list slot.
 * <p>
 * The desk's model has no moving or changing part, and everything it does happens in its screen, which Ponder cannot
 * open. The scene therefore tells the story with text, a plain right-click on the desk, item bubbles for the items
 * clicked into the list and the written clipboard carried over to the terminal as an item, where it is clicked into
 * the list slot the way {@link TerminalScenes} shows that slot.
 * <p>
 * Stage: the 7 x 5 x 7 template, the desk at {@code (2, 1, 3)} and a lone terminal two blocks east of it, both facing
 * north, the face nearest Ponder's camera. The terminal's intake port points south, away from the camera; it is not
 * part of an aisle here, since the scene is about the clipboard only. The storyboard also runs during lang datagen
 * without a level, so nothing here reads the level outside instruction callbacks, and the order of the
 * {@code .text(...)} calls defines the {@code text_n} keys.
 */
public final class ListDeskScenes {
    private static final int TEXT_TICKS = 70;
    private static final int TEXT_IDLE = 80;
    private static final int FADE_IDLE = 15;
    private static final int CONTROL_TICKS = 40;
    private static final int CLICK_LEAD = 7;
    /** Ticks between two item bubbles over the desk, one per item clicked into the list. */
    private static final int ITEM_STEP = 15;
    /** Ticks the written clipboard takes from the desk to the terminal's screen. */
    private static final int CARRY_TICKS = 30;
    /** How high the carried clipboard rises above the straight line between desk and terminal. */
    private static final double CARRY_ARC = 0.6;
    /** Height of the desk's top, where the written clipboard lies (the model's clipboard plate ends at 13.5 px). */
    private static final double DESK_TOP = 13.5 / 16.0;

    private ListDeskScenes() {
    }

    /** Writing a list onto a Clipboard at the desk, and handing it to a Warehouse Terminal. */
    public static void overview(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("list_desk", "Writing Lists Without a Warehouse");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(0.9f);

        BlockPos desk = util.grid().at(2, 1, 3);
        BlockPos terminal = util.grid().at(4, 1, 3);
        Direction front = Direction.NORTH;
        scene.world().setBlock(desk, WareworksBlocks.LIST_DESK.getDefaultState()
                .setValue(ListDeskBlock.FACING, front), false);
        scene.world().setBlock(terminal, WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, front.getOpposite())
                .setValue(WarehouseTerminalBlock.DISPLAY, TerminalDisplaySide.BACK), false);

        Vec3 deskTop = util.vector().topOf(desk);
        Vec3 deskFront = util.vector().blockSurface(desk, front);
        Vec3 screen = util.vector().blockSurface(terminal, front);
        ItemStack clipboard = AllBlocks.CLIPBOARD.asStack();
        ItemStack written = writtenClipboard();

        scene.showBasePlate();
        scene.idle(10);

        // --- 1: the desk -------------------------------------------------------------------------------------------
        scene.world().showSection(util.select().position(desk), Direction.DOWN);
        scene.idle(FADE_IDLE);
        scene.overlay().showText(TEXT_TICKS)
                .text("The List Desk writes a list of items and amounts onto a Clipboard, without a warehouse")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(deskTop);
        scene.idle(TEXT_IDLE);

        // --- 2: open it, the clipboard into its slot -----------------------------------------------------------------
        scene.overlay().showControls(deskFront, Pointing.RIGHT, CONTROL_TICKS).rightClick();
        scene.idle(CLICK_LEAD);
        scene.overlay().showText(TEXT_TICKS)
                .text("Right-click to open the desk, then put a Clipboard into its slot")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(deskFront);
        scene.idle(CONTROL_TICKS - CLICK_LEAD);
        scene.overlay().showControls(deskTop, Pointing.DOWN, CONTROL_TICKS).withItem(clipboard);
        scene.idle(TEXT_IDLE - CONTROL_TICKS + CLICK_LEAD);

        // --- 3: items into the list, then Write -----------------------------------------------------------------------
        ItemStack[] listed = {new ItemStack(Items.IRON_INGOT), new ItemStack(Items.OAK_LOG),
                new ItemStack(Items.REDSTONE)};
        scene.overlay().showText(TEXT_TICKS + 2 * ITEM_STEP)
                .text("Click items into the list and set their amounts, then press Write")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(deskTop);
        for (ItemStack item : listed) {
            scene.overlay().showControls(deskTop, Pointing.DOWN, ITEM_STEP).withItem(item);
            scene.idle(ITEM_STEP + 2);
        }
        scene.idle(TEXT_IDLE - listed.length * (ITEM_STEP + 2) + 2 * ITEM_STEP);
        scene.effects().indicateSuccess(desk);
        scene.idle(FADE_IDLE);

        // --- 4: the written clipboard into the terminal's list slot --------------------------------------------------
        scene.world().showSection(util.select().position(terminal), Direction.DOWN);
        scene.idle(FADE_IDLE);
        Vec3 from = util.vector().of(desk.getX() + 0.5, desk.getY() + DESK_TOP, desk.getZ() + 0.5);
        // In front of the screen, half a block out, where a player holding it would stand to click it in.
        Vec3 to = screen.add(0, 0, -0.5);
        ElementLink<EntityElement> carried = scene.world().createItemEntity(from, Vec3.ZERO, written.copy());
        scene.world().modifyEntity(carried, entity -> entity.setNoGravity(true));
        scene.idle(10);
        for (int tick = 1; tick <= CARRY_TICKS; tick++) {
            double t = (double) tick / CARRY_TICKS;
            double x = from.x + (to.x - from.x) * t;
            double y = from.y + (to.y - from.y) * t + CARRY_ARC * 4 * t * (1 - t);
            double z = from.z + (to.z - from.z) * t;
            scene.world().modifyEntity(carried, entity -> {
                entity.setDeltaMovement(Vec3.ZERO);
                entity.setOldPosAndRot();
                entity.setPos(x, y, z);
            });
            scene.idle(1);
        }
        scene.overlay().showOutline(PonderPalette.INPUT, "list", util.select().position(terminal), TEXT_TICKS);
        scene.overlay().showControls(screen, Pointing.LEFT, CONTROL_TICKS)
                .leftClick()
                .withItem(written);
        scene.idle(CLICK_LEAD);
        scene.world().modifyEntity(carried, Entity::discard);
        scene.effects().indicateSuccess(terminal);
        scene.overlay().showText(TEXT_TICKS)
                .text("Put the written Clipboard into a Warehouse Terminal's list slot: the whole list is fetched")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(screen);
        scene.idle(TEXT_IDLE);

        // --- 5: Load -------------------------------------------------------------------------------------------------
        scene.overlay().showControls(deskTop, Pointing.DOWN, CONTROL_TICKS).withItem(written);
        scene.idle(CLICK_LEAD);
        scene.overlay().showText(TEXT_TICKS + 20)
                .text("Load reads a clipboard back. From a Schematicannon's material list it takes only the amounts "
                        + "still missing")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(deskTop);
        scene.idle(TEXT_IDLE + 20);

        scene.markAsFinished();
    }

    /** A clipboard drawn as written, as the desk leaves it; the scene shows only its icon. */
    private static ItemStack writtenClipboard() {
        ItemStack stack = AllBlocks.CLIPBOARD.asStack();
        stack.set(AllDataComponents.CLIPBOARD_CONTENT, ClipboardContent.EMPTY.setType(ClipboardType.WRITTEN));
        return stack;
    }
}
