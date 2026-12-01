package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.List;
import java.util.Map;

import dev.wareworks.client.compat.jei.JeiRuntimeAccess;
import dev.wareworks.client.gui.ListDeskScreen;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskBlock;
import dev.wareworks.content.listdesk.ListDeskBlockEntity;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Scenario "listdesk-jei": JEI's drag and drop onto a List Desk (issue #59, spec §5.3), through JEI's own ghost
 * handlers ({@link JeiRuntimeAccess#ghostTargets}, {@link JeiRuntimeAccess#dropGhost}), on the real screen of a desk with
 * an empty list. It fails at once without JEI; run it with {@code -Pwareworks.jei} (or {@code =<version>}).
 * <p>
 * Over the empty desk a Sharpness V book has exactly one target, the "+" cell; a bucket of water has none (the desk
 * lists items only). The book dropped on the "+" cell's centre, as JEI drops it at the end of a drag, lands in the
 * server's list as exactly that book (its components kept) with amount 1, and nothing moves ({@link SceneItemCensus}).
 * Then the book has two targets: its own cell and the new "+". Shots: JEI's list beside the window, and the dropped book.
 */
public final class ListDeskJeiVisualScenario implements VisualScenario {
    public static final String NAME = "listdesk-jei";

    private static final String WORLD_FOLDER = "wareworks_visual_listdesk_jei";
    private static final String JEI_MOD_ID = "jei";
    private static final long RUN_TIMEOUT_MILLIS = 5L * 60L * 1000L;
    private static final int CLEAR = 4;
    private static final int JEI_TIMEOUT_TICKS = 600;
    private static final int SCREEN_TIMEOUT_TICKS = 200;
    private static final int CLICK_TIMEOUT_TICKS = 100;
    private static final int SETTLE_TICKS = 4;
    /** Where the player floats, relative to the desk: within reach, looking at it. */
    private static final CameraView AT_DESK = CameraView.of("desk", 0.5, 2.2, 2.6, 0.5, 0.5, 0.5);

    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    private volatile Map<ItemKey, Long> expected = Map.of();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public VisualWorldProfile worldProfile() {
        return VisualWorldProfile.playable(WORLD_FOLDER, WORLD_FOLDER, GameType.CREATIVE);
    }

    @Override
    public void prepare(VisualScript script) {
        script.client("listdesk-jei: delete screenshots of an earlier run", VisualContext::cleanScreenshots);
        script.client("listdesk-jei: CHECK JEI is loaded", context -> {
            if (!ModList.get().isLoaded(JEI_MOD_ID))
                throw new VisualTestException("the listdesk-jei scenario needs JEI: run it with -Pwareworks.jei");
            LOGGER.info(PREFIX + "listdesk-jei: CHECK PASS JEI {} is loaded", jeiVersion());
        });
        VisualScenario.super.prepare(script);
    }

    @Override
    public void setup(VisualScript script) {
        script.client("listdesk-jei: give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "listdesk-jei run"))
                .server("listdesk-jei: place the desk", this::build)
                .server("listdesk-jei: lift the player into the air and let it fly", (server, context) -> {
                    ServerPlayer player = context.serverPlayer(server);
                    BlockPos above = context.origin().above(3);
                    player.teleportTo(server.overworld(), above.getX() + 0.5, above.getY(), above.getZ() + 2.6,
                            player.getYRot(), player.getXRot());
                    player.getAbilities().flying = true;
                    player.onUpdateAbilities();
                })
                .until("listdesk-jei: the client flies too", context -> context.minecraft().player != null
                        && context.minecraft().player.getAbilities().flying, SCREEN_TIMEOUT_TICKS)
                .camera(AT_DESK);
        script.server("listdesk-jei: baseline census", (server, context) -> {
            expected = SceneItemCensus.take(server.overworld(), censusBox, context.serverPlayer(server));
            LOGGER.info(PREFIX + "listdesk-jei: baseline census {}", SceneItemCensus.describe(expected));
        });
        ArmVisualScenario.untilOrFail(script, "listdesk-jei: JEI has started in the world",
                context -> JeiRuntimeAccess.available(), JEI_TIMEOUT_TICKS, context -> "JEI handed no runtime over");
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        if (pass != VisualPass.FLYWHEEL)
            return; // A screen does not depend on Flywheel: the second pass has nothing new to show.
        script.server("listdesk-jei: open the desk's screen", (server, context) -> {
                    if (!desk(server, context).openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the desk's screen could not be opened");
                })
                .until("listdesk-jei: the desk's screen is open", context -> context.minecraft().screen
                        instanceof ListDeskScreen, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .client("listdesk-jei: CHECK the empty desk offers the book only the \"+\" cell", context -> {
                    ListDeskScreen screen = screen(context);
                    if (!screen.shownLines().isEmpty())
                        throw new VisualTestException("the desk lists " + screen.shownLines());
                    List<Rect2i> targets = distinct(JeiRuntimeAccess.ghostTargets(screen, book(context)));
                    Rect2i add = screen.cellArea(ListDeskScreen.ADD_CELL).orElseThrow();
                    if (targets.size() != 1 || !same(targets.get(0), add))
                        throw new VisualTestException("JEI's targets for the book are " + describe(targets)
                                + ", expected only the \"+\" cell " + describe(List.of(add)));
                    LOGGER.info(PREFIX + "listdesk-jei: CHECK PASS the empty desk offers the book one target, the "
                            + "\"+\" cell {}", describe(targets));
                })
                .client("listdesk-jei: CHECK a fluid has no target", context -> {
                    List<Rect2i> targets = JeiRuntimeAccess.ghostTargets(screen(context),
                            new FluidStack(Fluids.WATER, 1000));
                    if (!targets.isEmpty())
                        throw new VisualTestException("JEI offers water the targets " + describe(targets));
                    LOGGER.info(PREFIX + "listdesk-jei: CHECK PASS a fluid has no target");
                })
                .client("listdesk-jei: park the mouse on the window's corner", context -> {
                    ListDeskScreen screen = screen(context);
                    ScreenInput.hover(context.minecraft(), new ScreenInput.Point(screen.getGuiLeft() + 2,
                            screen.getGuiTop() + 2));
                })
                .waitTicks(SETTLE_TICKS)
                .shot("listdesk-jei-overlay")
                .client("listdesk-jei: drop the book on the \"+\" cell as JEI does", context -> {
                    ListDeskScreen screen = screen(context);
                    Rect2i add = screen.cellArea(ListDeskScreen.ADD_CELL).orElseThrow();
                    int x = add.getX() + add.getWidth() / 2;
                    int y = add.getY() + add.getHeight() / 2;
                    if (screen.cellAt(x, y) != ListDeskScreen.ADD_CELL)
                        throw new VisualTestException("the \"+\" cell's centre (" + x + ", " + y + ") is cell "
                                + screen.cellAt(x, y));
                    if (!JeiRuntimeAccess.dropGhost(screen, book(context), x, y))
                        throw new VisualTestException("no JEI target took the book at (" + x + ", " + y + ")");
                })
                .serverUntil("listdesk-jei: the server lists the book", (server, context) -> !desk(server, context)
                        .list().isEmpty(), CLICK_TIMEOUT_TICKS)
                .server("listdesk-jei: CHECK the book keeps its components", (server, context) -> {
                    ItemKey book = ItemKey.of(sharpnessBook(server.registryAccess()));
                    List<DeskLine<ItemKey>> lines = desk(server, context).list().lines();
                    if (!lines.equals(List.of(new DeskLine<>(book, 1))) || lines.get(0).key().isPlain())
                        throw new VisualTestException("the server lists " + lines + ", expected exactly " + book);
                    SceneItemCensus.assertEquals(server.overworld(), censusBox, expected,
                            "listdesk-jei: a JEI drop moved no item", context.serverPlayer(server));
                    LOGGER.info(PREFIX + "listdesk-jei: CHECK PASS the book keeps its components: {}", lines);
                })
                .until("listdesk-jei: the screen shows the book", context -> screen(context).shownLines().size() == 1,
                        CLICK_TIMEOUT_TICKS)
                .client("listdesk-jei: CHECK the book now has its cell and the new \"+\" as targets", context -> {
                    ListDeskScreen screen = screen(context);
                    List<Rect2i> targets = distinct(JeiRuntimeAccess.ghostTargets(screen, book(context)));
                    Rect2i own = screen.cellArea(0).orElseThrow();
                    Rect2i add = screen.cellArea(ListDeskScreen.ADD_CELL).orElseThrow();
                    if (targets.size() != 2 || targets.stream().noneMatch(area -> same(area, own))
                            || targets.stream().noneMatch(area -> same(area, add)))
                        throw new VisualTestException("JEI's targets for the book are " + describe(targets));
                    LOGGER.info(PREFIX + "listdesk-jei: CHECK PASS the book has two targets {}", describe(targets));
                })
                .client("listdesk-jei: park the mouse on the window's corner", context -> {
                    ListDeskScreen screen = screen(context);
                    ScreenInput.hover(context.minecraft(), new ScreenInput.Point(screen.getGuiLeft() + 2,
                            screen.getGuiTop() + 2));
                })
                .waitTicks(SETTLE_TICKS)
                .shot("listdesk-jei-dropped")
                .client("listdesk-jei: close the screen", context -> ScreenInput.key(context.minecraft(),
                        org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE))
                .until("listdesk-jei: the screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS)
                .client("listdesk-jei: every check passed", context -> LOGGER.info(PREFIX
                        + "listdesk-jei: ALL CHECKS PASSED with JEI {}", jeiVersion()));
    }

    @Override
    public String status(VisualContext context) {
        Screen open = context.minecraft().screen;
        if (open instanceof ListDeskScreen desk)
            return "screen=list_desk lines=" + desk.shownLines().size();
        return "screen=" + (open == null ? "none" : open.getClass().getSimpleName());
    }

    private void build(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos desk = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(desk);
        censusBox = AABB.encapsulatingFullBlocks(desk.offset(-CLEAR, -1, -CLEAR), desk.offset(CLEAR, CLEAR, CLEAR));
        for (BlockPos pos : BlockPos.betweenClosed(desk.offset(-CLEAR, 0, -CLEAR), desk.offset(CLEAR, CLEAR, CLEAR)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(desk, WareworksBlocks.LIST_DESK.getDefaultState().setValue(ListDeskBlock.FACING,
                Direction.SOUTH));
        ServerPlayer player = context.serverPlayer(server);
        player.getInventory().clearContent();
        player.inventoryMenu.broadcastChanges();
    }

    private static ListDeskBlockEntity desk(MinecraftServer server, VisualContext context) {
        ListDeskBlockEntity desk = WareworksBlockEntityTypes.LIST_DESK.getNullable(server.overworld(),
                context.origin());
        if (desk == null)
            throw new VisualTestException("the List Desk is missing");
        return desk;
    }

    private static ListDeskScreen screen(VisualContext context) {
        if (context.minecraft().screen instanceof ListDeskScreen desk)
            return desk;
        throw new VisualTestException("the List Desk screen is not open: " + context.minecraft().screen);
    }

    private static ItemStack book(VisualContext context) {
        return sharpnessBook(context.minecraft().level.registryAccess());
    }

    private static ItemStack sharpnessBook(HolderLookup.Provider registries) {
        return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(registries
                .lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 5));
    }

    /**
     * The targets with every area once. JEI's {@code ScreenHelper#getGhostIngredientHandlers} adds the handlers
     * registered for the screen's exact class, then every handler whose class the screen is an instance of, the exact
     * class included, so a handler registered for {@code ListDeskScreen} comes twice and every area with it (seen on
     * 19.8.4.110 and 19.21.0.247). A drop still lands once (the first target that holds the point takes it), which the
     * server's list proves.
     */
    private static List<Rect2i> distinct(List<Rect2i> areas) {
        List<Rect2i> once = new java.util.ArrayList<>();
        for (Rect2i area : areas)
            if (once.stream().noneMatch(seen -> same(seen, area)))
                once.add(area);
        if (once.size() != areas.size())
            LOGGER.info(PREFIX + "listdesk-jei: JEI {} offered {} targets for {} areas", jeiVersion(), areas.size(),
                    once.size());
        return once;
    }

    private static boolean same(Rect2i a, Rect2i b) {
        return a.getX() == b.getX() && a.getY() == b.getY() && a.getWidth() == b.getWidth()
                && a.getHeight() == b.getHeight();
    }

    private static String describe(List<Rect2i> areas) {
        return areas.stream().map(area -> "(" + area.getX() + ", " + area.getY() + ", " + area.getWidth() + "x"
                + area.getHeight() + ")").toList().toString();
    }

    private static String jeiVersion() {
        return ModList.get().getModContainerById(JEI_MOD_ID).map(container -> container.getModInfo().getVersion()
                .toString()).orElse("none");
    }
}
