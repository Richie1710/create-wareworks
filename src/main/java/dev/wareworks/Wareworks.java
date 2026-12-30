package dev.wareworks;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;
import com.simibubi.create.foundation.data.CreateRegistrate;
import com.simibubi.create.foundation.item.ItemDescription;
import com.simibubi.create.foundation.item.KineticStats;
import com.simibubi.create.foundation.item.TooltipModifier;

import dev.wareworks.command.WareworksCommands;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.AisleChunkTickets;
import dev.wareworks.content.crane.CraneDoorPlacement;
import dev.wareworks.content.crane.CraneServerHooks;
import dev.wareworks.content.handtruck.HandTruckHooks;
import dev.wareworks.content.requester.SchematicannonRequesterHooks;
import dev.wareworks.content.selector.EnderSelectorHooks;
import dev.wareworks.content.selector.SelectorOutletHooks;
import dev.wareworks.content.station.ProductionStationHooks;
import dev.wareworks.content.storage.RackBayGestures;
import dev.wareworks.content.storage.StorageFilterClicks;
import dev.wareworks.data.WareworksDatagen;
import dev.wareworks.gametest.GameTestComponents;
import dev.wareworks.network.WareworksNetwork;
import dev.wareworks.registry.WareworksArmInteractionPoints;
import dev.wareworks.registry.WareworksAttachments;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksCapabilities;
import dev.wareworks.registry.WareworksCreativeTabs;
import dev.wareworks.registry.WareworksDataComponents;
import dev.wareworks.registry.WareworksDisplaySources;
import dev.wareworks.registry.WareworksEntityTypes;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.registry.WareworksMenuTypes;
import dev.wareworks.registry.WareworksUnpackingHandlers;
import dev.wareworks.util.GoggleObservers;
import net.createmod.catnip.lang.FontHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Common entry point of Create: Wareworks.
 * <p>
 * Everything registered here must be safe on a dedicated server; client-only setup lives in {@link WareworksClient}.
 */
@Mod(Wareworks.ID)
public final class Wareworks {
    public static final String ID = "wareworks";
    public static final String NAME = "Create: Wareworks";
    public static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Wareworks' own registrate instance. Addons must not use Create's internal instance.
     * The tooltip modifier gives our items Create-style item descriptions and kinetic stats.
     * <p>
     * Do not reference registry classes from static fields of this class: they must not be initialised before
     * {@code registerEventListeners} ran (see the constructor).
     */
    private static final CreateRegistrate REGISTRATE = CreateRegistrate.create(ID)
            .setTooltipModifierFactory(item -> new ItemDescription.Modifier(item, FontHelper.Palette.STANDARD_CREATE)
                    .andThen(TooltipModifier.mapNull(KineticStats.create(item))));

