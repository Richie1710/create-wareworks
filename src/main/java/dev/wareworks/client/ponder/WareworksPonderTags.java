package dev.wareworks.client.ponder;

import com.simibubi.create.infrastructure.ponder.AllCreatePonderTags;
import com.tterrag.registrate.util.entry.RegistryEntry;

import dev.wareworks.Wareworks;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.minecraft.resources.ResourceLocation;

/**
 * Ponder tags: the categories our blocks appear under in Ponder's index.
 * <p>
 * Tags passed to {@code addStoryBoard} only make a tag flash in the UI; membership comes from
 * {@code addToTag(tag).add(component)} here.
 * <p>
 * {@link #WAREHOUSE} is our own tag and is the one that gets a title, a description and an icon (all in the
 * {@code wareworks} namespace, so {@code provideLang} emits them). Its icon is an item, not a
 * {@code textures/ponder/tag/*.png}, so no texture file is needed. Our blocks are additionally added to two
 * existing Create tags, which emits no lang of its own: Create already ships those strings, and Create's plugin
 * is always registered first.
 */
public final class WareworksPonderTags {
    /** Our own Ponder tag; lang keys {@code wareworks.ponder.tag.warehouse} and {@code ....description}. */
    public static final ResourceLocation WAREHOUSE = Wareworks.asResource("warehouse");

    private WareworksPonderTags() {
    }

    public static void register(PonderTagRegistrationHelper<ResourceLocation> helper) {
        PonderTagRegistrationHelper<RegistryEntry<?, ?>> entries = helper.withKeyFunction(RegistryEntry::getId);

        helper.registerTag(WAREHOUSE)
                .addToIndex()
                // (icon, not main item): the crane stays in the tag's own item list as well.
                .item(WareworksBlocks.STACKER_CRANE.get(), true, false)
                .title("Automated Warehouses")
                .description("Components which store and retrieve items with Stacker Cranes")
                .register();

        entries.addToTag(WAREHOUSE)
                .add(WareworksBlocks.STACKER_CRANE)
                .add(WareworksBlocks.WAREHOUSE_RAIL)
                // The crane door's sill and part go into the rail line (issue #64), so they stand beside the rail.
                .add(WareworksBlocks.CRANE_DOOR_SILL)
                .add(WareworksBlocks.CRANE_DOOR)
                // The Crane Beacon (issue #65) is fitted to the crane's dock, so it stands beside the crane's blocks.
                .add(WareworksItems.CRANE_BEACON)
                // So is the Crane Fluid Tank (issue #70): it is fitted to the dock beside the beacon.
                .add(WareworksItems.CRANE_FLUID_TANK)
                .add(WareworksBlocks.WAREHOUSE_CONTROLLER)
                .add(WareworksBlocks.WAREHOUSE_INTERFACE)
                .add(WareworksBlocks.WAREHOUSE_INPUT)
                .add(WareworksBlocks.WAREHOUSE_OUTPUT)
                // The two fluid stations (issue #77) stand beside the item ports they mirror.
                .add(WareworksBlocks.FLUID_INTAKE)
                .add(WareworksBlocks.FLUID_OUTPUT)
                // The Fluid Filling Station (ADR-095) is the fluid output's sibling, so it stands beside it.
                .add(WareworksBlocks.FLUID_FILLING_STATION)
                .add(WareworksBlocks.WAREHOUSE_TERMINAL)
                .add(WareworksBlocks.WAREHOUSE_PRODUCTION)
                // The Crafter Feeder is the production station's machine (issue #34), so it stands beside it.
                .add(WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER)
                // So are both Recipe Selectors (ADR-085): they set that station's machine, near or far.
                .add(WareworksBlocks.RECIPE_SELECTOR)
                .add(WareworksBlocks.ENDER_RECIPE_SELECTOR)
                .add(WareworksBlocks.WAREHOUSE_STOCK_KEEPER)
                // A rack bay is a storage location that is the block itself (M28, issue #20), so all three tiers
                // belong in the index beside the interface.
                .add(WareworksBlocks.RACK_BAY_WOOD)
                .add(WareworksBlocks.RACK_BAY_ANDESITE)
                .add(WareworksBlocks.RACK_BAY_BRASS)
                // A fluid bay is the same storage location for fluids (M30, issue #21), so both tiers stand in the
                // index beside the rack bays they share a wall with.
                .add(WareworksBlocks.FLUID_BAY_COPPER)
                .add(WareworksBlocks.FLUID_BAY_BRASS);

        // A fluid bay is a tank Create's pipes connect to on every face but the aisle one, so it belongs beside
        // Create's own fluid components rather than beside its item logistics: it answers no item capability at all,
        // and a container only ever reaches it through the crane's handling head or a player's hand (ADR-052).
        entries.addToTag(AllCreatePonderTags.FLUIDS)
                .add(WareworksBlocks.FLUID_BAY_COPPER)
                .add(WareworksBlocks.FLUID_BAY_BRASS)
                // The Crane Fluid Tank (issue #70) carries fluid from a bay to a station, where Create's pumps take it.
                .add(WareworksItems.CRANE_FLUID_TANK)
                // The fluid stations (issue #77) are where Create's pipes and pumps meet the warehouse.
                .add(WareworksBlocks.FLUID_INTAKE)
                .add(WareworksBlocks.FLUID_OUTPUT)
                // So is the Fluid Filling Station (ADR-095): it fills the player's own containers the way a Spout does.
                .add(WareworksBlocks.FLUID_FILLING_STATION);

        // The dock is a kinetic appliance: it consumes rotational force and its speed depends on the RPM.
        entries.addToTag(AllCreatePonderTags.KINETIC_APPLIANCES)
                .add(WareworksBlocks.STACKER_CRANE)
                // So is the Crafter Feeder (issue #34): it needs rotation and runs faster with more of it.
                .add(WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER);
        // Interface and stations move items around, so they belong next to Create's logistics blocks.
        entries.addToTag(AllCreatePonderTags.LOGISTICS)
                .add(WareworksBlocks.WAREHOUSE_INTERFACE)
                .add(WareworksBlocks.WAREHOUSE_INPUT)
                .add(WareworksBlocks.WAREHOUSE_OUTPUT)
                .add(WareworksBlocks.WAREHOUSE_TERMINAL)
                .add(WareworksBlocks.WAREHOUSE_PRODUCTION)
                // The keeper moves nothing itself, but its three numbers gate what everything else here may move.
                .add(WareworksBlocks.WAREHOUSE_STOCK_KEEPER)
                // A bay is the one storage location of this mod that Create's own machines can fill and drain
                // directly (§3.8, "Machines may fill it"), so it belongs beside them.
                .add(WareworksBlocks.RACK_BAY_WOOD)
                .add(WareworksBlocks.RACK_BAY_ANDESITE)
                .add(WareworksBlocks.RACK_BAY_BRASS)
                // The Schematicannon Requester (issue #45) moves nothing either, but it is how a Schematicannon gets its
                // materials from the warehouse: it orders them, and the crane, a funnel and a belt bring them.
                .add(WareworksBlocks.SCHEMATICANNON_REQUESTER)
                // The Ender Recipe Selector (ADR-085) judges every package a Packager is about to unpack.
                .add(WareworksBlocks.ENDER_RECIPE_SELECTOR)
                // The List Desk (issue #59) writes the clipboard lists that terminals and Create's stock keepers read.
                .add(WareworksBlocks.LIST_DESK);
    }
}
