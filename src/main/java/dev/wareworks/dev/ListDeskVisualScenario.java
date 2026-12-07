package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.Window;
import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.equipment.clipboard.ClipboardContent;
import com.simibubi.create.content.equipment.clipboard.ClipboardEntry;
import com.simibubi.create.content.equipment.clipboard.ClipboardOverrides.ClipboardType;
import com.simibubi.create.content.equipment.clipboard.ClipboardScreen;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.schematics.cannon.MaterialChecklist;

import dev.wareworks.client.gui.ListDeskScreen;
import dev.wareworks.client.gui.WarehouseOptimizerScreen;
import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.content.controller.BranchLayout;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.item.ClipboardList;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskBlockEntity;
import dev.wareworks.content.listdesk.ListDeskButton;
import dev.wareworks.content.listdesk.ListDeskMenuLayout;
import dev.wareworks.content.listdesk.ListDeskStatus;
import dev.wareworks.content.station.OptimizerScreenState;
import dev.wareworks.content.station.TerminalListResult;
import dev.wareworks.content.station.WarehouseOptimizerBlock;
import dev.wareworks.content.station.WarehouseOptimizerBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.ListDeskLimits;
import dev.wareworks.core.terminal.ListEntry;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.lang.LangNumberFormat;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "listdesk": the List Desk (issue #59, spec §6) as a survival player uses it, on its real screen, in English
 * and in German.
 * <p>
 * <b>The scene.</b> A powered short aisle with a Warehouse Terminal and a Warehouse Optimizer on its right side and one
 * stocked chest on its left (64 iron, one torch, one ender pearl, one Sharpness V book, one iron pickaxe with damage
 * 100). The player is in survival mode ({@link VisualWorldProfile#playable}), so a click that moved an item would show in
 * the census, and carries two List Desks, four blank Create clipboards (clipboards 1 and 2 for the English round, 3 and 4
 * for the German one), 64 iron, 32 glass, 16 torches, 16 ender pearls and the same book and pickaxe.
 * <p>
 * <b>A round</b> places a desk with a real click on the ground and opens it with a real click; everything inside the
 * screen goes through {@link ScreenInput} at points the screen's own hit tests confirm: ghosts by cursor, by the
 * Shift-click branch ({@code addFromSlot}) and by a replacing click, the wheel, typed amounts (digits only, at most 7,
 * the server clamps, {@code E} and Escape inside the field), the duplicate refusal, the variant's tooltip, Write, the
 * armed Overwrite and its loss on a swapped clipboard (by clicks and, without any click, by the server), Create's own
 * Clipboard screen opened and closed on the written list (English only), a Schematicannon checklist loaded with its
 * missing amounts, Clear's second click, the 320 x 240 floor, and in English the written clipboard at the optimizer's
 * list cell and at the terminal, whose crane then delivers exactly the listed lines.
 * <p>
 * <b>The census</b> ({@link SceneItemCensus} of the aisle and the player, plus the desks' and the terminal's clipboard
 * slots, which no item capability shows) is taken after every act with the clipboards counted by item only, since
 * writing changes a clipboard's components: no ghost click moves anything, the number of clipboards never changes, and
 * the terminal's delivery only moves the listed lines from the rack into the buffer.
 * <p>
 * A desk's menu acts on at most 8 actions per game tick and pushes once per game tick, so the world is never frozen
 * here. The second render pass reopens the English desk and loads the clipboard the terminal has ticked off: the ticked
 * lines come back unticked, and the filled list is shot again without Flywheel.
 */
public final class ListDeskVisualScenario implements VisualScenario {
    public static final String NAME = "listdesk";

    private static final String WORLD_FOLDER = "wareworks_visual_listdesk";
    private static final long RUN_TIMEOUT_MILLIS = 15L * 60L * 1000L;

    private static final Direction AISLE = Direction.EAST;
    private static final int RAILS = 5;
    private static final int MOTOR_RPM = 128;
    private static final int CLEAR_MARGIN = 6;
    private static final int CLEAR_HEIGHT = 8;

    private static final RackPosition TERMINAL = RackPosition.of(1, 0, Side.RIGHT);
    private static final RackPosition OPTIMIZER = RackPosition.of(2, 0, Side.RIGHT);
    private static final RackPosition STOCK = RackPosition.of(2, 0, Side.LEFT);
    private static final RackPosition SPARE = RackPosition.of(3, 0, Side.LEFT);
    /** The two desks, relative to the dock, on the aisle's right side (+z for an aisle facing east). */
    private static final BlockPos DESK_EN = new BlockPos(3, 0, 4);
    private static final BlockPos DESK_DE = new BlockPos(4, 0, 4);

    // --- the player's inventory ---------------------------------------------------------------------------------------
    private static final int SLOT_DESKS = 0;
    private static final int SLOT_IRON = 5;
    private static final int SLOT_GLASS = 6;
    private static final int SLOT_TORCH = 7;
    private static final int SLOT_PEARL = 8;
    private static final int SLOT_BOOK = 9;
    private static final int SLOT_PICKAXE = 10;

    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey GLASS = ItemKey.of(Items.GLASS);
    private static final ItemKey TORCH = ItemKey.of(Items.TORCH);
    private static final ItemKey PEARL = ItemKey.of(Items.ENDER_PEARL);
    private static final int PICKAXE_DAMAGE = 100;
    private static final int IRON_WANTED = 64;
    private static final int WHEEL_STACK = 64;
    private static final int TYPED_TOO_MANY = 9_999_999;

    // --- the Schematicannon checklist of step 7 (as the GameTest listDeskLoadsAMaterialChecklist builds it) --------
    private static final List<Item> CHECKLIST_OPEN = List.of(Items.GLASS, Items.STONE, Items.COBBLESTONE,
            Items.OAK_PLANKS, Items.OAK_LOG, Items.BRICKS, Items.SAND, Items.GRAVEL, Items.TORCH);
    private static final List<Item> CHECKLIST_DONE = List.of(Items.DIRT, Items.IRON_INGOT, Items.GOLD_INGOT,
            Items.DIAMOND, Items.EMERALD, Items.REDSTONE);
    private static final int CHECKLIST_GLASS_GATHERED = 4;

    // --- windows ------------------------------------------------------------------------------------------------------
    private static final int FLOOR_WIDTH = 1280;
    private static final int FLOOR_HEIGHT = 960;
    private static final int FLOOR_GUI_SCALE = 4;
    private static final int FLOOR_GUI_WIDTH = 320;
    private static final int FLOOR_GUI_HEIGHT = 240;

    // --- the screen's colours (ListDeskScreen) --------------------------------------------------------------------
    private static final int COLOR_DONE = 0xFF5CD65C;
    private static final int COLOR_WARNING = 0xFFFFAA33;
    private static final int COLOR_REFUSED = 0xFFFF5555;

    // --- timing -------------------------------------------------------------------------------------------------------
    private static final int SCENE_READY_TIMEOUT_TICKS = 900;
    private static final int SCREEN_TIMEOUT_TICKS = 200;
    private static final int CLICK_TIMEOUT_TICKS = 100;
    private static final int RESIZE_TIMEOUT_TICKS = 200;
    private static final int RELOAD_TIMEOUT_TICKS = 600;
    private static final int DELIVERY_TIMEOUT_TICKS = 2400;
    private static final int SETTLE_TICKS = 4;
    /** Ticks after an action that must not change anything, before the server is asked whether it did. */
    private static final int QUIET_TICKS = 6;
    /** Above vanilla's 250 ms in which a second click on the same slot is a double click ("pick up all"). */
    private static final int SLOT_CLICK_GAP_TICKS = 10;
    private static final String GERMAN = "de_de";
    private static final String ENGLISH = "en_us";

    /** Looking up at the open sky from beside the desks, so the use key hits no block. */
    private static final CameraView SKY = CameraView.of("sky", 3.5, 2.2, 7.0, 3.5, 40.0, 14.0);
    /** Beside the terminal and the optimizer, both within reach of their screens. */
    private static final CameraView AT_STATIONS = CameraView.of("stations", 1.5, 2.2, 3.8, 1.5, 0.5, 1.0);

    /** One round: its language, its desk and its two clipboards' inventory slots. */
    private record Round(String suffix, boolean german, BlockPos desk, int clipFirst, int clipSecond) {
        String tag() {
            return "listdesk" + suffix + ": ";
        }
    }

    private static final Round ROUND_EN = new Round("", false, DESK_EN, 1, 2);
    private static final Round ROUND_DE = new Round("-de", true, DESK_DE, 3, 4);

    private final VisualLanguage language = new VisualLanguage(RELOAD_TIMEOUT_TICKS, SETTLE_TICKS);
    /** Server thread: the scene's census box and what it, the desks and the player must hold. */
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    private volatile Map<ItemKey, Long> expected = Map.of();
    /** The Sharpness V book's key, built on the server with its registries and read by both threads. */
    private volatile ItemKey book = IRON;
    private static final ItemKey PICKAXE = pickaxeKey();
    /** Server thread: the clipboard stack in a desk's slot when a button was armed, to prove the arming changed nothing. */
    private volatile ItemStack armedClipboard = ItemStack.EMPTY;
    private volatile int armedRevision;
    /** The lines the checklist of the current round loads, computed when it is written. */
    private volatile List<DeskLine<ItemKey>> checklistLines = List.of();
    /** The clipboard content before Create's screen opened it (English round). */
    private volatile ClipboardContent beforeCreateScreen = ClipboardContent.EMPTY;
    private int windowWidth;
    private int windowHeight;
    private int guiWidth;
    private int guiHeight;
    private int guiScaleOption;

    @Override
    public String name() {
        return NAME;
    }

    /** A survival player with the vanilla reach: a click that moved an item would show in the census. */
    @Override
    public VisualWorldProfile worldProfile() {
        return VisualWorldProfile.playable(WORLD_FOLDER, WORLD_FOLDER, GameType.SURVIVAL);
    }

    @Override
    public void setup(VisualScript script) {
        script.client("listdesk: give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "listdesk run"))
                .server("listdesk: clear the area and place the creative motor", this::placeMotor)
                .server("listdesk: build the aisle, the terminal, the optimizer and the stocked chest",
                        this::buildAisle)
                .serverUntil("listdesk: wait until the controller has indexed the stock",
                        this::sceneReady, SCENE_READY_TIMEOUT_TICKS)
                .server("listdesk: fill the player's inventory", this::fillInventory)
                .waitTicks(SETTLE_TICKS)
                .server("listdesk: baseline census of the aisle, the desks and the player", (server, context) -> {
                    expected = census(server, context);
                    LOGGER.info(PREFIX + "listdesk: baseline census {}", SceneItemCensus.describe(expected));
                });
        lift(script, "listdesk: ");
    }

    /**
     * Lifts the player off the ground and lets it fly, and waits until the client flies too: a survival player on the
     * ground stops flying at once ({@code LocalPlayer#aiStep}), and every camera view here is a point in the air.
     */
    private static void lift(VisualScript script, String tag) {
        script.server(tag + "lift the player into the air and let it fly", (server, context) -> {
            ServerPlayer player = context.serverPlayer(server);
            player.teleportTo(server.overworld(), player.getX(), player.getY() + 2.0, player.getZ(), player.getYRot(),
                    player.getXRot());
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }).serverUntil(tag + "the server has the player's answer to the lift",
                (server, context) -> RealClicks.teleportConfirmed(context.serverPlayer(server)), SCREEN_TIMEOUT_TICKS);
        RealClicks.fly(script, tag.replace(": ", ""));
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        if (pass == VisualPass.FLYWHEEL) {
            round(script, ROUND_EN);
            language.switchTo(script, "listdesk: ", GERMAN);
            round(script, ROUND_DE);
            language.switchTo(script, "listdesk: ", ENGLISH);
            return;
        }
        reloadTheTickedList(script);
        script.client("listdesk: every check passed",
                context -> LOGGER.info(PREFIX + "listdesk: ALL CHECKS PASSED in English and German"));
    }

    @Override
    public String status(VisualContext context) {
        Screen open = context.minecraft().screen;
        if (open instanceof ListDeskScreen desk)
            return String.format(Locale.ROOT, "screen=list_desk lines=%d selected=%d scroll=%d armed=%s amount='%s'",
                    desk.shownLines().size(), desk.selected(), desk.scroll(), desk.armed().map(Enum::name)
                            .orElse("none"), desk.amountText());
        return "screen=" + (open == null ? "none" : open.getClass().getSimpleName());
    }

    // --- one language round -------------------------------------------------------------------------------------------

    private void round(VisualScript script, Round round) {
        String tag = round.tag();
        String suffix = round.suffix();

        // 1. Place the desk and open it with real clicks; the round's first clipboard into the slot.
        selectHotbar(script, tag, SLOT_DESKS, "a List Desk",
                stack -> stack.is(WareworksBlocks.LIST_DESK.get().asItem()));
        lift(script, tag);
        RealClicks.rightClick(script, "listdesk" + suffix, RealClicks.click("the ground for the desk",
                round.desk().below(), Direction.UP, new Vec3(0.0, 2.2, 2.2)));
        script.waitTicks(QUIET_TICKS)
                .server(tag + "CHECK the desk stands", (server, context) -> {
                    if (desk(server, context, round) != null)
                        return;
                    ServerPlayer player = context.serverPlayer(server);
                    BlockPos at = context.origin().offset(round.desk());
                    throw new VisualTestException("no desk at " + at + ": the block there is "
                            + server.overworld().getBlockState(at) + ", below " + server.overworld().getBlockState(
                                    at.below()) + "; the player (" + player.gameMode.getGameModeForPlayer() + ") at "
                            + player.position() + " holds " + player.getMainHandItem() + " in slot "
                            + player.getInventory().selected);
                })
                .server(tag + "CHECK the desk was placed from the player's stack", (server, context) -> {
                    expected = SceneItemCensus.plus(expected, ItemKey.of(WareworksBlocks.LIST_DESK.get()), -1);
                    census(server, context, round, "placing the desk took one desk from the player");
                    pass(round, "the desk was placed with a real click");
                });
        openDesk(script, round);
        script.client(tag + "CHECK the desk opens empty", context -> {
            ListDeskScreen screen = screen(context);
            if (!screen.shownLines().isEmpty())
                throw new VisualTestException("a new desk lists " + screen.shownLines());
            requireStatus(screen, WareworksLang.LIST_DESK_HINT);
            pass(round, "a new desk opens with an empty list and the hint");
        });
        clipboardIntoDesk(script, round, round.clipFirst());
        parkAndShoot(script, round, "listdesk-empty" + suffix);

        // 2. The list, filled with ghosts.
        fill(script, round);
        parkAndShoot(script, round, "listdesk-filled" + suffix);

        // 3. A duplicate is not sent; a variant's cell says it is exact.
        duplicateAndVariant(script, round);

        // 4. Write onto the blank clipboard; 5. Overwrite needs a second click and is lost on a swap.
        write(script, round);
        overwrite(script, round);

        // 6. Create's own Clipboard screen keeps the written list (English only).
        if (!round.german())
            createScreen(script, round);

        // 7. A Schematicannon checklist loaded, edited, cleared and loaded back.
        loadChecklist(script, round);

        // 9. The floor every layout is measured against.
        floor(script, round);
        closeScreen(script, tag);

        // 8. The written list at the optimizer and at the terminal (English only).
        if (!round.german()) {
            optimizer(script, round);
            terminal(script, round);
        }
    }

    // --- 2: filling the list ------------------------------------------------------------------------------------------

    private void fill(VisualScript script, Round round) {
        String tag = round.tag();
        // Iron by cursor onto "+": the ghost is added, the 64 ingots stay on the cursor.
        cursorOnto(script, round, SLOT_IRON, IRON, "the iron", ScreenInput::listDeskAddCell, "the \"+\" cell",
                lines(line(IRON, 1)));
        // Glass by the Shift-click branch: the slot is hit-tested, then the screen's addFromSlot runs.
        script.client(tag + "Shift-click the glass in the inventory (hit-tested, the screen's branch called)",
                context -> {
                    ListDeskScreen screen = screen(context);
                    requireEmptyCursor(screen);
                    ScreenInput.Point point = ScreenInput.hotbarSlot(screen, SLOT_GLASS);
                    Slot slot = inventorySlot(screen, SLOT_GLASS);
                    if (!slot.isActive() || !ItemKey.of(slot.getItem()).equals(GLASS))
                        throw new VisualTestException("the glass slot at " + point + " holds " + slot.getItem());
                    if (!screen.addFromSlot(slot))
                        throw new VisualTestException("the screen did not take the glass from its slot");
                });
        awaitLines(script, round, "the glass is added", lines(line(IRON, 1), line(GLASS, 1)));
        serverLines(script, round, "a Shift-click adds the glass as a ghost and moves nothing",
                lines(line(IRON, 1), line(GLASS, 1)));
        cursorOnto(script, round, SLOT_TORCH, TORCH, "the torches", ScreenInput::listDeskAddCell, "the \"+\" cell",
                lines(line(IRON, 1), line(GLASS, 1), line(TORCH, 1)));
        // Pearls onto the torch's cell: the ghost is replaced, amount 1, the pearls stay on the cursor.
        cursorOnto(script, round, SLOT_PEARL, PEARL, "the ender pearls", screen -> ScreenInput.listDeskCell(screen, 2),
                "the torch's cell", lines(line(IRON, 1), line(GLASS, 1), line(PEARL, 1)));
        script.client(tag + "CHECK a cursor click replaces the ghost", context -> pass(round,
                "a cursor click replaces the ghost: the cell holds 1 ender pearl and the cursor kept the pearls"));
        cursorOnto(script, round, SLOT_TORCH, TORCH, "the torches", ScreenInput::listDeskAddCell, "the \"+\" cell",
                lines(line(IRON, 1), line(GLASS, 1), line(PEARL, 1), line(TORCH, 1)));
        cursorOnto(script, round, SLOT_BOOK, null, "the Sharpness V book", ScreenInput::listDeskAddCell,
                "the \"+\" cell", null);
        cursorOnto(script, round, SLOT_PICKAXE, PICKAXE, "the damaged pickaxe", ScreenInput::listDeskAddCell,
                "the \"+\" cell", null);
        awaitLinesBy(script, round, "the book and the pickaxe are listed", () -> lines(line(IRON, 1), line(GLASS, 1),
                line(PEARL, 1), line(TORCH, 1), line(book, 1), line(PICKAXE, 1)));
        script.client(tag + "CHECK the book and the pickaxe are exact variants", context -> {
            List<DeskLine<ItemKey>> shown = screen(context).shownLines();
            if (shown.get(4).key().isPlain() || shown.get(5).key().isPlain() || !shown.get(0).key().isPlain())
                throw new VisualTestException("the variant marks are wrong: " + shown);
            if (!shown.get(4).key().equals(book) || !shown.get(5).key().equals(PICKAXE))
                throw new VisualTestException("the book or the pickaxe lost its components: " + shown);
            pass(round, "the book and the damaged pickaxe keep their components (variant dot), the iron is plain");
        });

        // The wheel over the iron: three notches up, one down.
        script.client(tag + "turn the wheel three notches up over the iron", context -> {
            for (int notch = 0; notch < 3; notch++)
                ScreenInput.scroll(context.minecraft(), ScreenInput.listDeskCell(screen(context), 0), 1.0);
        });
        awaitAmount(script, round, "three notches up", 0, 4);
        script.client(tag + "turn the wheel one notch down over the iron", context -> ScreenInput.scroll(
                context.minecraft(), ScreenInput.listDeskCell(screen(context), 0), -1.0));
        awaitAmount(script, round, "one notch down", 0, 3);
        script.client(tag + "CHECK the wheel", context -> pass(round, "the wheel: +3 notches give 4, -1 gives 3"));
        // Shift + wheel cannot be held (ScreenInput#requireNoModifiers): the screen's branch for it.
        script.client(tag + "Shift + one wheel notch over the iron (the screen's branch called)", context -> {
            if (!screen(context).stepAmount(0, 1, true))
                throw new VisualTestException("a stack step on the iron sent nothing");
        });
        awaitAmount(script, round, "a stack up", 0, 3 + WHEEL_STACK);
        script.client(tag + "CHECK a Shift notch adds a stack", context -> pass(round,
                "a Shift notch adds one stack of the item: 3 + 64 = 67"));

        // Typing the amount.
        clickField(script, round, "select the iron with an empty hand", false);
        script.client(tag + "CHECK the first click into the field selects all of '67'", context -> {
            ListDeskScreen screen = screen(context);
            String highlight = ScreenInput.listDeskAmountHighlight(screen);
            if (!screen.amountText().equals("67") || !highlight.equals("67"))
                throw new VisualTestException("the field holds '" + screen.amountText() + "' with '" + highlight
                        + "' selected");
            pass(round, "the first click into the field selects the whole amount '67'");
        });
        type(script, round, "64");
        script.client(tag + "press E while the field has focus", context -> ScreenInput.key(context.minecraft(),
                GLFW.GLFW_KEY_E))
                .waitTicks(SETTLE_TICKS)
                .client(tag + "CHECK E stays in the field", context -> {
                    ListDeskScreen screen = screen(context);
                    if (!screen.amountText().equals("64"))
                        throw new VisualTestException("after E the field holds '" + screen.amountText() + "'");
                    pass(round, "E stays in the field: the window is still open and the field holds '64'");
                });
        key(script, round, GLFW.GLFW_KEY_ENTER, "Enter");
        awaitAmount(script, round, "Enter sends 64", 0, 64);
        clickField(script, round, "click the field again", true);
        type(script, round, "abc");
        script.client(tag + "CHECK letters are not taken", context -> {
            if (!screen(context).amountText().equals("64"))
                throw new VisualTestException("after 'abc' the field holds '" + screen(context).amountText() + "'");
        });
        key(script, round, GLFW.GLFW_KEY_BACKSPACE, "Backspace");
        script.client(tag + "CHECK Backspace empties the selected field", context -> {
            if (!screen(context).amountText().isEmpty())
                throw new VisualTestException("after Backspace the field holds '" + screen(context).amountText()
                        + "'");
        });
        key(script, round, GLFW.GLFW_KEY_ENTER, "Enter on the empty field");
        script.waitTicks(QUIET_TICKS);
        awaitAmount(script, round, "an empty Enter keeps 64", 0, 64);
        script.client(tag + "CHECK an empty field restores the amount", context -> {
            if (!screen(context).amountText().equals("64"))
                throw new VisualTestException("after an empty Enter the field holds '" + screen(context).amountText()
                        + "'");
        });
        // Escape first leaves the field and drops what was typed; the window stays.
        clickField(script, round, "click the field for Escape", true);
        type(script, round, "5");
        key(script, round, GLFW.GLFW_KEY_ESCAPE, "Escape");
        script.waitTicks(QUIET_TICKS).client(tag + "CHECK Escape first leaves the field", context -> {
            ListDeskScreen screen = screen(context);
            if (!screen.amountText().equals("64"))
                throw new VisualTestException("after Escape the field holds '" + screen.amountText() + "'");
            pass(round, "Escape first leaves the field and drops the typed '5'; the window stays open");
        });
        awaitAmount(script, round, "Escape sends nothing", 0, 64);
        // A second click into the field while typing keeps what was typed.
        clickField(script, round, "click the field for a second click", true);
        type(script, round, "6");
        clickField(script, round, "click into the field a second time while typing", true);
        script.client(tag + "CHECK a second click keeps the typed digits", context -> {
            if (!screen(context).amountText().equals("6"))
                throw new VisualTestException("after the second click the field holds '"
                        + screen(context).amountText() + "'");
        });
        type(script, round, "3");
        key(script, round, GLFW.GLFW_KEY_ENTER, "Enter");
        awaitAmount(script, round, "the typed 63", 0, 63);
        script.client(tag + "CHECK the second click", context -> pass(round,
                "a second click into the field places the cursor and keeps the typed '6'; '63' was sent"));
        clickField(script, round, "click the field for too many", true);
        type(script, round, String.valueOf(TYPED_TOO_MANY));
        key(script, round, GLFW.GLFW_KEY_ENTER, "Enter");
        awaitAmount(script, round, "9999999 clamped", 0, ListDeskLimits.MAX_AMOUNT);
        clickField(script, round, "click the field to set 64 back", true);
        type(script, round, "64");
        key(script, round, GLFW.GLFW_KEY_ENTER, "Enter");
        awaitAmount(script, round, "64 again", 0, IRON_WANTED);
        script.client(tag + "CHECK typed amount", context -> pass(round, "typed amount: 'abc' ignored, an empty "
                + "Enter restores 64, 9999999 is clamped to 1,000,000 by the server, 64 set back"));

        // Right-click removes the glass; the followers move up.
        script.client(tag + "right-click the glass", context -> {
            requireEmptyCursor(screen(context));
            ScreenInput.rightClick(context.minecraft(), ScreenInput.listDeskCell(screen(context), 1));
        });
        awaitLinesBy(script, round, "the glass is removed", this::filledLines);
        script.server(tag + "CHECK the filled list on the server", (server, context) -> {
            requireLines(desk(server, context, round).list().lines(), filledLines(), "the server's list");
            census(server, context, round, "filling the list moved no item");
            pass(round, "the filled list: iron 64, ender pearl 1, torch 1, book 1, pickaxe 1");
        });
    }

    private List<DeskLine<ItemKey>> filledLines() {
        return lines(line(IRON, IRON_WANTED), line(PEARL, 1), line(TORCH, 1), line(book, 1), line(PICKAXE, 1));
    }

    // --- 3: the duplicate and the variant -----------------------------------------------------------------------------

    private void duplicateAndVariant(VisualScript script, Round round) {
        String tag = round.tag();
        script.server(tag + "remember the desk's revision", (server, context) -> armedRevision =
                desk(server, context, round).revision());
        pickUp(script, round, SLOT_IRON, "the iron");
        script.client(tag + "click the iron onto the \"+\" cell again", context -> click(context,
                        ScreenInput.listDeskAddCell(screen(context))))
                .waitTicks(QUIET_TICKS)
                .client(tag + "CHECK the duplicate is selected and named", context -> {
                    ListDeskScreen screen = screen(context);
                    if (screen.selected() != 0)
                        throw new VisualTestException("the duplicate selected entry " + screen.selected());
                    requireStatus(screen, ListDeskStatus.Kind.ALREADY_LISTED.langKey());
                    requireColor(screen, COLOR_REFUSED);
                    requireLines(screen.shownLines(), filledLines(), "the shown list");
                });
        putBack(script, round, SLOT_IRON, "the iron");
        script.server(tag + "CHECK nothing was sent for the duplicate", (server, context) -> {
            ListDeskBlockEntity desk = desk(server, context, round);
            if (desk.revision() != armedRevision)
                throw new VisualTestException("the duplicate changed the desk's list");
            requireLines(desk.list().lines(), filledLines(), "the server's list");
            census(server, context, round, "a duplicate ghost moved no item");
            pass(round, "an item already listed is not sent: the iron is selected and the status says so");
        });
        parkAndShoot(script, round, "listdesk-duplicate" + round.suffix());
        script.client(tag + "rest the mouse on the book's cell", context -> ScreenInput.hover(context.minecraft(),
                        ScreenInput.listDeskCell(screen(context), 3)))
                .waitTicks(SETTLE_TICKS)
                .client(tag + "CHECK the book's tooltip names the exact variant", context -> {
                    ListDeskScreen screen = screen(context);
                    String exact = WareworksLang.translateDirect(WareworksLang.LIST_DESK_CELL_EXACT).getString();
                    List<String> bookTip = strings(ScreenInput.listDeskTooltip(screen,
                            ScreenInput.listDeskCell(screen, 3)));
                    List<String> ironTip = strings(ScreenInput.listDeskTooltip(screen,
                            ScreenInput.listDeskCell(screen, 0)));
                    if (!bookTip.contains(exact) || ironTip.contains(exact))
                        throw new VisualTestException("the exact line is in the book's tooltip " + bookTip
                                + " and in the iron's " + ironTip);
                    String amount = WareworksLang.translateDirect(WareworksLang.LIST_DESK_CELL_AMOUNT, number(1),
                            number(1), number(0)).getString();
                    if (!bookTip.contains(amount))
                        throw new VisualTestException("the book's tooltip " + bookTip + " lacks '" + amount + "'");
                    pass(round, "the book's tooltip has the cell_exact line, the iron's does not: " + bookTip);
                })
                .shot("listdesk-variant" + round.suffix());
    }

    // --- 4 and 5: Write and Overwrite ---------------------------------------------------------------------------------

    private void write(VisualScript script, Round round) {
        String tag = round.tag();
        script.waitTicks(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS)
                .client(tag + "press Write", context -> {
                    ListDeskScreen screen = screen(context);
                    click(context, ScreenInput.listDeskButton(screen, ListDeskButton.WRITE));
                    if (screen.armed().isPresent())
                        throw new VisualTestException("Write on a blank clipboard armed " + screen.armed());
                })
                .until(tag + "the screen says written", context -> statusIs(screen(context),
                        WareworksLang.LIST_DESK_MESSAGE_WRITTEN, number(5), number(1)), CLICK_TIMEOUT_TICKS)
                .client(tag + "CHECK the written status", context -> requireColor(screen(context), COLOR_DONE))
                .server(tag + "CHECK the clipboard carries the list", (server, context) -> {
                    ListDeskBlockEntity desk = desk(server, context, round);
                    requireWritten(desk.clipboard(), desk.list().lines(), "the written clipboard");
                    census(server, context, round, "writing moved no item");
                    pass(round, "Write on a blank clipboard writes with one click: " + clipboardLines(desk.clipboard()));
                });
        parkAndShoot(script, round, "listdesk-written" + round.suffix());
    }

    private void overwrite(VisualScript script, Round round) {
        String tag = round.tag();
        arm(script, round, ListDeskButton.WRITE, "Write onto the written clipboard");
        script.waitTicks(SETTLE_TICKS)
                .client(tag + "CHECK the armed Write", context -> {
                    ListDeskScreen screen = screen(context);
                    if (!screen.armed().filter(ListDeskButton.WRITE::equals).isPresent())
                        throw new VisualTestException("Write is not armed: " + screen.armed());
                    pass(round, "Write onto a clipboard with writing arms the button ('"
                            + WareworksLang.translateDirect(WareworksLang.LIST_DESK_WRITE_CONFIRM).getString() + "')");
                })
                .client(tag + "rest the mouse beside the armed button", context -> parkMouse(context))
                .waitTicks(SETTLE_TICKS)
                .shot("listdesk-overwrite" + round.suffix());
        requireArmedChangedNothing(script, round, "the armed Write");

        // The clipboard swapped by real clicks for the round's second one and back: disarmed.
        clickMenuSlot(script, round, "take the written clipboard out of the desk", screen -> ScreenInput.menuSlot(
                screen, 0), context -> !screen(context).getMenu().getCarried().isEmpty());
        clickMenuSlot(script, round, "swap it for the blank clipboard in the inventory", screen -> ScreenInput
                .hotbarSlot(screen, round.clipSecond()), context -> ClipboardList.read(screen(context).getMenu()
                        .getCarried()).isEmpty());
        clickMenuSlot(script, round, "put the blank clipboard into the desk", screen -> ScreenInput.menuSlot(screen, 0),
                context -> screen(context).getMenu().getCarried().isEmpty());
        script.client(tag + "CHECK the swap disarmed Write", context -> {
            if (screen(context).armed().isPresent())
                throw new VisualTestException("Write is still armed after the swap");
        });
        clickMenuSlot(script, round, "take the blank clipboard out again", screen -> ScreenInput.menuSlot(screen, 0),
                context -> !screen(context).getMenu().getCarried().isEmpty());
        clickMenuSlot(script, round, "swap it back for the written one", screen -> ScreenInput.hotbarSlot(screen,
                round.clipSecond()), context -> !ClipboardList.read(screen(context).getMenu().getCarried()).isEmpty());
        clickMenuSlot(script, round, "put the written clipboard back into the desk", screen -> ScreenInput.menuSlot(
                screen, 0), context -> screen(context).getMenu().getCarried().isEmpty());
        script.client(tag + "CHECK armed write disarms on a swap", context -> {
                    if (screen(context).armed().isPresent())
                        throw new VisualTestException("Write is armed again with the written clipboard back");
                    pass(round, "armed write disarms on a swap: the clipboard swapped by clicks and back, Write is "
                            + "no longer armed");
                })
                .server(tag + "census after the swap", (server, context) -> census(server, context, round,
                        "swapping the clipboards moved them only"));

        // Without any click: armed, then the server swaps the clipboard in the slot (as another hand would) and back.
        arm(script, round, ListDeskButton.WRITE, "Write again");
        script.server(tag + "swap the slot's clipboard with the second one on the server, no click",
                        (server, context) -> swapOnServer(server, context, round))
                .until(tag + "the screen shows the blank clipboard in the slot", context -> ClipboardList.read(
                        screen(context).getMenu().getSlot(0).getItem()).isEmpty(), CLICK_TIMEOUT_TICKS)
                .client(tag + "CHECK the stack change alone disarmed Write", context -> {
                    if (screen(context).armed().isPresent())
                        throw new VisualTestException("Write stays armed for another clipboard");
                })
                .server(tag + "swap the clipboards back on the server", (server, context) -> swapOnServer(server,
                        context, round))
                .until(tag + "the screen shows the written clipboard again", context -> !ClipboardList.read(
                        screen(context).getMenu().getSlot(0).getItem()).isEmpty(), CLICK_TIMEOUT_TICKS)
                .client(tag + "CHECK a swap without a click disarms for good", context -> {
                    if (screen(context).armed().isPresent())
                        throw new VisualTestException("Write is armed again once the written clipboard is back");
                    pass(round, "a clipboard swapped without a click drops the armed Write for good");
                })
                .server(tag + "census after the server's swap", (server, context) -> census(server, context, round,
                        "the server's swap moved the clipboards only"));

        // Armed again, and confirmed.
        arm(script, round, ListDeskButton.WRITE, "Write once more");
        script.waitTicks(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS)
                .client(tag + "confirm Write with the second click", context -> click(context,
                        ScreenInput.listDeskButton(screen(context), ListDeskButton.WRITE)))
                .serverUntil(tag + "the confirmed Write replaced the clipboard", (server, context) ->
                        desk(server, context, round).clipboard() != armedClipboard, CLICK_TIMEOUT_TICKS)
                .server(tag + "CHECK the overwritten clipboard", (server, context) -> {
                    ListDeskBlockEntity desk = desk(server, context, round);
                    requireWritten(desk.clipboard(), desk.list().lines(), "the overwritten clipboard");
                    census(server, context, round, "overwriting moved no item");
                    pass(round, "the second click on the armed Write writes");
                })
                .until(tag + "the screen says written", context -> statusIs(screen(context),
                        WareworksLang.LIST_DESK_MESSAGE_WRITTEN, number(5), number(1))
                        && screen(context).armed().isEmpty(), CLICK_TIMEOUT_TICKS);
    }

    /** A first click on {@code button}, which arms it; the slot's stack remembered on the server. */
    private void arm(VisualScript script, Round round, ListDeskButton button, String what) {
        String tag = round.tag();
        script.server(tag + "remember the clipboard before " + what, (server, context) -> {
                    ListDeskBlockEntity desk = desk(server, context, round);
                    armedClipboard = desk.clipboard();
                    armedRevision = desk.revision();
                })
                .client(tag + "click " + what, context -> {
                    ListDeskScreen screen = screen(context);
                    requireEmptyCursor(screen);
                    click(context, ScreenInput.listDeskButton(screen, button));
                    if (!screen.armed().filter(button::equals).isPresent())
                        throw new VisualTestException("the first click on " + button + " did not arm it: "
                                + screen.armed());
                });
    }

    /** After an arming click nothing may have changed on the server: same clipboard stack, same list. */
    private void requireArmedChangedNothing(VisualScript script, Round round, String what) {
        script.server(round.tag() + "CHECK " + what + " changed nothing", (server, context) -> {
            ListDeskBlockEntity desk = desk(server, context, round);
            if (desk.clipboard() != armedClipboard || desk.revision() != armedRevision)
                throw new VisualTestException(what + " changed the clipboard or the list");
            census(server, context, round, what + " moved no item");
            pass(round, what + " changed neither the clipboard nor the list");
        });
    }

    /** Swaps the desk slot's clipboard with the round's second clipboard in the player's inventory (server). */
    private void swapOnServer(MinecraftServer server, VisualContext context, Round round) {
        ListDeskBlockEntity desk = desk(server, context, round);
        ServerPlayer player = context.serverPlayer(server);
        ItemStack inSlot = desk.clipboard();
        ItemStack inInventory = player.getInventory().getItem(round.clipSecond());
        if (inSlot.isEmpty() || inInventory.isEmpty())
            throw new VisualTestException("nothing to swap: slot " + inSlot + ", inventory " + inInventory);
        desk.clipboardSlot().setStackInSlot(ListDeskBlockEntity.CLIPBOARD_SLOT, inInventory.copy());
        player.getInventory().setItem(round.clipSecond(), inSlot.copy());
        player.containerMenu.broadcastChanges();
    }

    // --- 6: Create's own Clipboard screen -----------------------------------------------------------------------------

    private void createScreen(VisualScript script, Round round) {
        String tag = round.tag();
        clickMenuSlot(script, round, "take the written clipboard out of the desk", screen -> ScreenInput.menuSlot(
                screen, 0), context -> !screen(context).getMenu().getCarried().isEmpty());
        clickMenuSlot(script, round, "put it into its hotbar slot", screen -> ScreenInput.hotbarSlot(screen,
                round.clipFirst()), context -> screen(context).getMenu().getCarried().isEmpty());
        closeScreen(script, tag);
        selectHotbar(script, tag, round.clipFirst(), "the written clipboard",
                stack -> !ClipboardList.read(stack).isEmpty());
        script.server(tag + "remember the written clipboard's content", (server, context) -> {
                    ItemStack held = context.serverPlayer(server).getInventory().getItem(round.clipFirst());
                    beforeCreateScreen = held.getOrDefault(AllDataComponents.CLIPBOARD_CONTENT, ClipboardContent.EMPTY);
                    if (beforeCreateScreen.type() != ClipboardType.WRITTEN || !beforeCreateScreen.readOnly())
                        throw new VisualTestException("the written clipboard is " + beforeCreateScreen.type()
                                + ", read-only " + beforeCreateScreen.readOnly());
                })
                .camera(SKY);
        lift(script, tag);
        ArmVisualScenario.untilOrFail(script, tag + "the crosshair hits nothing", context ->
                context.minecraft().hitResult == null || context.minecraft().hitResult.getType()
                        == HitResult.Type.MISS, CLICK_TIMEOUT_TICKS, context -> "the crosshair hits "
                                + ArmVisualScenario.describeHit(context));
        script.serverUntil(tag + "the server has the player's answer to every teleport",
                (server, context) -> RealClicks.teleportConfirmed(context.serverPlayer(server)), SCREEN_TIMEOUT_TICKS);
        script.client(tag + "press the use key in the air", context -> KeyMapping.click(context.minecraft().options
                        .keyUse.getKey()))
                .until(tag + "Create's Clipboard screen is open", context -> context.minecraft().screen
                        instanceof ClipboardScreen, SCREEN_TIMEOUT_TICKS)
                .serverUntil(tag + "the server marks the clipboard as being edited", (server, context) -> context
                        .serverPlayer(server).getInventory().getItem(round.clipFirst()).getOrDefault(
                                AllDataComponents.CLIPBOARD_CONTENT, ClipboardContent.EMPTY).type()
                        == ClipboardType.EDITING, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .shot("listdesk-create-clipboard")
                .client(tag + "close Create's screen with Escape", context -> ScreenInput.key(context.minecraft(),
                        GLFW.GLFW_KEY_ESCAPE))
                .until(tag + "Create's screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS)
                .serverUntil(tag + "the server has Create's edit packet", (server, context) -> context
                        .serverPlayer(server).getInventory().getItem(round.clipFirst()).getOrDefault(
                                AllDataComponents.CLIPBOARD_CONTENT, ClipboardContent.EMPTY).type()
                        == ClipboardType.WRITTEN, SCREEN_TIMEOUT_TICKS)
                .server(tag + "CHECK Create's screen keeps the list", (server, context) -> {
                    ItemStack held = context.serverPlayer(server).getInventory().getItem(round.clipFirst());
                    ClipboardContent after = held.get(AllDataComponents.CLIPBOARD_CONTENT);
                    requireSameEntries(beforeCreateScreen, after);
                    requireWritten(held, filledLines(), "the clipboard Create's screen sent back");
                    census(server, context, round, "Create's screen moved no item");
                    pass(round, "Create's screen keeps the list: keys, amounts, order, icons, texts and read-only "
                            + "survive an open and close (" + clipboardLines(held) + ")");
                });
        openDesk(script, round);
    }

    /** Every entry of {@code after} equals the one of {@code before}: text, tick, icon, amount; read-only kept. */
    private static void requireSameEntries(ClipboardContent before, ClipboardContent after) {
        if (after == null)
            throw new VisualTestException("Create's screen took the clipboard's content away");
        if (!after.readOnly())
            throw new VisualTestException("Create's screen made the clipboard editable");
        List<List<ClipboardEntry>> a = before.pages();
        List<List<ClipboardEntry>> b = after.pages();
        if (a.size() != b.size())
            throw new VisualTestException("Create's screen left " + b.size() + " pages of " + a.size());
        for (int page = 0; page < a.size(); page++) {
            if (a.get(page).size() != b.get(page).size())
                throw new VisualTestException("page " + page + " has " + b.get(page).size() + " entries, before "
                        + a.get(page).size());
            for (int i = 0; i < a.get(page).size(); i++) {
                ClipboardEntry x = a.get(page).get(i);
                ClipboardEntry y = b.get(page).get(i);
                if (x.checked != y.checked || x.itemAmount != y.itemAmount || !ItemStack.matches(x.icon, y.icon)
                        || !x.text.getString().equals(y.text.getString()))
                    throw new VisualTestException("entry " + page + "/" + i + " changed from '" + x.text.getString()
                            + "' x" + x.itemAmount + " to '" + y.text.getString() + "' x" + y.itemAmount);
            }
        }
    }

    // --- 7: a Schematicannon checklist ------------------------------------------------------------------------------

    private void loadChecklist(VisualScript script, Round round) {
        String tag = round.tag();
        if (round.german()) {
            clickMenuSlot(script, round, "take the written clipboard out of the desk", screen -> ScreenInput.menuSlot(
                    screen, 0), context -> !screen(context).getMenu().getCarried().isEmpty());
            clickMenuSlot(script, round, "put it into its hotbar slot", screen -> ScreenInput.hotbarSlot(screen,
                    round.clipFirst()), context -> screen(context).getMenu().getCarried().isEmpty());
        }
        script.server(tag + "write a Schematicannon checklist onto the second clipboard", (server, context) ->
                writeChecklist(server, context, round))
                .until(tag + "the screen shows the written checklist in the inventory", context -> !ClipboardList.read(
                        inventorySlot(screen(context), round.clipSecond()).getItem()).isEmpty(), CLICK_TIMEOUT_TICKS);
        clickMenuSlot(script, round, "pick the checklist up", screen -> ScreenInput.hotbarSlot(screen,
                round.clipSecond()), context -> !screen(context).getMenu().getCarried().isEmpty());
        clickMenuSlot(script, round, "put the checklist into the desk", screen -> ScreenInput.menuSlot(screen, 0),
                context -> screen(context).getMenu().getCarried().isEmpty());
        script.serverUntil(tag + "the desk holds the checklist", (server, context) -> !desk(server, context, round)
                .clipboard().isEmpty(), CLICK_TIMEOUT_TICKS);
        arm(script, round, ListDeskButton.LOAD, "Load into the filled list");
        script.client(tag + "CHECK Load asks first", context -> pass(round, "Load into a list that is not empty arms "
                        + "('" + WareworksLang.translateDirect(WareworksLang.LIST_DESK_LOAD_CONFIRM).getString() + "')"))
                .waitTicks(QUIET_TICKS);
        requireArmedChangedNothing(script, round, "the armed Load");
        script.waitTicks(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS)
                .client(tag + "confirm Load with the second click", context -> click(context,
                        ScreenInput.listDeskButton(screen(context), ListDeskButton.LOAD)));
        awaitLinesBy(script, round, "the checklist's missing amounts are loaded", () -> checklistLines);
        script.until(tag + "the screen says loaded partly", context -> statusIs(screen(context),
                        WareworksLang.LIST_DESK_MESSAGE_LOADED_PARTLY, number(CHECKLIST_OPEN.size())),
                        CLICK_TIMEOUT_TICKS)
                .client(tag + "CHECK the loaded status", context -> {
                    ListDeskScreen screen = screen(context);
                    List<String> lines = strings(ScreenInput.listDeskStatusLines(screen));
                    String skipped = WareworksLang.translateDirect(WareworksLang.LIST_DESK_MESSAGE_SKIPPED_DONE,
                            number(CHECKLIST_DONE.size())).getString();
                    if (lines.size() != 2 || !lines.get(1).equals(skipped))
                        throw new VisualTestException("the status lines are " + lines + ", expected '" + skipped
                                + "' second");
                    requireColor(screen, COLOR_WARNING);
                    pass(round, "a checklist loads " + CHECKLIST_OPEN.size() + " lines with the missing amounts; the "
                            + "gold status names the skipped lines: " + lines);
                })
                .server(tag + "CHECK the loaded list on the server", (server, context) -> {
                    ListDeskBlockEntity desk = desk(server, context, round);
                    requireLines(desk.list().lines(), checklistLines, "the loaded list");
                    if (ClipboardList.read(desk.clipboard()).stream().noneMatch(ListEntry::orderable))
                        throw new VisualTestException("the load changed the checklist");
                    census(server, context, round, "loading moved no item");
                });
        parkAndShoot(script, round, "listdesk-loaded" + round.suffix());

        // Keep editing: one more item.
        cursorOntoBy(script, round, SLOT_PEARL, PEARL, "the ender pearls", ScreenInput::listDeskAddCell,
                "the \"+\" cell", () -> {
                    List<DeskLine<ItemKey>> more = new ArrayList<>(checklistLines);
                    more.add(line(PEARL, 1));
                    return more;
                });
        // Clear: the first click arms and changes nothing, the second empties the list.
        arm(script, round, ListDeskButton.CLEAR, "Clear");
        script.waitTicks(QUIET_TICKS);
        requireArmedChangedNothing(script, round, "the armed Clear");
        script.waitTicks(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS)
                .client(tag + "confirm Clear with the second click", context -> click(context,
                        ScreenInput.listDeskButton(screen(context), ListDeskButton.CLEAR)));
        awaitLines(script, round, "the list is empty", List.of());
        script.until(tag + "the screen says cleared", context -> statusIs(screen(context),
                        WareworksLang.LIST_DESK_MESSAGE_CLEARED), CLICK_TIMEOUT_TICKS)
                .server(tag + "CHECK clear needs a second click", (server, context) -> {
                    if (!desk(server, context, round).list().isEmpty())
                        throw new VisualTestException("the confirmed Clear left " + desk(server, context, round)
                                .list().lines());
                    census(server, context, round, "clearing moved no item");
                    pass(round, "clear needs a second click: the first armed it and kept the 10 lines, the second "
                            + "emptied the list");
                });
        // Load into the empty desk: one click.
        script.waitTicks(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS)
                .client(tag + "press Load on the empty desk", context -> {
                    ListDeskScreen screen = screen(context);
                    click(context, ScreenInput.listDeskButton(screen, ListDeskButton.LOAD));
                    if (screen.armed().isPresent())
                        throw new VisualTestException("Load into an empty desk armed " + screen.armed());
                });
        awaitLinesBy(script, round, "the checklist is loaded back", () -> checklistLines);
        script.server(tag + "CHECK the one-click Load", (server, context) -> {
            requireLines(desk(server, context, round).list().lines(), checklistLines, "the loaded list");
            census(server, context, round, "the second load moved no item");
            pass(round, "Load into an empty desk loads with one click");
        });
    }

    /** The checklist of the GameTest onto the round's second clipboard in the player's inventory (server). */
    private void writeChecklist(MinecraftServer server, VisualContext context, Round round) {
        MaterialChecklist checklist = new MaterialChecklist();
        checklist.blocksNotLoaded = true;
        for (int i = 0; i < CHECKLIST_OPEN.size(); i++)
            checklist.required.put(CHECKLIST_OPEN.get(i), 10 + i);
        for (int i = 0; i < CHECKLIST_DONE.size(); i++) {
            checklist.required.put(CHECKLIST_DONE.get(i), 3 + i);
            checklist.gathered.put(CHECKLIST_DONE.get(i), 3 + i);
        }
        checklist.gathered.put(Items.GLASS, CHECKLIST_GLASS_GATHERED);
        ItemStack written = checklist.createWrittenClipboard();
        ClipboardContent content = written.get(AllDataComponents.CLIPBOARD_CONTENT);
        ServerPlayer player = context.serverPlayer(server);
        ItemStack clipboard = player.getInventory().getItem(round.clipSecond());
        if (!AllBlocks.CLIPBOARD.isIn(clipboard) || !ClipboardList.read(clipboard).isEmpty() || content == null)
            throw new VisualTestException("the second clipboard is " + clipboard);
        clipboard.set(AllDataComponents.CLIPBOARD_CONTENT, content);
        player.containerMenu.broadcastChanges();
        // The lines a load takes: every open entry with its icon, in the clipboard's order; the missing amounts.
        Map<ItemKey, Integer> missing = new LinkedHashMap<>();
        for (Item item : CHECKLIST_OPEN)
            missing.put(ItemKey.of(item), checklist.required.getInt(item) - checklist.gathered.getInt(item));
        List<DeskLine<ItemKey>> lines = new ArrayList<>();
        for (ListEntry<ItemKey> entry : ClipboardList.read(clipboard))
            if (entry.orderable() && entry.amount() > 0)
                lines.add(new DeskLine<>(entry.key().orElseThrow(), entry.amount()));
        Map<ItemKey, Integer> read = new HashMap<>();
        lines.forEach(line -> read.put(line.key(), line.amount()));
        if (!read.equals(missing) || lines.size() != CHECKLIST_OPEN.size())
            throw new VisualTestException("the checklist's open lines are " + lines + ", expected the missing " + missing);
        checklistLines = List.copyOf(lines);
        LOGGER.info(PREFIX + "listdesk: the checklist's open lines {}", lines);
    }

    // --- 9: the floor -------------------------------------------------------------------------------------------------

    private void floor(VisualScript script, Round round) {
        String tag = round.tag();
        script.client(tag + "select the first entry with an empty hand", context -> {
                    ListDeskScreen screen = screen(context);
                    requireEmptyCursor(screen);
                    click(context, ScreenInput.listDeskCell(screen, 0));
                })
                .until(tag + "the first entry is selected", context -> screen(context).selected() == 0,
                        CLICK_TIMEOUT_TICKS)
                .client(tag + "CHECK the wheel over the page numbers keeps a list of two rows", context -> {
                    ListDeskScreen screen = screen(context);
                    ScreenInput.scroll(context.minecraft(), ScreenInput.listDeskScrollZone(screen), -1.0);
                    if (screen.scroll() != 0)
                        throw new VisualTestException("a list of two rows scrolled to " + screen.scroll());
                    pass(round, "the wheel over the page numbers leaves a list that fits at row 0");
                })
                .client(tag + "remember the window and the GUI scale", context -> {
                    Window window = context.minecraft().getWindow();
                    windowWidth = window.getScreenWidth();
                    windowHeight = window.getScreenHeight();
                    guiWidth = window.getGuiScaledWidth();
                    guiHeight = window.getGuiScaledHeight();
                    guiScaleOption = context.minecraft().options.guiScale().get();
                })
                .client(tag + "make the window " + FLOOR_WIDTH + "x" + FLOOR_HEIGHT,
                        context -> context.minecraft().getWindow().setWindowed(FLOOR_WIDTH, FLOOR_HEIGHT));
        ArmVisualScenario.untilOrFail(script, tag + "the framebuffer is " + FLOOR_WIDTH + "x" + FLOOR_HEIGHT,
                context -> TooltipsVisualScenario.synced(context) && TooltipsVisualScenario.framebufferIs(
                        context.minecraft().getWindow(), FLOOR_WIDTH, FLOOR_HEIGHT),
                RESIZE_TIMEOUT_TICKS, context -> describeWindow(context.minecraft().getWindow()));
        script.client(tag + "GUI scale " + FLOOR_GUI_SCALE, context -> {
            Minecraft minecraft = context.minecraft();
            minecraft.options.guiScale().set(FLOOR_GUI_SCALE);
            minecraft.resizeDisplay();
        }).waitTicks(SETTLE_TICKS).client(tag + "CHECK the desk fits the floor", context -> {
            Window window = context.minecraft().getWindow();
            if (window.getGuiScaledWidth() != FLOOR_GUI_WIDTH || window.getGuiScaledHeight() != FLOOR_GUI_HEIGHT)
                throw new VisualTestException("the floor is " + describeWindow(window));
            ListDeskScreen screen = screen(context);
            int left = screen.getGuiLeft();
            int top = screen.getGuiTop();
            int height = screen.getMenu().layout().height();
            if (left < 0 || top < 0 || left + ListDeskMenuLayout.WIDTH > FLOOR_GUI_WIDTH
                    || top + height > FLOOR_GUI_HEIGHT)
                throw new VisualTestException("at the floor the window is " + ListDeskMenuLayout.WIDTH + "x" + height
                        + " at (" + left + ", " + top + ")");
            // Every target still answers where it is drawn.
            ScreenInput.listDeskCell(screen, 0);
            ScreenInput.listDeskAddCell(screen);
            for (ListDeskButton button : ListDeskButton.values())
                ScreenInput.listDeskButton(screen, button);
            ScreenInput.listDeskAmountField(screen);
            ScreenInput.listDeskScrollZone(screen);
            ScreenInput.menuSlot(screen, 0);
            ScreenInput.hotbarSlot(screen, SLOT_IRON);
            pass(round, "at the floor (320 x 240) the window is " + ListDeskMenuLayout.WIDTH + "x" + height + " at ("
                    + left + ", " + top + ") and every target answers where it is drawn");
        });
        parkAndShoot(script, round, "listdesk-floor" + round.suffix());
        script.client(tag + "put the window back",
                context -> context.minecraft().getWindow().setWindowed(windowWidth, windowHeight));
        ArmVisualScenario.untilOrFail(script, tag + "the window is back",
                context -> TooltipsVisualScenario.synced(context)
                        && context.minecraft().getWindow().getScreenWidth() == windowWidth
                        && context.minecraft().getWindow().getScreenHeight() == windowHeight,
                RESIZE_TIMEOUT_TICKS, context -> describeWindow(context.minecraft().getWindow()));
        script.client(tag + "put the GUI scale back", context -> {
            context.minecraft().options.guiScale().set(guiScaleOption);
            context.minecraft().resizeDisplay();
        });
        ArmVisualScenario.untilOrFail(script, tag + "the GUI is as large as before",
                context -> context.minecraft().getWindow().getGuiScaledWidth() == guiWidth
                        && context.minecraft().getWindow().getGuiScaledHeight() == guiHeight
                        && screen(context).width == guiWidth,
                RESIZE_TIMEOUT_TICKS, context -> describeWindow(context.minecraft().getWindow()));
    }

    // --- 8: the optimizer and the terminal ----------------------------------------------------------------------------

    /**
     * The written clipboard on the cursor onto the optimizer's list cell: its rows are the desk's distinct keys. This
     * runs before the terminal, because the terminal ticks off every line it delivers and the optimizer reads only the
     * lines not ticked off.
     */
    private void optimizer(VisualScript script, Round round) {
        String tag = round.tag();
        lift(script, tag);
        script.camera(AT_STATIONS);
        RealClicks.fly(script, "listdesk");
        script.server(tag + "open the optimizer's screen", (server, context) -> {
                    if (!optimizer(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the optimizer screen could not be opened");
                })
                .until(tag + "the optimizer shows its rows", context -> context.minecraft().screen
                        instanceof WarehouseOptimizerScreen screen && screen.state().linked()
                        && screen.state().rows().size() == screen.getMenu().rowCount(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .client(tag + "pick the written clipboard up", context -> click(context, ScreenInput.hotbarSlot(
                        optimizerScreen(context), round.clipFirst())))
                .until(tag + "the clipboard is on the cursor", context -> !optimizerScreen(context).getMenu()
                        .getCarried().isEmpty(), CLICK_TIMEOUT_TICKS)
                .client(tag + "click it onto the optimizer's list cell", context -> click(context,
                        ScreenInput.optimizerListCell(optimizerScreen(context))))
                .until(tag + "the optimizer reports the added rows", context -> optimizerScreen(context).state()
                        .message() == OptimizerScreenState.Message.ADDED, CLICK_TIMEOUT_TICKS)
                .waitTicks(SLOT_CLICK_GAP_TICKS)
                .client(tag + "put the clipboard back", context -> click(context, ScreenInput.hotbarSlot(
                        optimizerScreen(context), round.clipFirst())))
                .until(tag + "the cursor is empty again", context -> optimizerScreen(context).getMenu().getCarried()
                        .isEmpty(), CLICK_TIMEOUT_TICKS)
                .client(tag + "CHECK the optimizer's rows are the desk's keys", context -> {
                    OptimizerScreenState state = optimizerScreen(context).state();
                    List<ItemKey> wanted = filledLines().stream().map(DeskLine::key).toList();
                    List<ItemKey> rows = new ArrayList<>();
                    for (OptimizerScreenState.RowView row : state.rows())
                        row.key().ifPresent(rows::add);
                    if (!rows.equals(wanted) || state.first() != wanted.size())
                        throw new VisualTestException("the optimizer lists " + rows + " (added " + state.first()
                                + "), expected " + wanted);
                    pass(round, "the written clipboard on the optimizer's list cell lists the desk's " + wanted.size()
                            + " distinct keys, book and pickaxe exact");
                })
                .server(tag + "census at the optimizer", (server, context) -> census(server, context, round,
                        "the optimizer's import moved no item"))
                .client(tag + "park the mouse on the optimizer's title", context -> ScreenInput.hover(
                        context.minecraft(), new ScreenInput.Point(optimizerScreen(context).getGuiLeft() + 12,
                                optimizerScreen(context).getGuiTop() + 4)))
                .waitTicks(SETTLE_TICKS)
                .shot("listdesk-optimizer");
        closeScreen(script, tag);
    }

    /** The written clipboard into the terminal's list slot, Fetch: every line in stock, the crane delivers them all. */
    private void terminal(VisualScript script, Round round) {
        String tag = round.tag();
        script.server(tag + "open the terminal's screen", (server, context) -> {
                    if (!terminal(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the terminal screen could not be opened");
                })
                .until(tag + "the terminal is open", context -> context.minecraft().screen
                        instanceof WarehouseTerminalScreen, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .client(tag + "pick the written clipboard up", context -> click(context, ScreenInput.hotbarSlot(
                        TerminalOrder.terminalScreen(context), round.clipFirst())))
                .until(tag + "the clipboard is on the cursor", context -> !TerminalOrder.terminalScreen(context)
                        .getMenu().getCarried().isEmpty(), CLICK_TIMEOUT_TICKS)
                .client(tag + "put it into the terminal's list slot", context -> {
                    WarehouseTerminalScreen screen = TerminalOrder.terminalScreen(context);
                    click(context, ScreenInput.menuSlot(screen, screen.getMenu().listSlotIndex()));
                })
                .serverUntil(tag + "the list slot holds the clipboard", (server, context) -> !terminal(
                        server.overworld(), context.origin()).listClipboard().isEmpty(), CLICK_TIMEOUT_TICKS)
                .server(tag + "census with the clipboard in the list slot", (server, context) -> census(server,
                        context, round, "the clipboard moved into the terminal's list slot"))
                .waitTicks(SETTLE_TICKS)
                .client(tag + "press the terminal's list button", context -> click(context,
                        ScreenInput.terminalListButton(TerminalOrder.terminalScreen(context))))
                .until(tag + "the terminal answers", context -> TerminalOrder.terminalScreen(context).feedbackLine()
                        .isPresent() || TerminalOrder.terminalScreen(context).listConfirmation() != null,
                        CLICK_TIMEOUT_TICKS)
                .client(tag + "CHECK the list started without a question", context -> {
                    WarehouseTerminalScreen screen = TerminalOrder.terminalScreen(context);
                    String started = WareworksLang.translateDirect(TerminalListResult.STARTED.langKey()).getString();
                    String shown = screen.feedbackLine().map(Component::getString).orElse("");
                    if (screen.listConfirmation() != null || !shown.equals(started))
                        throw new VisualTestException("the list button answered '" + shown + "' (question "
                                + screen.listConfirmation() + "), expected '" + started + "'");
                    pass(round, "the written clipboard at the terminal: " + TerminalListResult.STARTED
                            + ", every line in stock");
                })
                .serverUntil(tag + "the crane delivered every line into the buffer", (server, context) -> {
                    ServerLevel level = server.overworld();
                    WarehouseTerminalBlockEntity terminal = terminal(level, context.origin());
                    return !terminal.hasOpenListOrder() && craneIdle(crane(level, context.origin()))
                            && buffered(terminal).equals(wantedInBuffer());
                }, DELIVERY_TIMEOUT_TICKS)
                .server(tag + "CHECK the delivery", (server, context) -> {
                    ServerLevel level = server.overworld();
                    WarehouseTerminalBlockEntity terminal = terminal(level, context.origin());
                    Map<ItemKey, Long> buffer = buffered(terminal);
                    if (!buffer.equals(wantedInBuffer()))
                        throw new VisualTestException("the buffer holds " + buffer + ", expected " + wantedInBuffer());
                    IItemHandler stock = level.getCapability(Capabilities.ItemHandler.BLOCK, chestOf(context.origin(),
                            STOCK), null);
                    for (int slot = 0; stock != null && slot < stock.getSlots(); slot++)
                        if (!stock.getStackInSlot(slot).isEmpty())
                            throw new VisualTestException("the rack still holds " + stock.getStackInSlot(slot));
                    census(server, context, round, "the delivery moved exactly the five lines from the rack into the "
                            + "buffer");
                    pass(round, "the crane delivered exactly iron 64, the ender pearl, the torch, the book and the "
                            + "pickaxe into the buffer, and the rack is empty");
                })
                .client(tag + "park the mouse on the terminal's corner", context -> ScreenInput.hover(
                        context.minecraft(), new ScreenInput.Point(TerminalOrder.terminalScreen(context).getGuiLeft()
                                + 4, TerminalOrder.terminalScreen(context).getGuiTop() + 4)))
                .waitTicks(SETTLE_TICKS)
                .shot("listdesk-terminal")
                .client(tag + "take the ticked clipboard out of the list slot", context -> {
                    WarehouseTerminalScreen screen = TerminalOrder.terminalScreen(context);
                    click(context, ScreenInput.menuSlot(screen, screen.getMenu().listSlotIndex()));
                })
                .until(tag + "the clipboard is on the cursor", context -> !TerminalOrder.terminalScreen(context)
                        .getMenu().getCarried().isEmpty(), CLICK_TIMEOUT_TICKS)
                .waitTicks(SLOT_CLICK_GAP_TICKS)
                .client(tag + "put it into its hotbar slot", context -> click(context, ScreenInput.hotbarSlot(
                        TerminalOrder.terminalScreen(context), round.clipFirst())))
                .until(tag + "the cursor is empty again", context -> TerminalOrder.terminalScreen(context).getMenu()
                        .getCarried().isEmpty(), CLICK_TIMEOUT_TICKS)
                .server(tag + "census after the terminal", (server, context) -> census(server, context, round,
                        "the ticked clipboard back in the inventory"));
        closeScreen(script, tag);
    }

    private Map<ItemKey, Long> wantedInBuffer() {
        Map<ItemKey, Long> wanted = new HashMap<>();
        for (DeskLine<ItemKey> line : filledLines())
            wanted.put(line.key(), (long) line.amount());
        return wanted;
    }

    private static Map<ItemKey, Long> buffered(WarehouseTerminalBlockEntity terminal) {
        Map<ItemKey, Long> buffer = new HashMap<>();
        for (ItemKey key : terminal.bufferedItems().keys())
            if (terminal.bufferedItems().count(key) > 0)
                buffer.put(key, terminal.bufferedItems().count(key));
        return buffer;
    }

    // --- the second pass ----------------------------------------------------------------------------------------------

    /** The English desk again: the clipboard the terminal ticked off loads back as the filled list. */
    private void reloadTheTickedList(VisualScript script) {
        Round round = ROUND_EN;
        String tag = "listdesk-nofw: ";
        openDesk(script, round);
        script.server(tag + "CHECK the terminal ticked the clipboard off", (server, context) -> {
            ItemStack clipboard = context.serverPlayer(server).getInventory().getItem(round.clipFirst());
            List<ListEntry<ItemKey>> entries = ClipboardList.read(clipboard).stream()
                    .filter(entry -> entry.key().isPresent()).toList();
            if (entries.size() != filledLines().size() || entries.stream().anyMatch(entry -> !entry.checked()))
                throw new VisualTestException("the terminal's clipboard reads " + entries);
            pass(round, "every line of the clipboard the terminal served is ticked off");
        });
        clickMenuSlot(script, round, "take the checklist out of the desk", screen -> ScreenInput.menuSlot(screen, 0),
                context -> !screen(context).getMenu().getCarried().isEmpty());
        clickMenuSlot(script, round, "swap it for the ticked clipboard", screen -> ScreenInput.hotbarSlot(screen,
                round.clipFirst()), context -> ClipboardList.read(screen(context).getMenu().getCarried()).stream()
                        .anyMatch(ListEntry::checked));
        clickMenuSlot(script, round, "put the ticked clipboard into the desk", screen -> ScreenInput.menuSlot(screen,
                0), context -> screen(context).getMenu().getCarried().isEmpty());
        arm(script, round, ListDeskButton.LOAD, "Load the ticked clipboard");
        script.waitTicks(ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS)
                .client(tag + "confirm Load", context -> click(context, ScreenInput.listDeskButton(screen(context),
                        ListDeskButton.LOAD)));
        awaitLinesBy(script, round, "the ticked lines are loaded", this::filledLines);
        script.server(tag + "CHECK ticked lines come back unticked", (server, context) -> {
            requireLines(desk(server, context, round).list().lines(), filledLines(), "the loaded list");
            census(server, context, round, "the second pass moved no item");
            pass(round, "the ticked lines of the terminal's clipboard come back as the filled list");
        });
        parkAndShoot(script, round, "listdesk-filled");
        closeScreen(script, tag);
    }

    // --- steps shared by the rounds -----------------------------------------------------------------------------------

    /** Opens {@code round}'s desk with a real click on its top and waits for the first push. */
    private void openDesk(VisualScript script, Round round) {
        String tag = round.tag();
        lift(script, tag);
        RealClicks.rightClick(script, "listdesk" + round.suffix(), RealClicks.click("the desk", round.desk(),
                Direction.UP, new Vec3(0.0, 1.0, 1.8)));
        script.until(tag + "the desk's screen is open", context -> context.minecraft().screen
                        instanceof ListDeskScreen, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .server(tag + "CHECK the desk opened for the player", (server, context) -> {
                    census(server, context, round, "opening the desk moved no item");
                    pass(round, "the desk opened with a real click");
                });
    }

    /** The round's first clipboard from the inventory into the desk's slot, by two real slot clicks. */
    private void clipboardIntoDesk(VisualScript script, Round round, int inventorySlot) {
        clickMenuSlot(script, round, "pick the clipboard up", screen -> ScreenInput.hotbarSlot(screen, inventorySlot),
                context -> !screen(context).getMenu().getCarried().isEmpty());
        clickMenuSlot(script, round, "put the clipboard into the desk's slot", screen -> ScreenInput.menuSlot(screen,
                0), context -> screen(context).getMenu().getCarried().isEmpty());
        script.serverUntil(round.tag() + "the desk holds the clipboard", (server, context) -> AllBlocks.CLIPBOARD.isIn(
                        desk(server, context, round).clipboard()), CLICK_TIMEOUT_TICKS)
                .server(round.tag() + "CHECK the clipboard lies in the desk", (server, context) -> {
                    census(server, context, round, "the clipboard moved into the desk's slot");
                    pass(round, "the clipboard went into the desk's slot by two real slot clicks");
                });
    }

    /**
     * The stack in inventory slot {@code slot} on the cursor, clicked onto {@code target}, the cursor checked to hold the
     * same stack, then put back; waits until the screen shows {@code wanted} (when given).
     */
    private void cursorOnto(VisualScript script, Round round, int slot, ItemKey key, String what,
            Function<ListDeskScreen, ScreenInput.Point> target, String targetName, List<DeskLine<ItemKey>> wanted) {
        cursorOntoBy(script, round, slot, key, what, target, targetName, wanted == null ? null : () -> wanted);
    }

    private void cursorOntoBy(VisualScript script, Round round, int slot, ItemKey key, String what,
            Function<ListDeskScreen, ScreenInput.Point> target, String targetName,
            java.util.function.Supplier<List<DeskLine<ItemKey>>> wanted) {
        String tag = round.tag();
        int[] count = {0};
        pickUp(script, round, slot, what);
        script.client(tag + "click " + what + " onto " + targetName, context -> {
            ListDeskScreen screen = screen(context);
            ItemStack carried = screen.getMenu().getCarried();
            if (key != null && !ItemKey.of(carried).equals(key))
                throw new VisualTestException("the cursor holds " + carried + ", not " + key);
            count[0] = carried.getCount();
            click(context, target.apply(screen));
        });
        if (wanted != null)
            awaitLinesBy(script, round, what + " is listed", wanted);
        else
            script.waitTicks(QUIET_TICKS);
        script.client(tag + "CHECK " + what + " stayed on the cursor", context -> {
            ItemStack carried = screen(context).getMenu().getCarried();
            if (carried.getCount() != count[0] || (key != null && !ItemKey.of(carried).equals(key)))
                throw new VisualTestException("the ghost click changed the cursor to " + carried);
        });
        putBack(script, round, slot, what);
        script.server(tag + "census after " + what, (server, context) -> census(server, context, round,
                "a ghost of " + what + " moved no item"));
    }

    private void pickUp(VisualScript script, Round round, int slot, String what) {
        clickMenuSlot(script, round, "pick " + what + " up onto the cursor", screen -> ScreenInput.hotbarSlot(screen,
                slot), context -> !screen(context).getMenu().getCarried().isEmpty());
    }

    private void putBack(VisualScript script, Round round, int slot, String what) {
        clickMenuSlot(script, round, "put " + what + " back", screen -> ScreenInput.hotbarSlot(screen, slot),
                context -> screen(context).getMenu().getCarried().isEmpty());
    }

    /** A real click on a menu slot of the desk's screen, a pause against the double click, and a wait. */
    private void clickMenuSlot(VisualScript script, Round round, String what,
            Function<ListDeskScreen, ScreenInput.Point> point, Predicate<VisualContext> done) {
        script.waitTicks(SLOT_CLICK_GAP_TICKS)
                .client(round.tag() + what, context -> click(context, point.apply(screen(context))))
                .until(round.tag() + what + ": done", done, CLICK_TIMEOUT_TICKS);
    }

    /** A click on the amount field; {@code editing} says whether the field is being typed into already. */
    private void clickField(VisualScript script, Round round, String what, boolean editing) {
        String tag = round.tag();
        if (!editing)
            script.client(tag + what, context -> {
                        ListDeskScreen screen = screen(context);
                        requireEmptyCursor(screen);
                        click(context, ScreenInput.listDeskCell(screen, 0));
                    })
                    .until(tag + "the iron is selected", context -> screen(context).selected() == 0,
                            CLICK_TIMEOUT_TICKS);
        script.client(tag + "click the amount field (" + what + ")", context -> click(context,
                        ScreenInput.listDeskAmountField(screen(context))))
                .waitTicks(1);
    }

    /** Typed text through the screen's {@code charTyped}, one character at a time, as GLFW's char callback does. */
    private static void type(VisualScript script, Round round, String text) {
        script.client(round.tag() + "type '" + text + "'", context -> {
            ListDeskScreen screen = screen(context);
            for (char c : text.toCharArray())
                screen.charTyped(c, 0);
        });
    }

    private static void key(VisualScript script, Round round, int key, String name) {
        script.client(round.tag() + "press " + name, context -> ScreenInput.key(context.minecraft(), key))
                .waitTicks(1);
    }

    private static void closeScreen(VisualScript script, String tag) {
        script.client(tag + "close the screen with Escape", context -> {
                    Screen open = context.minecraft().screen;
                    if (open instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> menu
                            && !menu.getMenu().getCarried().isEmpty())
                        throw new VisualTestException("the cursor carries " + menu.getMenu().getCarried());
                    ScreenInput.key(context.minecraft(), GLFW.GLFW_KEY_ESCAPE);
                })
                .until(tag + "the screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS);
    }

    /** Selects a hotbar slot with its hotbar key and waits until the client holds what it should. */
    private static void selectHotbar(VisualScript script, String tag, int slot, String what,
            Predicate<ItemStack> expected) {
        script.client(tag + "press hotbar key " + (slot + 1) + " for " + what,
                context -> KeyMapping.click(context.minecraft().options.keyHotbarSlots[slot].getKey()));
        ArmVisualScenario.untilOrFail(script, tag + "the player holds " + what, context -> {
            LocalPlayer player = context.minecraft().player;
            return player != null && player.getInventory().selected == slot && expected.test(player.getMainHandItem());
        }, CLICK_TIMEOUT_TICKS, context -> "the player holds " + context.minecraft().player.getMainHandItem()
                + " in slot " + context.minecraft().player.getInventory().selected);
        script.waitTicks(SETTLE_TICKS);
    }

    /** Puts the cursor on the window's title, where nothing draws a tooltip or a hover, then shoots. */
    private static void parkAndShoot(VisualScript script, Round round, String label) {
        script.client(round.tag() + "park the mouse on the title", ListDeskVisualScenario::parkMouse)
                .waitTicks(SETTLE_TICKS)
                .shot(label);
    }

    private static void parkMouse(VisualContext context) {
        ListDeskScreen screen = screen(context);
        ListDeskMenuLayout.Box title = screen.getMenu().layout().title();
        ScreenInput.hover(context.minecraft(), new ScreenInput.Point(screen.getGuiLeft() + title.x() + 2,
                screen.getGuiTop() + title.y() + 2));
    }

    private void awaitLines(VisualScript script, Round round, String what, List<DeskLine<ItemKey>> wanted) {
        awaitLinesBy(script, round, what, () -> wanted);
    }

    private void awaitLinesBy(VisualScript script, Round round, String what,
            java.util.function.Supplier<List<DeskLine<ItemKey>>> wanted) {
        ArmVisualScenario.untilOrFail(script, round.tag() + "the screen shows: " + what,
                context -> screen(context).shownLines().equals(wanted.get()), CLICK_TIMEOUT_TICKS,
                context -> "the screen shows " + screen(context).shownLines() + ", expected " + wanted.get());
    }

    /** Waits until the screen and then the server have amount {@code amount} on entry {@code index}. */
    private void awaitAmount(VisualScript script, Round round, String what, int index, int amount) {
        ArmVisualScenario.untilOrFail(script, round.tag() + "the screen shows " + amount + " (" + what + ")",
                context -> screen(context).shownLines().size() > index
                        && screen(context).shownLines().get(index).amount() == amount, CLICK_TIMEOUT_TICKS,
                context -> "the screen shows " + screen(context).shownLines());
        script.server(round.tag() + "CHECK the server has " + amount + " (" + what + ")", (server, context) -> {
            List<DeskLine<ItemKey>> lines = desk(server, context, round).list().lines();
            if (lines.size() <= index || lines.get(index).amount() != amount)
                throw new VisualTestException("the server's list is " + lines + ", expected " + amount + " at "
                        + index);
            LOGGER.info(PREFIX + "listdesk: the server has {} at entry {} ({})", amount, index, what);
        });
    }

    private void serverLines(VisualScript script, Round round, String what, List<DeskLine<ItemKey>> wanted) {
        script.server(round.tag() + "CHECK " + what, (server, context) -> {
            requireLines(desk(server, context, round).list().lines(), wanted, "the server's list");
            census(server, context, round, what);
            pass(round, what);
        });
    }

    private static void click(VisualContext context, ScreenInput.Point point) {
        ScreenInput.click(context.minecraft(), point);
    }

    // --- checks -------------------------------------------------------------------------------------------------------

    private static void pass(Round round, String what) {
        LOGGER.info(PREFIX + "listdesk: CHECK PASS {}{}", what, round.german() ? " (German)" : "");
    }

    private static void requireLines(List<DeskLine<ItemKey>> actual, List<DeskLine<ItemKey>> wanted, String what) {
        if (!actual.equals(wanted))
            throw new VisualTestException(what + " is " + actual + ", expected " + wanted);
    }

    /** {@code clipboard} is a written, read-only Create clipboard whose item lines are exactly {@code lines}. */
    private static void requireWritten(ItemStack clipboard, List<DeskLine<ItemKey>> lines, String what) {
        ClipboardContent content = clipboard.get(AllDataComponents.CLIPBOARD_CONTENT);
        if (!AllBlocks.CLIPBOARD.isIn(clipboard) || content == null || content.type() != ClipboardType.WRITTEN
                || !content.readOnly())
            throw new VisualTestException(what + " is " + clipboard + " with " + content);
        List<DeskLine<ItemKey>> read = clipboardLines(clipboard);
        if (!read.equals(lines))
            throw new VisualTestException(what + " reads " + read + ", expected " + lines);
    }

    /** The item lines of a clipboard, in its order, ticked or not. */
    private static List<DeskLine<ItemKey>> clipboardLines(ItemStack clipboard) {
        List<DeskLine<ItemKey>> read = new ArrayList<>();
        for (ListEntry<ItemKey> entry : ClipboardList.read(clipboard))
            entry.key().ifPresent(key -> read.add(new DeskLine<>(key, entry.amount())));
        return read;
    }

    private static boolean statusIs(ListDeskScreen screen, String key, Object... args) {
        return screen.statusLine().getString().equals(WareworksLang.translateDirect(key, args).getString());
    }

    private static void requireStatus(ListDeskScreen screen, String key, Object... args) {
        String wanted = WareworksLang.translateDirect(key, args).getString();
        if (!screen.statusLine().getString().equals(wanted))
            throw new VisualTestException("the status line reads '" + screen.statusLine().getString() + "', expected '"
                    + wanted + "'");
    }

    private static void requireColor(ListDeskScreen screen, int color) {
        int shown = ScreenInput.listDeskStatusColor(screen);
        if (shown != color)
            throw new VisualTestException(String.format(Locale.ROOT, "the status line is drawn in %08X, expected %08X",
                    shown, color));
    }

    private static void requireEmptyCursor(ListDeskScreen screen) {
        if (!screen.getMenu().getCarried().isEmpty())
            throw new VisualTestException("the cursor carries " + screen.getMenu().getCarried());
    }

    /** The menu slot showing inventory slot {@code inventoryIndex}. */
    private static Slot inventorySlot(ListDeskScreen screen, int inventoryIndex) {
        for (Slot slot : screen.getMenu().slots)
            if (slot.container instanceof Inventory && slot.getContainerSlot() == inventoryIndex)
                return slot;
        throw new VisualTestException("the desk's screen shows no slot for inventory slot " + inventoryIndex);
    }

    private static ListDeskScreen screen(VisualContext context) {
        Screen open = context.minecraft().screen;
        if (open instanceof ListDeskScreen desk)
            return desk;
        throw new VisualTestException("the List Desk screen is not open (screen: " + open + ")");
    }

    private static WarehouseOptimizerScreen optimizerScreen(VisualContext context) {
        if (context.minecraft().screen instanceof WarehouseOptimizerScreen optimizer)
            return optimizer;
        throw new VisualTestException("the optimizer screen is not open: " + context.minecraft().screen);
    }

    private static List<String> strings(List<Component> lines) {
        return lines.stream().map(Component::getString).toList();
    }

    private static String number(long value) {
        return LangNumberFormat.format(value);
    }

    private static String describeWindow(Window window) {
        return String.format(Locale.ROOT, "window %dx%d, framebuffer %dx%d, GUI %dx%d at scale %.0f",
                window.getScreenWidth(), window.getScreenHeight(), window.getWidth(), window.getHeight(),
                window.getGuiScaledWidth(), window.getGuiScaledHeight(), window.getGuiScale());
    }

    private static DeskLine<ItemKey> line(ItemKey key, int amount) {
        return new DeskLine<>(key, amount);
    }

    @SafeVarargs
    private static List<DeskLine<ItemKey>> lines(DeskLine<ItemKey>... lines) {
        return List.of(lines);
    }

    // --- the census ---------------------------------------------------------------------------------------------------

    /**
     * The census of the aisle and the player, plus the clipboard in each desk's slot and in the terminal's list slot
     * (neither has an item capability), with every clipboard counted as one item whatever it carries.
     */
    private Map<ItemKey, Long> census(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        Map<ItemKey, Long> counts = new HashMap<>();
        SceneItemCensus.take(level, censusBox, context.serverPlayer(server)).forEach((key, count) ->
                addCollapsed(counts, key, count));
        for (BlockPos offset : List.of(DESK_EN, DESK_DE))
            if (level.getBlockEntity(context.origin().offset(offset)) instanceof ListDeskBlockEntity desk
                    && !desk.clipboard().isEmpty())
                addCollapsed(counts, ItemKey.of(desk.clipboard()), desk.clipboard().getCount());
        ItemStack listed = terminal(level, context.origin()).listClipboard();
        if (!listed.isEmpty())
            addCollapsed(counts, ItemKey.of(listed), listed.getCount());
        return counts;
    }

    private static void addCollapsed(Map<ItemKey, Long> counts, ItemKey key, long count) {
        ItemKey counted = AllBlocks.CLIPBOARD.isIn(key.toStack()) ? ItemKey.of(AllBlocks.CLIPBOARD.asItem()) : key;
        counts.merge(counted, count, Long::sum);
    }

    private void census(MinecraftServer server, VisualContext context, Round round, String step) {
        Map<ItemKey, Long> actual = census(server, context);
        if (!actual.equals(expected))
            throw new VisualTestException("item conservation violated, " + step + ": expected "
                    + SceneItemCensus.describe(expected) + " but found " + SceneItemCensus.describe(actual));
        LOGGER.info(PREFIX + "listdesk: census PASS {}{} (items {})", step, round.german() ? " (German)" : "",
                SceneItemCensus.describe(actual));
    }

    // --- build (server thread) ----------------------------------------------------------------------------------------

    private void placeMotor(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos column = new BlockPos(0, level.getMinBuildHeight(), 0);
        if (!level.isLoaded(column))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos dock = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(dock);
        censusBox = AABB.encapsulatingFullBlocks(dock.offset(-2, -1, -CLEAR_MARGIN),
                dock.offset(RAILS + 1, CLEAR_HEIGHT - 2, CLEAR_MARGIN));
        for (BlockPos pos : BlockPos.betweenClosed(dock.offset(-CLEAR_MARGIN, 0, -CLEAR_MARGIN),
                dock.offset(RAILS + CLEAR_MARGIN, CLEAR_HEIGHT, CLEAR_MARGIN)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(dock.below(),
                AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.UP));
        book = ItemKey.of(sharpnessBook(server));
    }

    private void buildAisle(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, dock.below());
        if (motor == null)
            throw new VisualTestException("the creative motor below the dock is missing");
        motor.generatedSpeed.setValue(MOTOR_RPM);
        level.setBlockAndUpdate(dock,
                WareworksBlocks.STACKER_CRANE.getDefaultState().setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE));
        for (int x = 1; x <= RAILS; x++)
            level.setBlockAndUpdate(dock.relative(AISLE, x),
                    WareworksBlocks.WAREHOUSE_RAIL.getDefaultState().setValue(WarehouseRailBlock.AXIS, AISLE.getAxis()));
        level.setBlockAndUpdate(dock.relative(AISLE.getOpposite()),
                WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, AISLE));
        BranchLayout layout = layout(dock);
        level.setBlockAndUpdate(layout.rackPos(TERMINAL), WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, layout.sideDirection(TERMINAL.side()).getOpposite()));
        level.setBlockAndUpdate(layout.rackPos(OPTIMIZER), WareworksBlocks.WAREHOUSE_OPTIMIZER.getDefaultState()
                .setValue(WarehouseOptimizerBlock.FACING, layout.sideDirection(OPTIMIZER.side()).getOpposite()));
        for (RackPosition rack : List.of(STOCK, SPARE)) {
            Direction outward = layout.sideDirection(rack.side());
            level.setBlockAndUpdate(layout.rackPos(rack).relative(outward),
                    Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, outward.getOpposite()));
            level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                    .setValue(WarehouseInterfaceBlock.FACING, outward));
        }
        IItemHandler stock = level.getCapability(Capabilities.ItemHandler.BLOCK, chestOf(dock, STOCK), null);
        if (stock == null)
            throw new VisualTestException("the stock chest has no item handler");
        for (ItemStack stack : List.of(IRON.toStack(IRON_WANTED), TORCH.toStack(1), PEARL.toStack(1), book.toStack(1),
                PICKAXE.toStack(1)))
            if (!ItemHandlerHelper.insertItem(stock, stack, false).isEmpty())
                throw new VisualTestException("the stock chest is full");
    }

    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        WarehouseOptimizerBlockEntity optimizer = WareworksBlockEntityTypes.WAREHOUSE_OPTIMIZER.getNullable(level,
                layout(dock).rackPos(OPTIMIZER));
        if (controller == null || crane == null || optimizer == null)
            return false;
        return controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && crane.isControllerLinked() && craneIdle(crane)
                && controller.storageLocations().size() == 2 && optimizer.controller().isPresent()
                && controller.countOf(IRON) == IRON_WANTED && controller.countOf(TORCH) == 1
                && controller.countOf(PEARL) == 1 && controller.countOf(book) == 1
                && controller.countOf(PICKAXE) == 1;
    }

    /** Two List Desks, four blank clipboards, the items to list. */
    private void fillInventory(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        Inventory inventory = player.getInventory();
        inventory.clearContent();
        inventory.setItem(SLOT_DESKS, new ItemStack(WareworksBlocks.LIST_DESK.get(), 2));
        for (int slot : List.of(ROUND_EN.clipFirst(), ROUND_EN.clipSecond(), ROUND_DE.clipFirst(),
                ROUND_DE.clipSecond()))
            inventory.setItem(slot, AllBlocks.CLIPBOARD.asStack());
        inventory.setItem(SLOT_IRON, IRON.toStack(64));
        inventory.setItem(SLOT_GLASS, GLASS.toStack(32));
        inventory.setItem(SLOT_TORCH, TORCH.toStack(16));
        inventory.setItem(SLOT_PEARL, PEARL.toStack(16));
        inventory.setItem(SLOT_BOOK, book.toStack(1));
        inventory.setItem(SLOT_PICKAXE, PICKAXE.toStack(1));
        player.inventoryMenu.broadcastChanges();
    }

    private static ItemStack sharpnessBook(MinecraftServer server) {
        return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(server.registryAccess()
                .lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 5));
    }

    private static ItemKey pickaxeKey() {
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        pickaxe.setDamageValue(PICKAXE_DAMAGE);
        return ItemKey.of(pickaxe);
    }

    private static boolean craneIdle(StackerCraneBlockEntity crane) {
        return crane.craneState().phase() == CranePhase.IDLE && crane.currentJob().isEmpty()
                && crane.heldItems().isEmpty();
    }

    private static BlockPos chestOf(BlockPos dock, RackPosition rack) {
        BranchLayout layout = layout(dock);
        return layout.rackPos(rack).relative(layout.sideDirection(rack.side()));
    }

    private static BranchLayout layout(BlockPos dock) {
        return BranchLayout.of(dock, AISLE, AisleGeometry.of(RAILS, StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT));
    }

    private static ListDeskBlockEntity desk(MinecraftServer server, VisualContext context, Round round) {
        return WareworksBlockEntityTypes.LIST_DESK.getNullable(server.overworld(), context.origin().offset(round.desk()));
    }

    private static WarehouseTerminalBlockEntity terminal(ServerLevel level, BlockPos dock) {
        WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL.getNullable(level,
                layout(dock).rackPos(TERMINAL));
        if (terminal == null)
            throw new VisualTestException("the warehouse terminal of the aisle is missing");
        return terminal;
    }

    private static WarehouseOptimizerBlockEntity optimizer(ServerLevel level, BlockPos dock) {
        WarehouseOptimizerBlockEntity optimizer = WareworksBlockEntityTypes.WAREHOUSE_OPTIMIZER.getNullable(level,
                layout(dock).rackPos(OPTIMIZER));
        if (optimizer == null)
            throw new VisualTestException("the warehouse optimizer of the aisle is missing");
        return optimizer;
    }

    private static StackerCraneBlockEntity crane(ServerLevel level, BlockPos dock) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            throw new VisualTestException("the stacker crane is missing");
        return crane;
    }
}