    public Wareworks(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("{} {} initializing", NAME, modContainer.getModInfo().getVersion());

        // 1. Registrate needs the mod bus BEFORE any registry class builds an entry. Listeners queued earlier are never
        //    flushed, because Create's registrate already claimed the global "seen mod bus" flag.
        REGISTRATE.registerEventListeners(modEventBus);
        // 2. Registrate's default tab is the search tab, which would put our items in no category and crash with
        //    duplicate search entries. Every item built from here on lands exactly once in our own tab.
        REGISTRATE.defaultCreativeTab(WareworksCreativeTabs.BASE_KEY);

        WareworksConfig.register(modContainer);

        // 3. Registry classes, in dependency order (block builders reference display sources; block entity types and
        //    arm interaction point types reference blocks).
        WareworksCreativeTabs.register(modEventBus);
        WareworksDisplaySources.register();
        // Issue #37: the item data component the hand truck carries its container in, before the item that uses it.
        WareworksDataComponents.register(modEventBus);
        WareworksBlocks.register();
        // Items that are not block items stand after every block in the creative tab: the hand truck (issue #37).
        WareworksItems.register();
        WareworksBlockEntityTypes.register();
        // M28: the pallet, the mod's one entity. It references no block, so its place in this order does not matter.
        WareworksEntityTypes.register();
        WareworksMenuTypes.register();
        WareworksArmInteractionPoints.register(modEventBus);
        // Per-player state that belongs to the player and not to a block: the terminal's chosen order and request
        // counts (M24, issue #17, ADR-037). It references no block, so its place in this order does not matter.
        WareworksAttachments.register(modEventBus);
        // M26: what happens when a Create Packager takes a package apart into a warehouse input. Keyed by the block
        // object, so it can only be registered once the registry event has bound our blocks: this adds the common
        // setup listener that does it, exactly as Create registers its own three handlers.
        WareworksUnpackingHandlers.register(modEventBus);

        modEventBus.addListener(WareworksCapabilities::register);
        // ADR-085: the Ender Recipe Selector's veto in front of Create's Packager, a capability provider at HIGH
        // priority so it is asked before Create's own (EnderSelectorHooks).
        EnderSelectorHooks.registerCapabilities(modEventBus);
        modEventBus.addListener(WareworksNetwork::register);
        modEventBus.addListener(EventPriority.HIGHEST, WareworksDatagen::gatherDataHighPriority);
        modEventBus.addListener(EventPriority.LOWEST, WareworksDatagen::gatherData);

        // 4. Game bus: server-side goggle observation (players look at our block entities through goggles) and the
        //    crane's per-server-run diagnostics, which must be reset when a new server starts in the same JVM.
        NeoForge.EVENT_BUS.addListener(GoggleObservers::onPlayerTick);
        CraneServerHooks.register(NeoForge.EVENT_BUS);
        // M20: the production station's sneak-click resume, which vanilla would otherwise swallow whenever the player
        // carries anything in the offhand (ProductionStationHooks).
        ProductionStationHooks.register(NeoForge.EVENT_BUS);
        // M28: the rack bay's Shift gesture, which vanilla would otherwise never hand to the block at all — a
        // sneaking interaction is dropped before the block whenever a hand holds something (RackBayGestures).
        RackBayGestures.register(NeoForge.EVENT_BUS);
        // Issue #64: the crane door sill's pending rail payouts never outlive their server tick (CraneDoorPlacement).
        CraneDoorPlacement.register(NeoForge.EVENT_BUS);
        // Issue #30: a click with an item on a storage location's filter slot sets the filter on the press: marked
        // here, applied by Create's own handler instead of its hold-to-edit warmup, which only applied it on the
        // release (StorageFilterClicks).
        StorageFilterClicks.register(NeoForge.EVENT_BUS);
        // Issue #37: what keeps a loaded hand truck in its player's inventory (menus, entities, tossing, deaths) and the
        // part of its penalty that is not the walk itself (HandTruckHooks).
        HandTruckHooks.register(NeoForge.EVENT_BUS);
        // Issue #40: a joining player's client is told whether this world's warehouses are in package mode.
        dev.wareworks.content.packagemode.PackageModeHooks.register(NeoForge.EVENT_BUS);
        // Issue #45: the Schematicannon Requester's sneak-click take-out, which vanilla would otherwise swallow whenever
        // the player carries anything in the off hand (SchematicannonRequesterHooks).
        SchematicannonRequesterHooks.register(NeoForge.EVENT_BUS);
        // ADR-085: a package handed to a far factory's Packager by hand is judged by its Ender Recipe Selector too,
        // since Create unpacks it past the item capability (EnderSelectorHooks).
        EnderSelectorHooks.register(NeoForge.EVENT_BUS);
        // Issue #88: a plain click with a Recipe Selector on a funnel or Smart Fluid Pipe is caught before Create takes
        // the selector as the filter (SelectorOutletHooks).
        SelectorOutletHooks.register(NeoForge.EVENT_BUS);
        // 5. Optional chunk loading for aisles that have work (M19, issue #10, ADR-031). The ticket controller must be
        //    registered on the MOD bus and unconditionally: an unregistered controller has its saved tickets stripped
        //    from the level. Its lifecycle hooks and the operator command live on the game bus.
        AisleChunkTickets.register(modEventBus);
        AisleChunkTickets.registerHooks(NeoForge.EVENT_BUS);
        WareworksCommands.register(NeoForge.EVENT_BUS);
        // 6. Dev runs only (ADR-064): the data components and the test tank item the GameTests need and no release
        //    has. The release jar does not contain their class (build.gradle), and isProduction() is false in every
        //    NeoForge dev launch, also in another project's dev run that loads the release jar; so the class must be
        //    present as well.
        if (!FMLLoader.isProduction() && hasGameTestClasses())
            registerGameTestComponents(modEventBus);
    }

    /**
     * Whether this jar holds the GameTest classes: true in this project's own runs, false for the release jar, which
     * leaves out {@code dev/wareworks/gametest} even when a dev run of another project loads it.
     */
    private static boolean hasGameTestClasses() {
        try {
            Class.forName("dev.wareworks.gametest.GameTestComponents", false, Wareworks.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Separate method: GameTestComponents is resolved only when this runs, i.e. only in a dev run (ADR-014). */
    private static void registerGameTestComponents(IEventBus modEventBus) {
        GameTestComponents.register(modEventBus);
    }

    public static CreateRegistrate registrate() {
        return REGISTRATE;
    }

    public static ResourceLocation asResource(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
