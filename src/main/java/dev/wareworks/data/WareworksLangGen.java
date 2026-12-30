package dev.wareworks.data;

import java.util.function.BiConsumer;

import dev.wareworks.Wareworks;
import dev.wareworks.content.controller.ChunkKeepReason;
import dev.wareworks.content.controller.RequestRejection;
import dev.wareworks.content.controller.CraneRoster;
import dev.wareworks.content.crane.CranePauseReason;
import dev.wareworks.content.selector.SelectorRole;
import dev.wareworks.content.crane.CraneTrafficInfo;
import dev.wareworks.content.crane.DockJoinStatus;
import dev.wareworks.content.station.HomePointStatus;
import dev.wareworks.content.station.OptimizerScreenState;
import dev.wareworks.content.station.TerminalCraftResult;
import dev.wareworks.content.station.TerminalListResult;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.RelocationReason;
import dev.wareworks.core.port.DoorState;
import dev.wareworks.core.port.PortRedstone;
import dev.wareworks.core.port.PortSettings;
import dev.wareworks.core.production.CrafterPatternCheck;
import dev.wareworks.core.production.FeederStatus;
import dev.wareworks.core.production.PlanRefusal;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.requester.RequesterStatus;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockRuleAdjustment;
import dev.wareworks.core.stock.StockRulePause;
import dev.wareworks.core.stock.StockRuleStatus;
import dev.wareworks.core.terminal.ListOrderState;
import dev.wareworks.core.terminal.TerminalSort;
import dev.wareworks.core.warehouse.NetworkStop;
import dev.wareworks.core.warehouse.WarehouseNumber;
import dev.wareworks.registry.WareworksCreativeTabs;
import dev.wareworks.util.CraneTrafficLang;
import dev.wareworks.util.WareworksLang;

/**
 * English lang entries that do not come from a Registrate builder (creative tab, goggle and UI lines, Create-style
 * item descriptions). Written to {@code src/generated/resources/assets/wareworks/lang/en_us.json} by {@code runData}.
 * <p>
 * Block and item names come from their builders ({@code defaultLang} / {@code .lang(...)}); never add them here, or
 * datagen fails with a duplicate key. Create item descriptions use the keys
 * {@code block.wareworks.<id>.tooltip.summary}, {@code .condition1}/{@code .behaviour1}, {@code .control1}/{@code .action1}.
 * Every key generated here must also be translated in the hand-written {@code de_de.json}
 * (checked by {@code LangConsistencyTest}).
 */
public final class WareworksLangGen {
    private WareworksLangGen() {
    }

    public static void generate(BiConsumer<String, String> lang) {
        lang.accept(WareworksCreativeTabs.BASE_TITLE_KEY, Wareworks.NAME);

        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ITEM_COUNT), "%1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_COUNT), "%1$s %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_EMPTY), "Empty");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_MORE_ENTRIES), "...and %1$s more");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SLOTS_USED), "Slots: %1$s / %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STORAGE_LOCATION), "Storage Location:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NO_AISLE), "Not part of an aisle");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ATTACHED_INVENTORY), "Inventory: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NO_INVENTORY), "No inventory attached");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STACKER_CRANE), "Stacker Crane:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_AISLE_SIZE), "Aisle: %1$s long, mast %2$s high");
        // M21 (issue #1, ADR-033): the lines a warehouse that bends shows instead. One aisle keeps the line above.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NETWORK_SIZE),
                "Warehouse: %1$s rails, %2$s aisles, mast %3$s high");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NETWORK_AISLES), "Aisles: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NETWORK_AISLES_MORE), "Aisles: %1$s, and %2$s more");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NETWORK_STOP), "Warehouse stops at %1$s: %2$s");
        // One reason each, never merged into one message: a warehouse can be ready and still stop at a branching rail,
        // and a player looking at the thing a message denies must never read a sentence that is false (the M5
        // NO_DOCK / DOCK_MISALIGNED lesson). END is generated too, so no reason can ever resolve to a raw key.
        for (NetworkStop stop : NetworkStop.values()) {
            lang.accept(WareworksLang.key(WareworksLang.networkStopKey(stop)), switch (stop) {
                case END -> "the rails end here";
                case UNLOADED -> "the next rail is in a chunk that is not loaded";
                case CLOSED -> "the next rail is closed with a wrench";
                case SECOND_DOCK -> "another stacker crane dock stands here, and a dock is a wall";
                case MAX_RAILS -> "the warehouse has as many rails as this server allows";
                case MAX_BRANCHES -> "the warehouse has as many aisles as this server allows";
                case MAX_JUNCTIONS -> "the warehouse has as many junctions as this server allows";
                case MAX_LENGTH -> "this aisle is as long as this server allows";
                case MAX_CRANES -> "the warehouse has as many stacker cranes as this server allows";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_ON_AISLE), "On aisle %1$s at position %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NO_CONTROLLER), "No controller");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CONTROLLER_LINKED), "Controller linked");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_BEACON), "Beacon: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_TANK), "Tank: %1$s %2$s / %3$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_TANK_EMPTY), "Tank: empty");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_MAST_HEIGHT), "Mast Height");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_ROTATION_LOCKED),
                "The stacker crane is busy: it can only be turned without a job and with an empty grabber");
        lang.accept(WareworksLang.key(WareworksLang.RAIL_CLOSED),
                "Rail closed: no warehouse runs through it any more");
        lang.accept(WareworksLang.key(WareworksLang.RAIL_OPENED), "Rail opened: it joins the rails it touches again");
        // Issue #64: the crane door's placement refusals.
        lang.accept(WareworksLang.key(WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT),
                "A Crane Door Sill only fits a straight run of rails");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_DOOR_SILL_CLOSED_RAIL),
                "This rail is closed: open it with a Wrench first");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_DOOR_NEEDS_SUPPORT),
                "Place it on a Crane Door Sill or another Crane Door");
        // M25 (issue #15, ADR-038): the four sentences a naming click answers with. The quotes are part of the
        // sentence, so a name that is a single word still reads as a name and a name with a space still reads as one.
        //
        // Each is one WHOLE answer, because the client's HUD holds exactly one action-bar message at a time: a cut
        // name is told in a single sentence that still names its aisle, never in a second message that would replace
        // the first before anything was drawn (M25 review fix).
        lang.accept(WareworksLang.key(WareworksLang.AISLE_NAMED), "Aisle %1$s is now \"%2$s\"");
        lang.accept(WareworksLang.key(WareworksLang.AISLE_NAME_CLEARED), "Aisle %1$s has no name any more");
        lang.accept(WareworksLang.key(WareworksLang.AISLE_NAMED_CUT), "Aisle %1$s is now \"%2$s\" (shortened)");
        lang.accept(WareworksLang.key(WareworksLang.AISLE_NAME_NO_AISLE),
                "This is not part of a warehouse aisle yet");
        // M28 (issue #20, ADR-044): one sentence for a rule that is refused in both directions, because it is one
        // rule — the strength of a column never rises going upwards.
        lang.accept(WareworksLang.key(WareworksLang.BAY_COLUMN_REFUSED),
                "A rack bay may carry nothing stronger above it");
        // M30 (issue #21): the same rule on the fluid ladder, in its own sentence - the two ladders are separate, so a
        // player holding a tank is told about tanks.
        lang.accept(WareworksLang.key(WareworksLang.FLUID_BAY_COLUMN_REFUSED),
                "A fluid bay may carry nothing stronger above it");
        // M28 step 6: the gesture a bay does NOT carry. A right-click with an item puts that item in, so the aisle
        // naming a player learned on an interface would silently swallow the renamed item they held out at the bay.
        lang.accept(WareworksLang.key(WareworksLang.BAY_NO_NAMING),
                "Name an aisle at a warehouse controller or interface");
        // M30 step 6 (issue #21, D7): the third of the three places that say the break loses the fluid, at the one
        // moment a player is about to find out. It warns and never refuses, and it names the fluid and not the amount.
        lang.accept(WareworksLang.key(WareworksLang.FLUID_BAY_BREAK_LOSES),
                "Breaking this bay loses what is in it: %1$s");
        // M28 step 6: the rack bay's goggle lines. The header's argument is the block's own name, so "Brass" is said
        // once, by the block, instead of in three more lang keys that could drift from it.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_RACK_BAY), "%1$s:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_CONTENTS), "%1$s %2$s / %3$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_CAPACITY), "Capacity: %1$s stacks");
        // The two lines that stand instead of "Accepts everything" on an unfiltered bay, because a bay accepts
        // everything exactly once: before the first item, and then only that one until it has drained.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_LEARNED), "Holds %1$s until it is empty");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_ACCEPTS_FIRST), "Takes the first item that arrives");
        // Worded for the closure and not for the neighbour (ADR-044): the flag can be true for a bay with nothing
        // stronger directly above it, in a column only a command could have built.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_OVERLOADED),
                "The rack above this bay is overloaded");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_MISALIGNED_HINT),
                "Turn the open front towards the aisle");
        // "Not part of an aisle" is a defect for every other member of a warehouse and a plain fact for a bay, which
        // is an early-game barrel long before there is a crane. One line says so, so nobody goes looking for a fault.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_NO_WAREHOUSE),
                "A rack bay works by hand with no warehouse");
        // M30 step 6 (issue #21): the fluid bay's own goggle rows. The header's argument is the block's own name, as
        // the rack bay's is; the misaligned hint is shared with the rack bay, because "turn the open front towards the
        // aisle" is the same sentence for a tank.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY), "%1$s:");
        // Counted in millibuckets, shown in buckets - with the one exception that keeps a bay holding 7 mB from
        // reading as empty, which a two-fraction-digit number format would otherwise produce (§3.9, D9).
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_CONTENTS), "%1$s %2$s / %3$s buckets");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_CONTENTS_SMALL),
                "%1$s %2$s mB of %3$s buckets");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_CAPACITY), "Capacity: %1$s buckets");
        // "Holds" and not "Filter", because the slot holds a CONTAINER and what is read from it is the FLUID inside:
        // a line saying "Filter: Lava Bucket" would describe the one reading this block never makes (D6).
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_FILTER), "Holds: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_LEARNED), "Holds %1$s until it has drained");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_ACCEPTS_FIRST),
                "Takes the first fluid that arrives");
        // A Create list or attribute filter, or an empty container: the slot names no fluid, so the bay is unfiltered
        // and the row below still says what it really does.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_FILTER_NO_FLUID),
                "That filter names no fluid");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_OVERLOADED),
                "The tanks above this bay are overloaded");
        // The second of the three places that say the break loses the fluid, shown only while there is something to
        // lose and standing directly under the contents row it is about (D7).
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_BREAK_LOSES),
                "Breaking it loses what is in it");
        // The one refusal of this block nothing else explains: 63 001 of 64 000 mB draws "63.00 / 64 buckets", which
        // looks like a bucket of room, and then a bucket does not fit because a container is emptied whole or refused
        // (D5). Shown only while that is really the case.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_NO_BUCKET_ROOM),
                "Less than a bucket of room: a whole bucket does not fit");
        // One of these two is shown ALWAYS, whichever way storage.fluidBayPipeExtraction stands: a rule about where
        // fluid may leave a warehouse must never be invisible (D4).
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_PIPES_DRAW), "Pipes may draw from the back");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_PIPES_FILL),
                "Pipes may only fill from the back");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BAY_NO_WAREHOUSE),
                "A fluid bay works by hand with no warehouse");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ADDRESS), "Address: %1$s");
        // The name is in brackets behind the address, never instead of it: the address is what the terminal, the
        // crane's own lines and every report speak, and the name is the label a player put beside it.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ADDRESS_NAMED), "Address: %1$s (%2$s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_MISALIGNED), "Misaligned");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_UNREACHABLE_AISLE),
                "The crane cannot reach this aisle");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_MISALIGNED_HINT), "Turn the brass port away from the aisle");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STORAGE_FILTER), "Filter: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STORAGE_FILTER_NONE), "Accepts everything");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STORAGE_FILTER_EMPTY),
                "Empty filter: this location accepts nothing");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STORAGE_FILTER_SHADOWED),
                "Without effect: another storage location counts this inventory");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STORAGE_PRIORITY), "Priority: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_CONTROLLER), "Warehouse Controller:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_LETTER), "Warehouse %1$s");
        // The letter keeps its place and the name follows it: the letter is what every other surface, and
        // /wareworks chunks, names this warehouse by (M25, issue #15, ADR-038).
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_LETTER_NAMED), "Warehouse %1$s — %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_AISLE_NAME_HINT),
                "Right-click with a renamed item to name an aisle");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATUS_READY), "Ready");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATUS_NO_DOCK), "No stacker crane in front");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATUS_DOCK_MISALIGNED),
                "The stacker crane in front faces another way");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATUS_DOCK_IN_OTHER_WAREHOUSE),
                "The crane in front still works for another warehouse; it joins once it is home");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATUS_NO_RAILS), "No warehouse rails in front of the crane");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STORAGE_LOCATIONS), "Storage locations: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FILTERED_LOCATIONS), "Filtered locations: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRIORITISED_LOCATIONS), "Prioritised locations: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ACCEPTING_PORTS), "Accepting ports: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_COLLECTING_PORTS), "Collecting ports: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CHUNK_LOADING), "Chunk loading: %1$s chunks (%2$s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CHUNK_LOADING_NONE), "Chunk loading: none (%1$s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CHUNK_LOADING_AT_LIMIT),
                "Chunk loading: none (server limit: %1$s warehouses)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CHUNK_LOADING_AT_COLLECT_LIMIT),
                "Chunk loading: none (collecting limit: %1$s warehouses)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CHUNK_LOADING_TOO_MANY),
                "Chunk loading: none (this warehouse needs %1$s of %2$s chunks)");
        for (ChunkKeepReason reason : ChunkKeepReason.values()) {
            if (reason == ChunkKeepReason.NONE)
                continue;
            lang.accept(WareworksLang.key(reason.langKey()), switch (reason) {
                case CRANE_JOB -> "crane job";
                case OPEN_REQUESTS -> "open requests";
                case PRODUCTION_ORDERS -> "production orders";
                case COLLECTING -> "collecting from a machine";
                case RELEASING -> "idle, letting go";
                case AT_LEVEL_LIMIT -> "as many warehouses hold chunks as the server allows";
                // Its own reason rather than AT_LEVEL_LIMIT: the collect opt-in is a second setting, and an aisle
                // queued behind it would otherwise look byte-for-byte like an idle one (M19 review).
                case AT_COLLECT_LIMIT -> "as many warehouses collect with held chunks as the server allows";
                case TOO_MANY_CHUNKS -> "this warehouse needs more chunks than the server allows";
                // Two things reach this state: the longest allowed hold running out, and an operator's
                // "/wareworks chunks release". The line must be true of both, so it says what the aisle IS doing
                // rather than guessing why; the cause is in the server log and in the command's own answer.
                case GAVE_UP -> "let go; holds again when its work changes";
                case NONE -> throw new IllegalStateException("skipped above");
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_HEADER), "Chunks held in %1$s:");
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_ROW),
                "  %1$s: warehouse %2$s, %3$s chunk(s), %4$s, held for %5$s s");
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_ROW_UNCLAIMED),
                "  %1$s: %2$s chunk(s) reinstated from the save, no warehouse controller has claimed them yet");
        // The other half of the answer: a warehouse that holds NOTHING because its footprint is over the per-warehouse
        // cap, with the number it would need. "Needs 14" next to "the limit is 10" is the only form an operator can act
        // on, and a warehouse that bends meets this cap without anybody having changed a setting (M21, ADR-033).
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_ROW_OVER_CAP),
                "  %1$s: warehouse %2$s, holds nothing - this warehouse needs %3$s chunk(s) and the limit is %4$s");
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_NONE), "No Wareworks warehouse is holding any chunks");
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_TOTAL),
                "Wareworks holds %1$s chunk(s) in %2$s warehouse(s) over %3$s dimension(s)");
        // Two numbers, because the first one is NOT a total: Wareworks takes block tickets, so that is the number the
        // rows above are comparable with, while vanilla /forceload and entity tickets live in two other stores
        // entirely (M19 review).
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_RAW),
                "  %1$s has %2$s chunk(s) force-loaded by block tickets (all mods), %3$s in total "
                        + "(entity tickets and /forceload included)");
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_RELEASED), "Released the chunks of the warehouse at %1$s");
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_NOT_HELD),
                "No warehouse at %1$s is holding chunks in %2$s");
        lang.accept(WareworksLang.key(WareworksLang.COMMAND_CHUNKS_RELEASED_ALL),
                "Released the chunks of %1$s warehouse(s) in %2$s dimension(s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATIONS), "Inputs: %1$s, outputs: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_MISALIGNED_COUNT), "Misaligned blocks: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ITEM_TYPES), "Item types: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ITEMS_STORED), "Items stored: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_TYPES), "Fluid types: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_STORED), "Fluid stored: %1$s buckets");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_STORED_SMALL), "Fluid stored: %1$s mB");
        lang.accept(WareworksLang.key(WareworksLang.CONTROLLER_AISLE_LETTER), "Aisle");
        lang.accept(WareworksLang.key(WareworksLang.CONTROLLER_AISLE_LETTER_ROW), "Letter");
        lang.accept(WareworksLang.key(WareworksLang.INTERFACE_STORE_FILTER), "Stored Items");
        lang.accept(WareworksLang.key(WareworksLang.INTERFACE_STORE_PRIORITY), "Storage Priority");
        lang.accept(WareworksLang.key(WareworksLang.INTERFACE_STORE_PRIORITY_ROW), "Priority");
        lang.accept(WareworksLang.key(WareworksLang.INTERFACE_STORE_PRIORITY_TIP), "Priority: hold with an empty hand; higher fills first, empties last");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_OPEN_REQUESTS), "Open requests: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_INPUT), "Warehouse Input:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_OUTPUT), "Warehouse Output:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_TERMINAL), "Warehouse Terminal:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_PRODUCTION), "Warehouse Production:");
        // Issue #77: the fluid intake's goggles.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_INTAKE), "Fluid Intake:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BUFFER), "Buffer: %1$s %2$s / %3$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_BUFFER_EMPTY), "Buffer: empty");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_INTAKE_NO_BUCKET),
                "Refused at the pipe: %1$s has no bucket");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_INTAKE_AWAITED), "An order waits for this fluid");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_STATION_WAITING), "Waiting: %1$s");
        // ADR-095: the fluid filling station's goggles.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_FILLING_STATION), "Fluid Filling Station:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_FILLING_FLUID), "Fills with: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_FILLING_NO_FLUID), "No fluid selected: open the screen and click one");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_FILLING_WAITING), "Containers waiting: %1$s, %2$s mB each");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_FILLING_TRIP), "Next trip: %1$s mB, on its way: %2$s mB");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_FILLING_SEARCH), "Search fluids");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_FILLING_SELECTED), "Fills with: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_FILLING_NO_SELECTION), "No fluid selected");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_FILLING_EMPTY_STOCK), "No fluid in stock");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_FILLING_CELL_SELECT), "Click: fill containers with it");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_FILLING_CELL_SELECTED), "Selected. Right-click: clear");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_FILLING_CELL_NONE_FREE), "None of it is free: other orders have promised it all");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.NO_WAREHOUSE)), "Not part of a warehouse: face the aisle");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.NO_FLUID)), "Click a fluid to choose what to fill");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.NO_CONTAINER)), "Put empty containers into the left slot");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.UNFILLABLE)), "These containers cannot hold %1$s");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.OUTPUT_FULL)), "Output full: take the filled containers out");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.NO_TANK_CRANE)), "No crane with a Crane Fluid Tank serves this station");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.NOT_IN_STOCK)), "Not enough %1$s in one fluid bay for a container");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.ON_ITS_WAY)), "A crane brings %2$s mB");
        lang.accept(WareworksLang.key(WareworksLang.fluidFillingStatusKey(
                dev.wareworks.content.station.FluidFillingScreenState.Status.WAITING)), "Waiting for a crane");
        // Issue #77: the fluid output's goggles and its amount box.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT), "Fluid Output:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_AMOUNT), "Per pulse: %1$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_PENDING),
                "Ordered: %1$s mB, on its way: %2$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_RELEASED),
                "Ready for pipes: %1$s %2$s / %3$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_NO_FILTER),
                "Set a fluid filter: a bucket or another filled container");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_NO_STOCK),
                "No stock tank: every pulse sends the crane");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_STOCK), "Stock tank: %1$s %2$s / %3$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_STOCK_EMPTY), "Stock tank: empty, %1$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_RECLAIMING),
                "Taking %1$s back before %2$s comes");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_RECLAIMING_UNFILTERED),
                "Taking %1$s back into storage");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKES), "Makes the fluid when none is stored");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKING), "Being made: %1$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKE_REFUSED), "Cannot be made: %1$s");
        java.util.Map<RestockOutcome, String> makeReasons = new java.util.EnumMap<>(RestockOutcome.class);
        makeReasons.put(RestockOutcome.PACKAGE_MODE, "package mode is on");
        makeReasons.put(RestockOutcome.PAUSED, "stopped at the production station, resume it there");
        makeReasons.put(RestockOutcome.ORDERS_BUSY, "too many production orders");
        makeReasons.put(RestockOutcome.NO_TANK_CRANE, "no crane has a Crane Fluid Tank");
        makeReasons.put(RestockOutcome.NO_FLUID_BAY, "no Fluid Bay takes it");
        makeReasons.put(RestockOutcome.NO_FLUID_INTAKE, "no Fluid Intake a tank crane reaches");
        makeReasons.put(RestockOutcome.NO_PATTERN, "no pattern makes it");
        makeReasons.put(RestockOutcome.WAITING_FOR_INGREDIENTS, "ingredients are missing");
        makeReasons.put(RestockOutcome.WAITING_FOR_FLUID, "a fluid is missing");
        makeReasons.put(RestockOutcome.STATION_TOO_SMALL, "the station's buffer cannot hold one run");
        makeReasons.put(RestockOutcome.NO_ROOM, "a Stock Keeper maximum leaves no room");
        makeReasons.put(RestockOutcome.NO_FLUID_RETURN, "no fluid return at its station");
        if (!makeReasons.keySet().equals(WareworksLang.FLUID_MAKE_REASONS))
            throw new IllegalStateException("fluid make reasons without a text: " + WareworksLang.FLUID_MAKE_REASONS);
        makeReasons.forEach((outcome, text) -> lang.accept(WareworksLang.key(WareworksLang.fluidMakeReasonKey(outcome)),
                text));
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_TANK_ALREADY_FITTED),
                "This output already has a stock tank");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_TANK_WRONG_FLUID),
                "The tank holds %1$s; the filter asks for %2$s");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_TANK_UNUSABLE),
                "No bucket holds %1$s, so this output cannot ask for it");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_AMOUNT), "Amount per pulse");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_AMOUNT_ROW_ONES), "\u00d71 mB");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_AMOUNT_ROW_QUARTERS), "\u00d725 mB");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_AMOUNT_ROW_HUNDREDS), "\u00d7100 mB");
        // The filter slot's hold board of a fluid output: whether a pulse the stock cannot serve may start production.
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_MAKE_BOARD), "When the stock has none");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_MAKE_STOCK_ONLY), "From stock only");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_MAKE_OR_MAKE), "From stock, else make it");
        lang.accept(WareworksLang.key(WareworksLang.FLUID_OUTPUT_MAKE_TIP), "Hold use: from stock or make it");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_PATTERNS), "Patterns: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_NO_PATTERNS), "No patterns set");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_ORDERS), "Production orders: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_NO_ORDERS), "No production order");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_STATE), "Order: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_MISSING), "Ingredients still to fetch: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_AWAITED), "Waiting for results: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_STATIONS), "Production stations: %1$s");
        // The Warehouse Crafter Feeder (issue #34, ADR-067): the station's two lines about it, the feeder's own
        // goggles, and one line per status. Every status is generated, so none can resolve to a raw key. The blocked
        // ones say what is wrong in the words a player fixes it with; the goggles show them in gold.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FEEDER), "Crafter Feeder at the back");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_REFUSED), "Patterns the feeder skips: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_PATTERNS),
                "Patterns with a fluid: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_HELD),
                "Filled containers left in the buffer: %1$s (take them out)");
        // Issue #82: a fluid order's progress, and where its made fluid has to go while none has arrived.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_PROGRESS), "Making %1$s: %2$s of %3$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_RESULT_HINT),
                "The made fluid must reach a Fluid Intake:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_RESULT_ROUTE),
                "spout into an Item Drain, pump it into the intake");
        // The station's own tank (issue #70, ADR-093): one row per compartment, with the faces it is pumped out at.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATION_TANK),
                "Tank %1$s: %2$s %3$s / %4$s mB, pumped out %5$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATION_TANK_EMPTY), "Tank %1$s: empty");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATION_TANK_LEFTOVER),
                "left over: the next order of this fluid uses it first");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATION_TANK_FACES_ALL), "on every side but the aisle");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATION_TANK_FACES_BACK_BOTTOM), "at the back and bottom");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATION_TANK_FACES_SIDES_TOP),
                "at the left, right and top");
        // Patterns with ingredients but no result (issue #62).
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_NO_RESULT), "Pattern %1$s has no result");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_NO_RESULTS), "Patterns without a result: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRAFTER_FEEDER), "Crafter Feeder:");
        // Count last, with no plural noun after it: the count reaches 1 on every order's last run.
        lang.accept(WareworksLang.key(WareworksLang.CRAFTER_FEEDER_FEEDING), "Crafting %1$s \u00b7 runs left: %2$s");
        for (FeederStatus status : FeederStatus.values()) {
            lang.accept(WareworksLang.key(status.langKey()), switch (status) {
                case IDLE -> "Waiting for a delivered order";
                case FEEDING -> "Crafting";
                case NO_STATION -> "Not on the back of a production station";
                case TWO_STATIONS -> "Touches two production stations";
                case NO_WAREHOUSE -> "The station is in no warehouse";
                case NO_CRAFTER -> "No Crafter in front";
                case NO_OUTPUT -> "Nothing takes the Crafter's output";
                case OUTPUT_FULL -> "The Crafter's output is full";
                case NO_ROTATION -> "Needs rotation";
                case GRID_NOT_EMPTY -> "Empty the Crafter to start";
                case GRID_DISTURBED -> "The Crafter's grid was changed by hand";
                case EXTERNAL_SIGNAL -> "Something else powers the Crafter";
                case MISSING_INGREDIENTS -> "Ingredients are missing from the station";
                case CRAFT_FAILED -> "The Crafter did not craft";
                case RECIPE_CHANGED -> "The recipe no longer fits the pattern";
                case FILTER_ITEM_REFUSED -> "The Crafter refuses an item the filter allowed";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_RESUMED), "The warehouse makes %1$s again");
        // "Delivered and never came back" rather than "stayed in the machine": the number is what the crane dropped into
        // the *station*, and part of it may still be in the station's own buffer, which a player can empty by hand.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_RESUMED_LOST),
                "The warehouse makes %1$s again; %2$s ingredient items were delivered and never came back");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_NOTHING_STOPPED),
                "Nothing this station makes is stopped");
        // A Recipe Selector station's hold (ADR-085, design §8): released only by a player, and only once the line is
        // empty where the warehouse can see it.
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_HOLD_RELEASED), "Station released: it goes on with %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_HOLD_REFUSED_BUFFER),
                "The station still holds %1$s. Empty it first");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_HOLD_REFUSED_RETURN),
                "Take %1$s out of the return input first: click it with an empty hand");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_TOOK_OUT), "Took %1$s out of the return input");
        // The Recipe Selector item and block (ADR-085, design §3.2, §3.3, §3.5): link, placement and return input.
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_LINKED_STATION), "Linked to production station %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_CLEARED), "Link cleared");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_NOT_LINKED),
                "Sneak-click a production station with the selector first");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_TOO_FAR),
                "The station is too far away (more than %1$s blocks)");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_STATION_MISSING),
                "There is no production station at %1$s any more");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_STATION_NOT_LOADED), "The station at %1$s is not loaded");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_NO_MACHINE),
                "Place it against a Mechanical Saw facing up or against a Basin");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_HORIZONTAL_SAW),
                "This saw cuts trees and has no recipe filter");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_PLACE_ON_BASIN),
                "Place it against the Basin below the %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_MACHINE_TAKEN),
                "This machine already has a Recipe Selector");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OPEN_ORDERS),
                "Finish or cancel the station's open orders first");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_FEEDER),
                "This station feeds a Crafter. A Recipe Selector is for saws and basins");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_SLIPS_ACTIVE),
                "This station sends recipe slips. Switch them off in its screen first");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_SELECTOR_PRESENT),
                "This station already has a Recipe Selector at %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_PLACED),
                "Recipe Selector placed: station %1$s now makes one recipe at a time. Bind its return input next");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_BOUND_RETURN_INPUT),
                "Warehouse Input bound as the return input of station %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OTHER_CONTROLLER),
                "This input belongs to another warehouse");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_INPUT_NOT_IN_WAREHOUSE),
                "This input is not part of the station's warehouse");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_INPUT_TAKEN),
                "This input already returns for another station");
        // The fluid return of a selector station (issue #91, ADR-099).
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_BOUND_FLUID_RETURN),
                "Fluid return bound for station %1$s; items still come back through its return input");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_BOUND_FLUID_RETURN_NEEDS_INPUT),
                "Fluid return bound for station %1$s; now bind a return input for items too");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_NOT_AN_INTAKE),
                "This is not a Fluid Intake of the station's warehouse");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_INTAKE_TAKEN),
                "This Fluid Intake already returns for another station");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_ENDER_INTAKE),
                "An Ender Recipe Selector's factory sends no fluid back: packages carry no fluid");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_ENGAGED),
                "An order of the station is in the machine. Wait until it is back");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_HOLD),
                "The station is stopped. Check its line and resume it first");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_NOT_ALLOWED), "You cannot use that block");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_TOOLTIP_STATION), "Station: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_TOOLTIP_UNLINKED),
                "Not linked: sneak-click a production station");
        tooltip(lang, "block.wareworks.recipe_selector",
                "Sets the recipe of a _Mechanical Saw_ or a _Basin_ for each order of a _Production Station_, so one "
                        + "machine makes several products in turn. Sneak-place another one on a _brass funnel_ or a "
                        + "_Smart Fluid Pipe_: it sets that filter to what the station makes.",
                "When the machine holds a filter item",
                "The selector never overwrites it and waits: take the _filter item_ out first.");
        // The Ender Recipe Selector and the recipe slip (ADR-085, design §3.2, §3.4, §7, §8, §12).
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_LINKED_MACHINE), "Linked to %1$s at %2$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_SLIPS_ON),
                "Station %1$s now puts a recipe slip into every package and makes one recipe at a time");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_NEEDS_MACHINE_LINK),
                "Sneak-click the saw or basin at the factory first");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_NEEDS_PACKAGER),
                "Place it on the factory's unpacking Packager");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_SNEAK_TO_PLACE), "Sneak to place it on the Packager");
        // Output selectors on funnels and Smart Fluid Pipes (issue #88, ADR-101).
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_SNEAK_TO_PLACE_OUTLET),
                "Sneak to place it on the funnel or pipe");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OUTLET_NOT_FILTERING),
                "An andesite funnel has no filter: use a brass funnel");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OUTLET_NO_MACHINE),
                "Place the selector on the station's machine first");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OUTLET_LIMIT),
                "This station already has %1$s output selectors");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_ENDER_OUTLET),
                "An Ender Recipe Selector cannot drive a funnel or pipe");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OUTLET_BLOCKS_SPOUT),
                "This would block the Basin's spout");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OUTLET_FEEDS_MACHINE),
                "This funnel feeds the machine");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OUTLET_TAKEN),
                "This funnel or pipe already has a Recipe Selector");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_PLACED_OUTLET),
                "Output selector placed for the station at %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_GOGGLES_OUTLET_ROLE), "Output selector: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_GOGGLES_OUTLET_CLOSED),
                "Closed: nothing of this line passes here");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_GOGGLES_OUTLET_COUNT), "Output selectors: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OTHER_CHUNK),
                "Place it so that it is in the same chunk as the Packager");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_PACKAGER_TAKEN),
                "This Packager already has an Ender Recipe Selector");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_MACHINE_TOO_FAR),
                "The linked machine is too far away (more than %1$s blocks)");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_RELINKED), "Recipe Selector now sets %1$s at %2$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_LATCH_CLEARED),
                "Recipe Selector accepts slips from any station again");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_HOLD_REFUSED_PACKAGER),
                "A package of this station is still in %1$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_HOLD_REFUSED_PORT),
                "A package of this station is still in %1$s next to its Packager");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_TOOLTIP_MACHINE), "Machine: %1$s at %2$s");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_TOOLTIP_NO_MACHINE),
                "No machine: sneak-click the factory's saw or basin");
        lang.accept(WareworksLang.key(WareworksLang.RECIPE_SLIP_TOOLTIP), "Recipe slip: %1$s");
        // What a Recipe Selector last did, or why it refused a package (RecipeSelectorStatus#langKey).
        lang.accept(WareworksLang.key("gui.recipe_selector.status.idle"), "Waiting for its station");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.set"), "Filter set");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.set_back"), "Filter changed by hand and set back");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.no_link"), "Not linked to a station");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.station_missing"), "Station missing");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.station_not_loaded"), "Station not loaded");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.station_switched_off"),
                "The station switched its Recipe Selector off");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.no_machine"), "No saw or basin to set");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.machine_not_loaded"), "Machine not loaded");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.filter_item"),
                "A filter item in the machine blocks the Recipe Selector");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.filter_refused"), "The machine refused the recipe");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.contested"),
                "Two Recipe Selectors write this machine's recipe");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.waiting_for_slip"),
                "Waiting for a package with a recipe slip");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.cannot_make"),
                "The machine cannot make %1$s from this package");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.no_packager"), "Not on an unpacking Packager");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.foreign_slip"),
                "Package from station %1$s: this selector serves %2$s");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.stale_slip"),
                "Old package from %1$s: take it out of the port");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.waits_for_empty_line"),
                "Waits until the machine and %1$s are empty");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.port_bypass"),
                "A package port here also fills another inventory and bypasses the selector");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.no_veto"),
                "Another mod handles this Packager: packages are not checked");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.failed"), "Check failed: the package was refused");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.waits_for_machine_selector"),
                "Waits for the selector on the station's machine");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.no_outlet"), "No brass funnel or Smart Fluid Pipe");
        lang.accept(WareworksLang.key("gui.recipe_selector.status.blocks_spout"),
                "This Recipe Selector blocks the Basin's spout");
        // An output selector's own wording where the machine's text names "the machine" (SelectorRole#statusKey).
        lang.accept(WareworksLang.key(SelectorRole.OUTLET_STATUS_NOT_LOADED), "The funnel or pipe is not loaded");
        lang.accept(WareworksLang.key(SelectorRole.OUTLET_STATUS_FILTER_ITEM),
                "A filter item in the funnel or pipe blocks the Recipe Selector");
        lang.accept(WareworksLang.key(SelectorRole.OUTLET_STATUS_CONTESTED), "Something else sets this filter too");
        // Stage 5 of ADR-085: the station screen row, order waits, pattern checks and goggles.
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_SWITCHED_OFF),
                "Recipe Selector switched off: the station makes its orders as they come again");
        lang.accept(WareworksLang.key(WareworksLang.SELECTOR_SLIPS_OFF),
                "Recipe slips switched off: the station's packages carry none any more");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_ROW_LOCAL), "Recipe Selector set to %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_ROW_SLIPS), "Recipe slips on: making %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_NOTHING_YET), "nothing yet");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_ROW_MISSING),
                "Recipe Selector missing: place one or switch it off");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_HOLD), "Held: check the line, then click here");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_SWITCH_OFF), "Switch the Recipe Selector off");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_SWITCH_OFF_SLIPS), "Switch recipe slips off");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_SWITCH_OFF_ENGAGED),
                "Not while an order is in the machine");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_AT), "Recipe Selector at %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_MACHINE), "Machine: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_RETURN_INPUT), "Return input at %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_SWITCHES), "Switched %1$s times");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_UNTRUSTED),
                "The next switch sends one run first to check the factory");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_HOLD_LOST),
                "An order for %1$s ended with ingredients in the line");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_HOLD_RETURN),
                "%1$s came back through the return input");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_HOLD_TAKE_OUT),
                "Click the return input with an empty hand to take it out");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_HOLD_HINT),
                "Check the line, then click this row or sneak-click the station");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_FLUID_NO_RETURN),
                "Bind a Fluid Intake with the Recipe Selector: this pattern makes a fluid");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_SELECTOR_CHECK_SKIPPED),
                "The warehouse never orders this pattern at this station");
        lang.accept(WareworksLang.key("gui.production.selector.check.no_recipe"),
                "%1$s: no recipe makes this from these ingredients");
        lang.accept(WareworksLang.key("gui.production.selector.check.wrong_count"),
                "%1$s: write the pattern as one recipe run: the amounts differ");
        lang.accept(WareworksLang.key("gui.production.selector.check.chance"), "%1$s: makes this only by chance");
        lang.accept(WareworksLang.key("gui.production.selector.check.ambiguous"),
                "%1$s: several recipes make this in different amounts");
        lang.accept(WareworksLang.key("gui.production.selector.check.stonecutting_off"),
                "Stonecutting on saws is switched off on this server");
        lang.accept(WareworksLang.key("gui.production.selector.check.fluid"),
                "This recipe makes an item and a fluid, or more fluids than a pattern can hold");
        lang.accept(WareworksLang.key("gui.production.selector.check.fluid_mismatch"),
                "%1$s: the recipe takes other fluids or amounts than the pattern's fluid cells");
        lang.accept(WareworksLang.key("gui.production.selector.check.fluid_far"),
                "A far factory is served by packages: they carry no fluid");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.probe_one_run"),
                "First run alone: checks the factory's selector");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.behind"), "Waits for its turn: %1$s first");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.line_busy"),
                "Waits until the %1$s results are back");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.probe_behind"), "Waits for the first run of %1$s");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.hold"),
                "Held: an order ended with ingredients in the line. Check it, then sneak-click the station");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.hold_unexpected"),
                "Held: %1$s came back through the return input. Click the input with an empty hand to take it out, "
                        + "then sneak-click the station");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.buffer_not_empty"),
                "Waits for the station to empty");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.crane_inbound"), "Waits for the crane's last trip");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.packager_busy"),
                "Waits for the Packager to send its package");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.switching"), "Setting the machine's recipe");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.arming"), "Setting the machine's recipe");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.no_selector"), "Recipe Selector missing");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.selector_not_loaded"), "Recipe Selector not loaded");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.no_machine"),
                "No saw or basin at the Recipe Selector");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.machine_not_loaded"), "Machine not loaded");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.machine_busy"),
                "Waits for the machine to run empty");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.filter_item"),
                "A filter item in the machine blocks the Recipe Selector");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.filter_refused"), "The machine refused the recipe");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.contested"),
                "Two Recipe Selectors write this machine's recipe");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.no_packager"),
                "Recipe slips need a Packager on the station");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.packager_linked"),
                "The Packager is linked to a network: slips would be lost");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.feeder_attached"),
                "A Crafter Feeder and a Recipe Selector cannot share a station");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.no_return_input"),
                "Bind a return input: sneak-click a Warehouse Input with the selector");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.return_input_missing"),
                "The return input is missing or not loaded");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.no_fluid_return"),
                "Waits for a fluid return: bind a Fluid Intake with the Recipe Selector");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.fluid_return_missing"),
                "Its Fluid Intake is unloaded or gone");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.fluid_no_bucket"),
                "The selector cannot set this fluid; cancel the order");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.outlet_not_loaded"),
                "An output selector is not loaded");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.outlet_missing"),
                "An output selector has no funnel or pipe");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.outlet_filter_item"),
                "A filter item is in an output funnel or pipe");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.outlet_contested"),
                "Something else sets an output filter");
        lang.accept(WareworksLang.key("gui.terminal.order.selector.outlet_blocks_spout"),
                "An output selector blocks the Basin's spout");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_LOCAL),
                "Recipe Selector: one recipe at a time");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_SLIPS),
                "Recipe slips: one recipe at a time");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_MAKING), "Now making: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_WAITING),
                "Orders waiting for their turn: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_HOLD),
                "Held: check the line, then sneak-click the station");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN), "Fluid return: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN_NONE),
                "Fluid return: none, bind a Fluid Intake with the Recipe Selector");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN_NOT_READY),
                "Fluid return %1$s: its Fluid Intake is unloaded or gone");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_RECIPE_SELECTOR), "Recipe Selector:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_ENDER_RECIPE_SELECTOR), "Ender Recipe Selector:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_STATION), "Station: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_MACHINE), "Machine: %1$s at %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_FILTER), "Filter now: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_FILTER_NONE), "No filter set");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_LAST_SLIP),
                "Last slip: %1$s from %2$s, %3$s s ago");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_BOXES), "Packages: %1$s with slip, %2$s without");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_REFUSED), "Refused: %1$s × %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_LATCH), "Serves station %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_SET_BACKS), "Hand changes set back: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SELECTOR_HEAT_HINT),
                "Heated recipes need a lit Blaze Burner below: not checked");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.cannot_make"), "cannot make it");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.foreign_slip"), "other station");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.stale_slip"), "old package");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.waits_for_empty_line"), "line not empty");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.no_machine"), "no machine");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.machine_not_loaded"), "machine not loaded");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.filter_item"), "filter item");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.filter_refused"), "filter refused");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.contested"), "two selectors");
        lang.accept(WareworksLang.key("gui.goggles.selector_reason.failed"), "error");
        tooltip(lang, "block.wareworks.ender_recipe_selector",
                "For a factory far away: sets the machine's recipe from the _recipe slip_ of each package its _Packager_ unpacks.",
                "When a package is for another product",
                "It _waits_ in its port until the machine has run empty.");
        // The safety stop where the machine is (M20, issue #4, ADR-032): the goggle line, the screen's own row and the
        // sentence that says how to lift it. "Stopped" rather than "paused", because a player stopped nothing here.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_STOPPED), "Stopped products: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_RESUME_HINT),
                "Sneak-click the station to make them again");
        // The row is one of the window's fixed 216 px rows and it leads with the item's name, so everything after the
        // name is what a long name pushes off the end. "Stopped: %1$s products. Click to make them again" measured 233
        // px with no name in it at all, and the German sentence 313; the short form leaves the name its room in both.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_STOPPED_LINE),
                "Stopped: %1$s - click to resume");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_STOPPED_LINE_MANY),
                "Stopped: %1$s products - click to resume");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_STOPPED_ITEM), "%1$s: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STOCK_RULES), "Stock rules: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_RULES_BELOW_MINIMUM), "Below minimum: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_RULES_AT_MAXIMUM), "At maximum: %1$s");
        // M21 (issue #1, ADR-034): the home point says what it is doing in one sentence, and every way it can fail to
        // be used has its own — a player who placed a block and sees nothing happen must be able to read why.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_HOME_POINT), "Warehouse Home Point:");
        // Issue #64: what the goggles say about a crane door stack, the same on every block of it.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_DOOR), "Crane Door:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_DOOR_TOO_LOW),
                "Door height %1$s, crane needs %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_DOOR_HIGH_ENOUGH),
                "Door height %1$s, enough for the cranes that came by");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_DOOR_NO_CRANE_SEEN),
                "No crane has come by since it was loaded");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_DOOR_BRANCH),
                "A rail joins the sill from the side: the door does not close it");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_DOOR_NO_SILL),
                "No sill: the rail level is not sealed");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_DOOR_NO_RAIL), "No rail below: it stays closed");
        for (HomePointStatus status : HomePointStatus.values()) {
            lang.accept(WareworksLang.key(status.langKey()), switch (status) {
                case NO_WAREHOUSE -> "Not part of a warehouse";
                case SERVING -> "The stacker crane waits here";
                case SECOND -> "Without effect: this warehouse already has a home point";
                case UNREACHABLE -> "Without effect: the crane cannot drive here";
                case SINGLE_AISLE -> "Without effect: on one aisle the crane waits where it is";
                case SWITCHED_OFF -> "Without effect: this server switched returning home off";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_STOCK_KEEPER), "Warehouse Stock Keeper:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_RULES), "Rules: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_NO_RULES), "No rules set");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_NO_WAREHOUSE), "Not part of a warehouse");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_BELOW_MINIMUM), "Below minimum: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_AT_MAXIMUM), "At maximum: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_AT_RESERVE), "Down to the reserve: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_ORDERING), "Being made now: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_WAITING),
                "Waiting for ingredients: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_PAUSED),
                "Paused after a lost batch: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_PAUSED_HINT),
                "Check the machine, then open the rule and click its mark to resume");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_WITHOUT_EFFECT), "Without effect: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_KEEPER_SATISFIED), "Everything within its limits");
        for (ProductionOrderState state : ProductionOrderState.values()) {
            lang.accept(WareworksLang.key(state.langKey()), switch (state) {
                case WAITING_FOR_INGREDIENTS -> "waiting for ingredients";
                // Short on purpose: an order line names the item and this state side by side, in a 216 pixel row
                // (§3.4.2). "ingredients delivered to the machine" left a long item name no room at all.
                case DELIVERED -> "at the machine";
                case WAITING_FOR_RESULT -> "waiting for the result";
                case COMPLETE -> "complete";
                case TIMED_OUT -> "timed out";
                case CANCELLED -> "cancelled";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_STATION_MISALIGNED_HINT), "Turn the opening towards the aisle");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_TERMINAL_MISALIGNED_HINT),
                "Turn the screen away from the aisle with the wrench");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BUFFER), "Buffer:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PENDING_REQUESTS), "Items requested: %1$s (requests: %2$s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_NO_PENDING_REQUEST), "No pending request");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_LAST_REJECTION), "Last request refused: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_REQUESTS_FILL), "(filled from the fluid bays)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_FILL_NO_EMPTIES),
                "The warehouse has the fluid and no empty container");
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_REQUEST_FILTER), "Requested Item");
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_REQUEST_AMOUNT), "Requested Amount");
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_ACCEPT_FILTER), "Accepted Item");
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_COLLECT_FILTER), "Collected Item");
        // The same board in the accepting direction, where the amount column means nothing and only the rows do: the
        // title therefore names what it really sets there, in the words the goggles use ("Redstone: While powered").
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_PORT_BOARD), "Redstone Behaviour");
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_PORT_RANK), "Port Direction");
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_PORT_REDSTONE_TIP), "Hold to set when the port acts");
        // The same tip on a requesting port, where the column is the amount too: naming only one of the two settings is
        // what Create's own "Hold to set amount" did, and it is the amount every pre-M17 world was built on.
        lang.accept(WareworksLang.key(WareworksLang.OUTPUT_REQUEST_AMOUNT_TIP),
                "Hold to set the amount and when the port acts");
        for (PortRedstone mode : PortRedstone.values()) {
            lang.accept(WareworksLang.key(mode.langKey()), switch (mode) {
                case PULSE -> "On a pulse";
                case WHILE_POWERED -> "While powered";
                case UNLESS_POWERED -> "Unless powered";
            });
        }
        lang.accept(WareworksLang.key(PortSettings.rowLangKey(PortSettings.REQUEST_ROW)), "Request");
        lang.accept(WareworksLang.key(PortSettings.rowLangKey(PortSettings.OVERFLOW_ROW)), "Overflow — after storage");
        lang.accept(WareworksLang.key(PortSettings.rowLangKey(PortSettings.DIVERSION_ROW)),
                "Diversion — before storage");
        // The fourth row, whose column means nothing at all (M18, issue #13): the only row that turns the port around.
        lang.accept(WareworksLang.key(PortSettings.rowLangKey(PortSettings.COLLECT_ROW)),
                "Collect — out of a machine");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_REDSTONE), "Redstone: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_ACTIVE), "Active");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_WAITING), "Waiting for a signal");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_OVERFLOW), "Port: overflow (%1$s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_DIVERSION), "Port: diversion (%1$s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_ACCEPTS), "Accepts: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_ACCEPTS_ANY), "Any item");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_EXPORTED), "Handed over: %1$s");
        // The collect direction (M18, issue #13). No rank line: a collecting port has no magnitude at all.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_COLLECTING), "Port: collects into the warehouse");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_COLLECTS), "Collects: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_COLLECT_READY), "Ready: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_COLLECTED), "Collected: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_NO_INVENTORY), "No inventory behind the port");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_COLLECT_OWN_STORAGE),
                "This inventory is already a storage location");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_COLLECT_REFUSED), "Not fetched: %1$s");
        // The input's own answer to "why do my items wait here" (issue #53), with the same reason texts.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_NOT_STORED), "Not stored:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_ONE_TYPE_HINT),
                "Each rack bay holds one item type: add bays or a chest");
        // Issue #54: a maximum only refuses; the overflow is what takes the surplus away.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_AT_MAXIMUM_OVERFLOW_HINT),
                "An accepting Warehouse Output with a negative rank takes the surplus");
        // Packages at the out door (M26, issue #18). "Packager" and "logistics network" are Create's own names for
        // the blocks a player holds, so these lines speak of them exactly as the game does.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_PACKAGE_HANDOVER), "Hands over as a package");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_PACKAGE_ADDRESS), "Addressed to: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_PACKAGE_NO_ADDRESS),
                "No address — hang a sign on the Packager");
        // The one failure nothing else in the game diagnoses, so the longest line of the feature earns its words.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_PACKAGER_LINKED),
                "The Packager is linked to a logistics network and ignores redstone");
        // The door that may stand still with a box nobody takes (M27). It says what was seen and asks, because a taker
        // that works can be slower than the wait it is reported after (a belt funnel waits while its belt is busy).
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_BOX_WAITING),
                "A box has been waiting at the Packager: is anything taking it?");
        // Packages at the in door (M26, issue #18). The refusal names both numbers, because the cliff is the pair:
        // Create consumes a package whole, so a package of three stacks needs room for all three at once. Both counts
        // come last in their phrase, because 1 is an ordinary value for either and no plural may disagree with it.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_PACKAGE_UNPACKING), "Takes packages apart");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_PACKAGES_OPENED), "Packages opened: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_PACKAGE_REFUSED),
                "Last package refused: stacks in it %1$s, free slots %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_STATUS), "Status: %1$s");
        for (CranePhase phase : CranePhase.values()) {
            lang.accept(WareworksLang.key(WareworksLang.cranePhaseKey(phase)), switch (phase) {
                case IDLE -> "Waiting for a job";
                case TRAVEL_TO_SOURCE -> "Travelling to the source";
                case EXTEND_SOURCE -> "Reaching into the source";
                case PICK -> "Picking up items";
                case RETRACT_SOURCE -> "Retracting from the source";
                case TRAVEL_TO_TARGET -> "Travelling to the target";
                case EXTEND_TARGET -> "Reaching into the target";
                case DROP -> "Dropping off items";
                case RETRACT_TARGET -> "Retracting from the target";
                case COMPLETE -> "Job complete";
                case REROUTE -> "Looking for another target";
                case HOLDING -> "Holding items, no target found";
                case WAITING_FOR_TARGET -> "Waiting for space at the output";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_PAUSED), "Paused: %1$s");
        for (CranePauseReason reason : CranePauseReason.values()) {
            if (reason == CranePauseReason.NONE)
                continue;
            lang.accept(WareworksLang.key(reason.langKey()), switch (reason) {
                case NO_ROTATION -> "no rotation";
                case OVERSTRESSED -> "overstressed";
                case CHUNK_NOT_LOADED -> "area not loaded";
                case SPEED_FACTOR_ZERO -> "a crane speed factor is 0 in the server config";
                case NONE -> throw new IllegalStateException("skipped above");
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_STORE), "Storing %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_RETRIEVE), "Retrieving %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_HAND_OVER), "Handing over %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_COLLECT), "Collecting %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_FILL), "Filling %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_RELOCATE), "Relocating %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_POUR), "Pouring %1$s %2$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_JOB_TAKE_IN), "Taking in %1$s %2$s mB");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_ROUTE), "From %1$s to %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_HOLDING), "Holding:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_HEAD_EMPTY), "Grabber empty");
        // The crane's throughput (M25, issue #16, ADR-039). GOGGLES_PERCENT is the only value in the whole mod with a
        // percent sign in it, which is why every share goes through it instead of writing the sign five times.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PERCENT), "%1$s%%");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_BUSY), "Busy: %1$s of the last minute");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_BUSY_PARTIAL), "Busy: %1$s of the last %2$s s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_BLOCKED), "Blocked: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_BREAKDOWN), "Travel %1$s · at the rack %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_BREAKDOWN_TURNING),
                "Travel %1$s · turning %2$s (%3$s corners) · at the rack %4$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_CRANE_TRIPS), "Trips: %1$s · items: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_LAST_PLAN), "Last planning: %1$s");
        for (NoJobReason reason : NoJobReason.values()) {
            lang.accept(WareworksLang.key(WareworksLang.noJobReasonKey(reason)), switch (reason) {
                // No origin is named in these four (M18 review): a collecting port reports the same three of them as a
                // warehouse input, and a collect-only aisle need not contain an input at all.
                case AWAITED_AS_ITEM -> "awaited as an item: needs shelf room, not a Fluid Bay";
                case WAREHOUSE_FULL -> "no storage location accepts these items";
                case NO_MATCHING_FILTER -> "no storage location takes these items, whatever room it has";
                case NO_LOCATION_FOR_TYPE -> "no free place for this item type";
                case PACKAGE_BAY_NEEDS_FILTER -> "boxes need a rack bay with a Package Filter or a chest";
                case PORT_FULL -> "an accepting port was the only place left for these items and it is full";
                case AT_MAXIMUM -> "a stock rule for these items is at its maximum";
                case OUTPUT_FULL -> "an output is full";
                case PRODUCTION_FULL -> "a production station cannot take more ingredients";
                case NOT_IN_STOCK -> "a requested item is not in stock";
                case NO_EMPTY_CONTAINERS -> "no empty containers in stock";
                case NO_TANK_CRANE -> "no crane with a fluid tank can serve this fluid line";
                case STATION_TANK_BOUND -> "both station tank compartments hold other fluids; pump one empty";
                case LOCATION_UNAVAILABLE -> "an output station is not loaded or no longer there";
                case UNREACHABLE -> "the crane cannot drive to the aisle these items belong on";
                case BUDGET_EXHAUSTED -> "still searching";
                case COLLECT_SOURCE_EMPTY -> "a machine hands out nothing its port may fetch";
                case NO_WORK -> "nothing to do";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_SEARCH), "Search items");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_SORT), "Sorting: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_SORT_NEXT), "Click: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_SORT_NO_HISTORY),
                "nothing requested yet, so amounts decide");
        // One short label per order and one sentence that says what it does: the label sits beside the icon and has to
        // fit the terminal's row, the sentence is where a cycling button explains itself (M24, issue #17).
        for (TerminalSort sort : TerminalSort.values()) {
            lang.accept(WareworksLang.key(sort.langKey()), switch (sort) {
                case AMOUNT -> "most available first";
                case USED -> "most used first";
                case NAME -> "by name";
            });
            lang.accept(WareworksLang.key(sort.detailKey()), switch (sort) {
                // "warehouse", not "aisle": the list is the controller's stock index, which spans every aisle of the
                // warehouse since M22, and every other string of this screen says so (M24 review fix). The wording is
                // the short one because "what the warehouse holds most of comes first" measures 233 px against the
                // window's own 216 (WarehouseTerminalScreen#sortTooltipFits).
                case AMOUNT -> "what the warehouse has most of first";
                case USED -> "what you request most often comes first";
                case NAME -> "alphabetical, to find an item you know";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_ONLY_IN_STOCK), "Showing only what is available");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_SHOW_ALL), "Showing everything the warehouse holds");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_AMOUNT_HINT),
                "Click an item for this amount, Shift for a stack, Ctrl for everything, Alt to skip the question");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_EMPTY), "The warehouse holds no items");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_NO_MATCH), "No item matches the search");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LOADING), "Reading the stock...");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_NO_AISLE), "Not part of a warehouse");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRANE), "Crane: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_NO_CRANE), "No stacker crane");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_WAITING), "Waiting for %1$s, delivered %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_REQUESTED), "Requested %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_REQUESTED_MERGED),
                "Requested %1$s x%2$s, waiting for %3$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_REFUSED), "Request refused: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_STORED), "In stock: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_AVAILABLE), "Available: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_RESERVED), "Promised to other requests: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_RULE), "Stock rule: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_RULE_RESERVED), "Kept back from automation: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_RULE_MAXIMUM), "Stored at most: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_BELOW_RESERVE), "Your request goes below the reserve");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_TITLE), "Are you sure?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_RESERVE),
                "This takes %1$s of the %2$s items held in reserve.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_MAXIMUM),
                "%1$s of the %2$s items this makes cannot be stored: the maximum is %3$s.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_INGREDIENT),
                "Making it takes %1$s of the %2$s reserved %3$s.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_CHANGED),
                "The warehouse has changed since you were asked:");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_YES), "Confirm");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_NO), "Cancel");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_SKIP),
                "Hold Alt while clicking to skip this question");
        // A portion of a clipboard order raised this one, not a click: it has to say which item it is about, and that
        // machines would be started for it (M23 review fix).
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_LIST_ITEM), "From the clipboard list: %1$s %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CONFIRM_PRODUCE),
                "Making it starts a production order; %1$s would be made in total.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_BUFFER), "Delivered here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_NOT_SHOWN), "+%1$s not shown");
        // Package doors (M27, issue #18, ADR-065): what a door row says. The state words are short on purpose, because a
        // row also has to hold the door's name; what to do about each state is said once, in the door's detail line.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_HERE), "Here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_UNNAMED), "Door %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_MORE), "+%1$s more");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_UNCHECKED), "More outputs were not checked");
        for (DoorState state : DoorState.values()) {
            state.langKey().ifPresent(key -> lang.accept(WareworksLang.key(key), switch (state) {
                case READY -> throw new IllegalStateException("a ready door names its rack address, not a state");
                case NO_ADDRESS -> "no address";
                case PORT_FULL -> "port full";
                case BOX_WAITING -> "box waiting";
                case IGNORES_REDSTONE -> "ignores redstone";
                case NOT_LOADED -> "not loaded";
                case PLAIN_PORT -> "no Packager";
                case STRIPS_ADDRESS -> "no sign";
            }));
            // What to do about the state, said once, in the chosen door's detail line of the button's tooltip.
            state.detailKey().ifPresent(key -> lang.accept(WareworksLang.key(key), switch (state) {
                case READY -> throw new IllegalStateException("a ready door needs no advice");
                case NO_ADDRESS -> "No sign: the box leaves unaddressed";
                case PORT_FULL -> "Full: is the Packager running?";
                case BOX_WAITING -> "A box waits: is anything taking it?";
                case IGNORES_REDSTONE -> "Stock Link: the door never sends";
                case NOT_LOADED -> "Not loaded: come closer to choose it";
                case PLAIN_PORT -> "No Packager: the box leaves as it is";
                case STRIPS_ADDRESS -> "No sign: it would erase the address";
            }));
        }
        // The screen's door choice (M27): one button left of the inventory, a gold label in the title row while a door
        // is chosen, a line on the stock cells and in the question, and the status row's answers naming the door.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_TITLE), "Deliver to: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_HINT), "Click: next door, right-click: here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_INDICATOR), "→ %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_CELL), "A click sends it to %1$s");
        // Short frames, because a door answer names an item and a door in one row: "to" says where it goes, and the
        // two names keep 156 px between them at the widest numbers (83 beside a production order's count).
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_REQUESTED), "%1$s x%2$s to %3$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_PRODUCING), "%1$s x%2$s to %3$s, making %4$s");
        // An accepted door click whose chain was refused: the chain's own sentence, behind the door it was for.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_SHORTFALL), "To %1$s: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_STANDING), "%1$s: waiting for %2$s, delivered %3$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_STANDING_SHORT), "%1$s: waiting for %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_UNAVAILABLE), "Door unavailable: clicks deliver here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_REFUSED_FULL),
                "that door waits for too many item types");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_LIST_HERE), "A list always comes here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_FETCH_HERE), "The ingredients always come here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_DOOR_CONFIRM), "Goes to %1$s");
        // Asking the warehouse for a fluid (M31, issue #21, ADR-073): the fluid cells, the fluid question and the fill
        // request's order line.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_AMOUNT), "%1$s mB (%2$s)");
        lang.accept(WareworksLang.key(WareworksLang.BUCKET_FORMAT_BUCKETS), "%1$s buckets");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_STORED), "Stored: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_AVAILABLE), "Available: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_FILLS), "Fills: %1$s (%2$s mB)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_ALL_PROMISED), "All of it is already promised");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_NO_EMPTIES), "No empty containers in stock");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_PIPE_HINT),
                "A pipe at the back of a fluid bay draws it off without containers");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_MAKE_HINT), "Click to have them made first (%1$s)");
        // A fluid a production pattern makes (issue #82, ADR-096): its cell, the offer to make it and its limit.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_MAKEABLE), "Can be made here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_NO_FLUID_MAKEABLE),
                "None in stock, but it can be made: click to order it");
        // Issue #91, R4: the keeper row's text; the fix (bind a Fluid Intake) is in the station's goggles and screen.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_NO_FLUID_RETURN), "Its station has no fluid return");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_MAKE_FLUID), "Make %1$s of %2$s first?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_MAKE_FLUID_ONLY), "Only %1$s can be made.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_AMOUNT_HINT),
                "Amount in buckets; Shift 16, Ctrl all");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_TITLE), "Fetch %1$s of %2$s?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_USES), "It will use:");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_PORTION), "%1$s × %2$s (%3$s mB each)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_TRIPS),
                "%1$s crane trips (%2$s at a time)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_ONLY), "Only %1$s can be served.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_NOT_ENOUGH_FLUID),
                "Not yet promised: %1$s.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_NOT_ENOUGH_CONTAINERS),
                "Empty containers in stock: %1$s.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_NO_CONTAINER_FITS),
                "No container holds %1$s; smallest: %2$s mB.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_STATION_ROOM),
                "The terminal takes %1$s at a time; the crane waits.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_FLUID_RESERVE),
                "Takes %1$s of the %2$s of %3$s in reserve.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_CONTAINER_RESERVE),
                "Takes %1$s of the %2$s %3$s in reserve.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_MAKE),
                "No empty containers. Make %1$s × %2$s first?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_MAKE_MORE),
                "Too few empty containers. Make %1$s × %2$s first?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_FETCH), "Fetch");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_MAKE_AND_FETCH), "Make and fetch");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_FLUID_QUESTION_CANCEL), "Cancel");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_ORDER_FILLING), "Filling from %1$s");
        // The clipboard order (M23, issue #19): a whole list ordered at once, worked off in portions and ticked off on
        // the clipboard as it is delivered.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_TERMINAL_LIST),
                "Clipboard order: %1$s of %2$s entries (%3$s)");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_TERMINAL_LIST_LEFT), "Still to fetch: %1$s");
        // The craft order (issue #24, slice 2): the crafting panel's Fetch, one line of numbers while it is open.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_TERMINAL_CRAFT), "Crafting fetch: %1$s of %2$s (%3$s)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_LABEL), "Clipboard");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_SLOT),
                "A Schematicannon's checklist - the warehouse fetches unticked items and ticks off deliveries");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_EMPTY),
                "Put a clipboard in to order a whole list");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_FETCH), "Fetch the whole list");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_CANCEL), "Stop working the list off");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_RESUME), "Try the rest of the list again");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_ANSWER), "Answer the question about this list");
        // Short on purpose: the status line owns one 202 pixel row and has to hold four numbers plus the state
        // ({@code docs/warehouse-system.md} §3.4.2), so it names them instead of describing them.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_STATUS), "List %1$s/%2$s, %3$s left (%4$s)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_STATUS_DONE), "List done: %1$s/%2$s");
        // Count last, and no bare plural noun after a number that is commonly 1: these four sentences read "1 entries"
        // and "1 items" before the M23 review fix, and Minecraft's lang format has no plural selection.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TRUNCATED),
                "Entries not taken from the clipboard: %1$s");
        // The list question's table (issue #36): column words and status words are short on purpose, the name
        // column takes what they leave (ListTableLayout).
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_QUESTION_PARTIAL),
                "Fetch what there is (%1$s of %2$s)?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_QUESTION_WHOLE), "Fetch all of it (%1$s)?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_QUESTION_PARTIAL_MADE),
                "Fetch what there is (%1$s of %2$s, %3$s made)?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_QUESTION_WHOLE_MADE),
                "Fetch all of it (%1$s, %2$s made)?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_SUMMARY),
                "%1$s from stock, %2$s produced, %3$s missing");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_HEADER_ITEM), "Item");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_HEADER_WANTED), "Wanted");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_HEADER_STATUS), "Status");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_STATUS_AVAILABLE), "Available");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_STATUS_CRAFTED), "Crafted");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_STATUS_PARTLY), "Partly");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_STATUS_IMPOSSIBLE), "Not possible");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_DETAIL_AVAILABLE), "%1$s from stock");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_DETAIL_CRAFTED),
                "%1$s from stock, %2$s produced");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_DETAIL_PARTLY), "%1$s of %2$s: %3$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_REASON_NONE), "Not in stock");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_TOOLTIP_SPLIT),
                "%1$s from stock, %2$s produced, %3$s missing");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_TOOLTIP_MADE),
                "Machines make %1$s in whole runs");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_MISSING_TITLE), "Missing (%1$s)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_MISSING_ENTRIES), "Entries: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_MISSING_NEEDED_BY), "Needed by:");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_MISSING_ENTRY), "%1$s (%2$s)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LIST_TABLE_MISSING_MORE), "and %1$s more");
        // One word each, because this is a **column**, not a sentence: it is drawn inside the parentheses of
        // "List 4/9, 320 left (…)", and that frame already spends 152 of the status row's 216 px on three numbers
        // whose ceilings are config values (maxTerminalListEntries, maxTerminalRequestAmount). The phrases these used
        // to be ("waiting for your answer", "given up for now", 121 and 85 px against a 64 px column) were cut in
        // English and far worse in German. What a player is to *do* about the state is one hover away and in full on
        // the list button beside the row, whose icon and tooltip follow the very same state
        // (TERMINAL_LIST_ANSWER/RESUME), and in the clipboard's own slot tooltip.
        for (ListOrderState state : ListOrderState.values()) {
            lang.accept(WareworksLang.key(state.langKey()), switch (state) {
                case RUNNING -> "fetching";
                case ASKING -> "asking";
                case PARKED -> "paused";
                case DONE -> "done";
            });
        }
        for (TerminalListResult result : TerminalListResult.values()) {
            lang.accept(WareworksLang.key(result.langKey()), switch (result) {
                case STARTED -> "Working the list off";
                case ASKING -> "Please answer the question about this list";
                case ANSWERED -> "Carrying on with the list";
                case QUESTION -> "Here is the question about this list again";
                case DECLINED -> "The rest of the list is left for now";
                case RESUMED -> "Trying the rest of the list again";
                case CANCELLED -> "The list was given up";
                case NO_CLIPBOARD -> "Put a clipboard into the slot first";
                case EMPTY_LIST -> "This clipboard asks for nothing";
                case ALREADY_RUNNING -> "A list is already being worked off here";
                case NOT_RUNNING -> "No list is being worked off here";
                case NO_AISLE -> "This terminal is not part of a warehouse";
                case OUT_OF_REACH -> "You are too far away";
                case PACKAGE_MODE -> "Off in package mode";
            });
        }
        // Crafting at the terminal (M32, issue #24, ADR-059). The panel is 54 px wide, so it holds numbers and the one
        // title word; every sentence is a tooltip line or the status row and fits its 216 px in English and German
        // (TerminalCraftTextWidthTest). "Available" and not "in stock": the number is what a click could be granted,
        // the stock tooltip's own "Available" (TerminalCraftViewPayload.KeyView#available).
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_TITLE), "Crafting");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_TOGGLE), "Crafting grid");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_TOGGLE_HINT),
                "Craft by hand from what was delivered");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CLEAR), "Clear the grid");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_PER_CRAFT), "%1$s per craft, %2$s here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_AVAILABLE), "%1$s available");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_SHORT), "Only %1$s available, %2$s needed");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_MISSING),
                "None available, and nothing here makes it");
        // Issue #24, slice 3: an ingredient a production station of the aisle has a pattern for. The Fetch measures
        // the chain and asks before anything is made; the grid's own recipe is never made by the warehouse (ADR-059).
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_MAKEABLE), "Can be made here: Fetch asks first");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CELL_EMPTY),
                "Right-click a listed item, then click here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CELL_EMPTY_SHIFT),
                "Shift + right-click: into the next free cell");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CELL_CLEAR), "Right-click to clear");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_STOCK_HINT), "Right-click: into the crafting grid");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_READY), "Ready to craft: x%1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_ONCE), "Click: craft once");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_ALL), "Shift-click: craft all");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_PARTIAL), "Crafted %1$s x%2$s. %3$s");
        // The craft order (issue #24, slice 2): Fetch brings the grid's ingredients by crane, topped up against what
        // the buffer already holds. Where a line names an item, the name gives way first; the question's lines wrap.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_FETCH), "Fetch the ingredients for %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_TO_FETCH), "%1$s: %2$s to fetch");
        // The amount field counts result items, as everywhere else in the terminal (issue #33); the client rounds it
        // up to whole crafts, and every "x%2$s" of the panel about the grid's result is a number of result items. The
        // crafts line says what the rounding did, only for a recipe that makes more than one item; a label, because
        // the lang format has no plural selection.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_FETCH_HINT),
                "The amount field sets how many items");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CRAFTS), "Crafts: %1$s (%2$s each)");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_ANSWER), "Answer the question about this fetch");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_RESUME), "Try the rest of the fetch again");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CANCEL), "Stop fetching the ingredients");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CANCEL_MARK),
                "Click to give up; what arrived stays here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_PROGRESS), "Delivered: %1$s of %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_IN_FLIGHT), "On the way: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_GRID_LOCKED),
                "Cancel the fetch to change the recipe");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_DONE), "Delivered: click the result to craft");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_STATUS_RUNNING), "Fetching for %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_STATUS_ASKING),
                "Fetch for %1$s x%2$s: please answer");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_STATUS_PARKED), "Fetch for %1$s x%2$s is paused");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_CONFIRM_ITEM), "For the crafting grid: %1$s %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_QUESTION_TITLE),
                "Fetch the ingredients for %1$s x%2$s?");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_QUESTION_ROOM), "Only x%1$s of x%2$s fit here.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_QUESTION_STOCK),
                "Only x%1$s of x%2$s are available:");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_QUESTION_LINE),
                "%1$s: %2$s available, %3$s needed");
        // The chain offer (slice 3): what production makes first, and the fetch the racks alone could serve. The hint
        // is a line of its own, so neither line has to wrap with its number at the widest.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_QUESTION_MADE), "%1$s x%2$s will be made first.");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_QUESTION_WITHOUT), "Without making: x%1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_QUESTION_WITHOUT_HINT),
                "Set x%1$s to fetch only that.");
        // One sentence per way a craft click can end. The ones that name an item take it as %1$s; "crafted" takes the
        // result and the number of items made. A refusal that stops a Shift-click after some crafts stands after
        // TERMINAL_CRAFT_PARTIAL, so each is a whole sentence of its own.
        // The Fetch button's answers (issue #24, slice 2) follow the same rule: an item as %1$s, a number of result
        // items as %2$s (the client multiplies the server's crafts by the result's count, issue #33). Every one of
        // them fits the status row with the widest number (TerminalCraftTextWidthTest).
        // A recipe laid from a recipe viewer (slice 4) names its result as %1$s, like a craft does.
        for (TerminalCraftResult result : TerminalCraftResult.values()) {
            lang.accept(WareworksLang.key(result.langKey()), switch (result) {
                case CRAFTED -> "Crafted %1$s x%2$s";
                case NO_RECIPE -> "The grid makes nothing";
                case NOT_IN_BUFFER -> "Not enough %1$s here";
                case NO_ROOM -> "No room for %1$s";
                case LOCKED -> "You have not unlocked this recipe";
                case OUT_OF_REACH -> "You are too far away";
                case GRID_EMPTY -> "Lay a recipe first";
                case STARTED -> "Fetching for %1$s x%2$s";
                case ASKING -> "Answer the question about this fetch";
                case CHANGED -> "The warehouse changed in between";
                case NOTHING_TO_FETCH -> "Already here: click the result to craft";
                case NOT_ENOUGH -> "Can't fetch: not enough %1$s";
                case NO_ROOM_FOR_ONE -> "No room here for one more craft";
                case ALREADY_RUNNING -> "Already fetching ingredients here";
                case NO_AISLE -> "This terminal is not part of a warehouse";
                case ANSWERED -> "Carrying on with the fetch";
                case DECLINED -> "The rest of the fetch is left for now";
                case RESUMED -> "Trying the rest of the fetch again";
                case CANCELLED -> "The fetch was given up";
                case NOT_RUNNING -> "No ingredients are being fetched here";
                case LAID -> "Laid the recipe for %1$s";
                case NOT_LAID -> "This recipe cannot be laid here";
                case PACKAGE_MODE -> "Off in package mode";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_PATTERNS), "Patterns");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_BUFFER), "Delivered here");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_HINT),
                "Click with an item to set it, with an empty hand to clear it; scroll to set the amount");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_ORDER), "%1$s x%2$s - %3$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_ORDER_LOST),
                "%1$s x%2$s - %3$s, ingredients not recovered");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_ORDER_FLUID), "%1$s %2$s - %3$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_ORDER_FLUID_LOST),
                "%1$s %2$s - %3$s, ingredients not recovered");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_INGREDIENT), "Ingredient of one run");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_RESULT), "Result of one run");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_RESULT_FLUID), "Fluid result: %1$s, %2$s per run");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_RESULT_FLUID_SWITCH),
                "Click again with the bucket for the bucket item");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_TAB), "Pattern %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_TAB_HINT), "Click to edit, Right-click to clear");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_CANCEL_HINT), "Click to give up on this order");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_INGREDIENTS_LOST),
                "Ingredients your machine already took are not recovered");
        // Not a ProductionOrderState (M20, issue #4): such an order is nominally waiting for ingredients, but it
        // fetches nothing at all until the step below it is done. One sentence for the terminal's step panel, a
        // station's own order rows and that station's goggle line, so the three can never disagree.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_WAITING_FOR_STEP), "waiting for an earlier step");
        // A pattern a Crafter Feeder refuses (issue #34, ADR-067): the screen's label, one reason per refused check and
        // the consequence. They are tooltip lines of a 216 px window, measured by CrafterFeederTextWidthTest.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FEEDER), "Crafter Feeder");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_NOT_ONLY_ITEMS),
                "This recipe needs an ingredient a pattern cannot hold: only items and fluids");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_TOO_MANY_FLUIDS),
                "This recipe needs more than 2 different fluids: a pattern holds 2");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_FLUID_TOO_MUCH),
                "This recipe needs more than 1000 mB of a fluid per run: a fluid cell holds 1000");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_FLUID_RESULT),
                "Makes a fluid without a bucket: no Fluid Intake takes it");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_MIXED_RESULT),
                "Makes more than one result: a pattern makes one");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_FLUID_RESULT_TOO_MUCH),
                "Makes more than 1000 mB per run: a result holds 1000");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_UNKNOWN_FLUID),
                "This server does not know a fluid of this recipe");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_TOO_MANY_INPUTS),
                "This recipe needs more than the pattern's 9 cells");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_MAKES_INGREDIENT),
                "This recipe makes one of its own ingredients: a pattern cannot");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_LAY_NOT_A_RECIPE),
                "This recipe cannot be laid into the pattern");
        for (CrafterPatternCheck check : CrafterPatternCheck.values()) {
            if (!check.refused())
                continue;
            lang.accept(WareworksLang.key(WareworksLang.crafterCheckKey(check)), switch (check) {
                case CELL_NOT_ONE -> "Each cell must hold exactly 1 item";
                case NOT_A_RECIPE -> "Not a crafting recipe";
                case RESULT_DIFFERS -> "The recipe makes %1$s x%2$s";
                case FILTER_NOT_CHECKABLE -> "The filter names no item to check";
                case FLUID_CELL -> "A Crafter takes no fluids";
                default -> throw new IllegalStateException("no reason text for " + check);
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_CHECK_SKIPPED), "The Crafter Feeder skips this pattern");
        // A filter cell the station refuses to write (ADR-082): the hotbar line of the edit.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_TOO_LARGE),
                "This filter holds too much to go into a pattern");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_MAKES_RESULT),
                "Refused: this filter allows the result itself");
        // A filter cell's tooltip, the empty cell's hint and an order's "Uses" lines (ADR-082). Tooltip lines of a
        // 216 px window at the 320 x 240 floor, measured by ProductionFilterTextWidthTest.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_CELL), "Any item this filter allows");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_MATCHES), "In stock, in the order used:");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_MATCH), "- %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_MORE), "- and %1$s more");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_NONE), "Nothing in stock matches");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_SHORT), "No kind is enough for one run");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_DENY),
                "Deny-List: anything else in stock may be used");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_CRAFTER),
                "Only items the Crafter takes in this grid");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FILTER_HINT),
                "A List or Attribute Filter allows a choice of items");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_ORDER_USES), "Uses %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_ORDER_USES_MORE), "and %1$s more");
        // A fluid cell of a pattern (issue #55, ADR-089): the tooltip lines and the hotbar line of a refused edit. Tooltip
        // lines of a 216 px window at the 320 x 240 floor, measured by ProductionFluidTextWidthTest.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_CELL), "Fluid ingredient");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_AMOUNT), "%1$s mB per run");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_BUCKETS), "One bucket serves %1$s runs");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_WHOLE), "Delivered in whole filled buckets");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_REST),
                "Does not divide 1000 mB: a rest stays in your machine");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_SET_HINT),
                "Click with a filled bucket to set the fluid");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_WHEEL_HINT),
                "Scroll: 50 mB, Shift 250, Ctrl 1000");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_CLEAR_HINT), "Right-click clears");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_UNKNOWN), "Unknown fluid (its mod is missing?)");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_SAME),
                "The other fluid cell already holds this fluid");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_EDIT_FLUID_NO_BUCKET),
                "This fluid has no bucket, so it cannot come back through a Fluid Intake");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_EDIT_FLUID_RESULT_IS_INGREDIENT),
                "A pattern cannot make one of its own fluids");
        // A filled bucket in the grid while a fluid cell asks for the same fluid (issue #62), measured with the above.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_PAID_TWICE),
                "A fluid cell asks for it too: you pay both");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_ALSO_IN_GRID),
                "A grid cell holds it in a bucket: you pay both");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_FLUID_TWICE_HINT),
                "Only need the fluid? Clear the bucket's cell");
        // A pattern without a result (issue #62): tooltip lines, measured by ProductionFluidTextWidthTest.
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_NO_RESULT), "No result: this pattern is never ordered");
        lang.accept(WareworksLang.key(WareworksLang.PRODUCTION_NO_RESULT_HINT),
                "Put what the machine makes right of the arrow");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_RULES), "Rules");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_EMPTY_ROW), "Empty row");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_MINIMUM), "Minimum");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_MAXIMUM), "Maximum");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_RESERVE), "Reserve");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_MINIMUM_SHORT), "Min");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_MAXIMUM_SHORT), "Max");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_RESERVE_SHORT), "Res");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_MINIMUM_HINT),
                "How many the warehouse tries to keep: below it the comparator calls for the item");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_MAXIMUM_HINT),
                "The most the warehouse stores: above it the crane stops accepting the item");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_RESERVE_HINT),
                "The last items, kept from redstone requests; you can still take them at a terminal");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_NUMBER_HINT),
                "Scroll to change, Shift for whole stacks, Right-click to switch it off");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_ITEM_HINT),
                "Click with an item to set it, with an empty hand to clear the row");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_HINT), "Click an item in, scroll a number");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_NO_WAREHOUSE), "Not part of a warehouse");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_LIMITS),
                "Minimum %1$s \u00b7 Maximum %2$s \u00b7 Reserve %3$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_IN_STOCK), "In stock: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_AVAILABLE), "Available: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_HELD_BACK), "Held back from automation: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_SHORTFALL), "Short of the minimum: %1$s");
        for (StockRuleStatus status : StockRuleStatus.values()) {
            lang.accept(WareworksLang.key(WareworksLang.keeperStatusKey(status)), switch (status) {
                case NO_ITEM -> "No item set";
                case NO_WAREHOUSE -> "Not part of a warehouse";
                case INERT -> "Without effect: this warehouse already applies its limit of rules";
                case SHADOWED -> "Without effect: an earlier rule already governs this item";
                case NO_LIMITS -> "No limit set yet";
                case BELOW_MINIMUM -> "Below the minimum";
                case AT_MAXIMUM -> "At the maximum: no more is stored";
                case AT_RESERVE -> "Down to the reserve: automation gets no more";
                case SATISFIED -> "Within its limits";
                case ORDERING -> "Below the minimum: the warehouse is making more";
                case WAITING_FOR_INGREDIENTS -> "Below the minimum: waiting for ingredients";
                case PAUSED -> "Paused: an order lost its ingredients";
            });
        }
        for (RestockOutcome outcome : RestockOutcome.values()) {
            lang.accept(WareworksLang.key(WareworksLang.keeperRestockKey(outcome)), switch (outcome) {
                case NOT_GOVERNING -> "This rule applies nothing";
                case PAUSED -> "Paused: the warehouse stopped ordering this";
                case SATISFIED -> "Enough in stock";
                case DISABLED -> "Automatic restocking is switched off";
                case PACKAGE_MODE -> "Package mode: nothing is made";
                case ORDER_OPEN -> "An order for this is already running";
                case ORDERS_BUSY -> "Too many orders are running; this one waits";
                case NO_PATTERN -> "No production station here makes this";
                case NO_ROOM -> "A whole run would go past the maximum";
                case WAITING_FOR_INGREDIENTS -> "The ingredients are not available";
                case DEFERRED -> "Will be ordered next";
                case ORDERED -> "Ordered from a production station";
                case WAITING_FOR_FLUID -> "The fluid is not available";
                case NO_TANK_CRANE -> "Made fluid needs a crane with a Crane Fluid Tank";
                case STATION_TOO_SMALL -> "The station's buffer cannot hold one run";
                case NO_FLUID_BAY -> "No Fluid Bay can take the made fluid";
                case NO_FLUID_INTAKE -> "No Fluid Intake a tank crane reaches";
                case NO_FLUID_RETURN -> "Its station has no fluid return";
            });
        }
        for (StockRulePause.Cause cause : StockRulePause.Cause.values()) {
            lang.accept(WareworksLang.key(WareworksLang.keeperPausedKey(cause)), switch (cause) {
                case TIMED_OUT -> "the last order timed out";
                case CANCELLED -> "the last order was given up";
                case ORDER_TIMED_OUT -> "an order at a machine timed out";
                case ORDER_CANCELLED -> "an order at a machine was given up";
                case DIVERTED -> "the last order's product left through a port instead of the racks";
            });
        }
        // Label-and-number rather than "%1$s ingredient items", which reads "1 ingredient items" at the count that
        // fires the safety stop most often (M15 DoD). The same shape as the goggle lines "Below minimum: N".
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_PAUSED_LOST),
                "Ingredient items delivered and never returned: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_RESUME_HINT),
                "Click the mark to order again, once the machine works");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_PAUSED_LINE),
                "Paused: %1$s. Click the mark to resume");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_MISSING_INGREDIENT), "Missing: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_RESUMED), "The warehouse orders this row again");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_UNIT_FLUID), "Counts fluid");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_UNIT_ITEMS), "Counts items");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_UNIT_TO_ITEMS), "Click to count the containers as items");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_UNIT_TO_FLUID),
                "Click to count the fluid in the fluid bays");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_FLUID_PIPES),
                "Pipes at the back of a fluid bay are not held to it");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_FLUID_NUMBER_HINT),
                "Scroll to change by a bucket, Shift for 16, Right-click to switch it off");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_FLUID_AMOUNT), "%1$s buckets (%2$s mB)");
        for (StockRuleAdjustment adjustment : StockRuleAdjustment.values()) {
            lang.accept(WareworksLang.key(WareworksLang.keeperAdjustmentKey(adjustment)), switch (adjustment) {
                case NONE -> "Stored";
                case VALUE_CLAMPED -> "Number out of range, corrected";
                case MAXIMUM_RAISED_TO_MINIMUM -> "Maximum raised to the minimum";
                case RESERVE_CLAMPED_TO_MAXIMUM -> "Reserve lowered to the maximum";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PRODUCIBLE), "Can be produced here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PRODUCIBLE_AMOUNT), "Can be made now: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PRODUCTION), "Production");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_ORDER_LOST), "%1$s, not recovered");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PRODUCING), "Requested %1$s x%2$s, producing %3$s");

        // A production plan in the terminal (M20, issue #4, ADR-032). The section has two lines and a chain has up to
        // maxProductionPlanSteps orders, so a chain takes one line: what it makes on the left, where the work really is
        // on the right, and the steps themselves in a panel that names the machine to walk to.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_FRONTIER), "now: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_STEPS), "%1$s steps");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_TITLE), "Chain for %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_TITLE_FLUID), "Chain for %1$s %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_STEP_AT), "%1$s: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_NO_ADDRESS), "no address");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_CANCEL_COST), "Steps that would end: %1$s");
        // "Already delivered to your stations", not "at your machines": the number is what the crane handed over, and some
        // of it may still be in a station's own buffer. The third line is the consequence a player cannot see coming.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_CANCEL_LOST),
                "Ingredients already delivered: %1$s - the warehouse does not fetch them back");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_CANCEL_STOP),
                "The warehouse then stops making %1$s until you resume it at the machine");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_CANCEL), "Give up on the chain");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_CLOSE), "Close");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_HINT), "Click to see every step of the chain");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PLAN_CANCEL_HINT),
                "Click the x to give up on the whole chain");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_DELIVERED_ITEMS), "Delivered so far: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_RESERVED_INCOMING), "Incoming: %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_RESERVED_OUTGOING), "Reserved for pickup: %1$s x%2$s");

        // Display Link sources (M14, M25, M30, issue #32). The names must stay in step with the registry paths in
        // WareworksDisplaySources: Create builds a source name as "wareworks.display_source.<path>". The line texts are
        // deliberately short, because a row of four nixie tubes shows eight characters.
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_SOURCE_AISLE_SUMMARY), "Warehouse Summary");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_SOURCE_STOCK_LIST), "Stock List");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_SOURCE_FILTERED_STOCK), "Stock of the Filtered Item");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_SOURCE_CRANE_STATUS), "Crane Status");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_SOURCE_CRANE_THROUGHPUT), "Crane Throughput");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_SOURCE_FLUID_STOCK), "Fluid Stock");
        // Issue #32: one number about the warehouse, picked in the Display Link screen. The names are the words the
        // controller's goggles and the Warehouse Summary already use for the same numbers, and each one has to fit the
        // selector's 137 px box in both languages (WarehouseNumberTextTest).
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_SOURCE_WAREHOUSE_NUMBER), "Warehouse Number");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_NUMBER_SHOWN), "Number shown");
        for (WarehouseNumber number : WarehouseNumber.values()) {
            lang.accept(WareworksLang.key(WareworksLang.displayNumberKey(number)), switch (number) {
                case ITEMS -> "Items stored";
                case ITEM_TYPES -> "Item types";
                case FLUID -> "Fluid stored";
                case LOCATIONS_USED -> "Locations in use";
                case LOCATIONS_TOTAL -> "Locations in total";
                // A percent sign in a lang value has to be written %% (LangConsistencyTest), also without arguments.
                case LOCATIONS_USED_SHARE -> "Locations in use (%%)";
                case OPEN_REQUESTS -> "Open requests";
                case PRODUCTION_ORDERS -> "Production orders";
                case RULES_BELOW_MINIMUM -> "Rules below minimum";
                case RULES_AT_MAXIMUM -> "Rules at maximum";
                case STOPPED_PRODUCTS -> "Stopped products";
                case ACCEPTING_PORTS -> "Accepting ports";
                case COLLECTING_PORTS -> "Collecting ports";
                case MISALIGNED -> "Misaligned blocks";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_AISLE), "Warehouse %1$s: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_LOCATIONS), "Locations: %1$s / %2$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_ITEM_TYPES), "Item types: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_ITEMS), "Items: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_RULES),
                "Rules: %1$s · below min %2$s · at max %3$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_STOPPED), "Stopped products: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_PORTS), "Ports: %1$s accepting");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_PORTS_BOTH),
                "Ports: %1$s accepting, %2$s collecting");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_PORTS_COLLECTING), "Ports: %1$s collecting");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_CHUNKS), "Chunks: %1$s held");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_FLUIDS), "Fluids: %1$s · %2$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_AISLES), "Aisles: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_AISLES_CUT), "Aisles: %1$s (cut short)");
        // M25 (issue #15, ADR-038): the aisles a player named, letters and all, last of the optional lines and only
        // while there is a name. The second form carries how many names the row had no characters left for: a name is
        // up to sixteen characters of a player's own choosing, so the row is bounded by the target's width and not
        // only by an entry count, and a list it had to shorten says so (M25 review fix).
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_NAMES), "Names: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_LINE_NAMES_MORE), "Names: %1$s (+%2$s)");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_NO_AISLE), "No warehouse");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_STATUS_READY), "Ready");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_STATUS_NO_DOCK), "No crane");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_STATUS_DOCK_MISALIGNED), "Crane turned");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_STATUS_DOCK_IN_OTHER_WAREHOUSE), "Crane busy elsewhere");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_AISLE_STATUS_NO_RAILS), "No rails");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_IDLE), "Idle");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_STORING), "Storing");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_RETRIEVING), "Retrieving");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_SUPPLYING), "Supplying");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_HANDING_OVER), "Handing over");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_COLLECTING), "Collecting");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_FILLING), "Filling");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_RELOCATING), "Relocating");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_POURING), "Pouring");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_PAUSED), "Paused");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_LINE_JOB), "%1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_LINE_TARGET), "To %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_CRANE_LINE_HOLDING), "Holding %1$s");
        // The crane's throughput on a board (M25, issue #16, ADR-039): four fixed rows, so a four-row board drops
        // nothing, and one line instead of all four while the rolling minute is not full yet. The shares go through
        // GOGGLES_PERCENT like every other share in the mod, so no row carries a percent sign of its own.
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_THROUGHPUT_LINE_TRIPS), "Trips: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_THROUGHPUT_LINE_ITEMS), "Items: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_THROUGHPUT_LINE_BUSY), "Busy: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_THROUGHPUT_LINE_TURNING), "Turning: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_THROUGHPUT_MEASURING), "Measuring");
        lang.accept(WareworksLang.key(WareworksLang.DISPLAY_THROUGHPUT_NO_CRANE), "No crane");

        for (RequestRejection rejection : RequestRejection.values()) {
            lang.accept(WareworksLang.key(rejection.langKey()), switch (rejection) {
                case NO_CONTROLLER -> "not part of a warehouse with a controller";
                case NO_FILTER -> "no item in the filter slot";
                case NOT_IN_STOCK -> "not in stock";
                case QUEUE_FULL -> "too many open requests";
                case OUTPUT_FULL -> "too many open requests for this output";
                case REQUEST_FULL -> "the open request here already asks for the largest allowed amount";
                case PRODUCTION_BUSY -> "too many production orders are running; wait for one or give one up";
                case OUT_OF_REACH -> "you are too far away from the terminal";
                case INVALID_AMOUNT -> "the requested amount must be at least 1";
                case RESERVED -> "a stock rule keeps the rest of it in reserve";
                case PRODUCTION_PAUSED -> "the warehouse has stopped making it; check the machine and resume it";
                case NOT_A_DOOR -> "not a package door of this warehouse";
                case DOOR_IGNORES_REDSTONE -> "that door ignores redstone";
                case NO_EMPTY_CONTAINERS -> "no empty containers in stock";
                case PACKAGE_MODE -> "package mode: nothing is made";
                case DOOR_STRIPS_ADDRESS -> "no sign: the address would go";
                case PACKAGE_ORDER_ELSEWHERE -> "a package order elsewhere is running";
                case NO_FLUID_RETURN -> "its station has no fluid return";
            });
        }

        // Why a production chain could not be planned (M20, issue #4, ADR-032). Every one of them names the item it is
        // about, which is what makes a refusal something a player can walk to: a click on a chest is refused because
        // oak logs are missing, not because "the chest" is.
        //
        // These are written for the terminal's status row and are therefore short. That row is 216 px wide and holds
        // one line ({@code docs/warehouse-system.md} §3.4.2), and a refusal is the one answer a player really has to
        // read, so the sentence must fit with the item's name still in it. The wordier cure ("wait for an order",
        // "raise the limit") lives in the item descriptions and the goggle lines, which have room for it.
        for (PlanRefusal refusal : PlanRefusal.values()) {
            lang.accept(WareworksLang.key(refusal.langKey()), switch (refusal) {
                case NO_PATTERN -> "No pattern makes %1$s";
                case MISSING_INGREDIENT -> "%1$s is missing";
                case PAUSED -> "Making %1$s is stopped";
                case NO_ROOM -> "No room for %1$s";
                case LOOP -> "The chain loops at %1$s";
                case TOO_MANY_STEPS -> "Too many steps to make %1$s";
                case TOO_MANY_INGREDIENT_ITEMS -> "Too many items to make %1$s";
                case ORDERS_BUSY -> "No free order for %1$s";
                case NO_MATCHING_ITEM -> "Nothing in stock fits %1$s";
                case FLUID_MISSING -> "Not enough fluid for %1$s";
                case NO_EMPTY_CONTAINER -> "No empty container for %1$s";
                case BUFFER_TOO_SMALL -> "Buffer too small for %1$s";
            });
        }

        tooltip(lang, "block.wareworks.warehouse_interface",
                "Turns a _chest_ or any other _inventory_ into a storage location. _Filter_ and _priority_ at the "
                        + "filter slot.");

        // The three rack bays (M28, issue #20) and the two fluid bays (M30, issue #21). Each kind is written once
        // with its two tier differences passed in, so a player reading two tiers in JEI sees at a glance that only
        // the capacity and the column rule changed.
        rackBayTooltip(lang, "rack_bay_wood", "64 stacks", "wood carries only wood", true);
        rackBayTooltip(lang, "rack_bay_andesite", "256 stacks", "andesite never carries brass", true);
        rackBayTooltip(lang, "rack_bay_brass", "1024 stacks", "brass carries any bay", false);
        fluidBayTooltip(lang, "fluid_bay_copper", "64 buckets", "copper carries only copper", true);
        fluidBayTooltip(lang, "fluid_bay_brass", "256 buckets", "brass carries copper and brass", false);

        // ADR-083: the three upgrade kits. Each names the bay it fits and the bay it makes, because a kit fits exactly
        // one tier of one family; the column rule is the one thing a player has to know before the first click.
        kitTooltip(lang, "rack_upgrade_kit_andesite",
                "Makes a _Wooden Rack Bay_ an _Andesite_ one where it stands, _with everything in it_.",
                "Goods, filter and priority stay. Upgrade a column _from the bottom up_.");
        kitTooltip(lang, "rack_upgrade_kit_brass",
                "Makes an _Andesite Rack Bay_ a _Brass_ one where it stands, _with everything in it_.",
                "Goods, filter and priority stay. Upgrade a column _from the bottom up_.");
        kitTooltip(lang, "fluid_bay_upgrade_kit_brass",
                "Makes a _Copper Fluid Bay_ a _Brass_ one where it stands, _with the fluid in it_.",
                "Fluid, filter and priority stay. Upgrade a column _from the bottom up_.");
        lang.accept(WareworksLang.key(WareworksLang.BAY_UPGRADE_FITS), "This kit only fits: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.BAY_UPGRADE_COLUMN),
                "Upgrade the bay below first: no bay may carry a stronger one");
        lang.accept(WareworksLang.key(WareworksLang.BAY_UPGRADE_NOT_ALLOWED), "You may not change this bay here");

        // Crane lights: the Crane Beacon, fitted into the dock's one upgrade slot. Its name comes from the item builder.
        tooltip(lang, "item.wareworks.crane_beacon",
                "A _rotating beacon_ for the mast head of a _stacker crane_. It turns while the crane _works_ and "
                        + "turns _red_ on a fault.",
                "When used on a crane dock",
                "_Fits_ it to that crane. One beacon per crane.",
                "When wrenched",
                "A _wrench_ on the dock takes the beacon _out_ again, with its colour.",
                "When crafted with dyes",
                "Takes the _colour_ of the dyes, like leather armour. Undyed it is _yellow_.");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_BEACON_ALREADY_FITTED),
                "This crane already has a beacon: take it out with a wrench first");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_BEACON_NOT_ALLOWED), "You may not change this crane dock here");

        // Issue #70: the Crane Fluid Tank, the slot's second upgrade. Its name comes from the item builder.
        tooltip(lang, "item.wareworks.crane_fluid_tank",
                "A _4000 mB tank_ for a _stacker crane_: it pumps fluid from a _Fluid Bay_ straight into a "
                        + "_production station_.",
                "When used on a crane dock",
                "_Fits_ it beside a beacon. One tank per crane.",
                "When wrenched",
                "Takes the tank _out_ again _with its fluid_, not while the crane pours.",
                "With a tank",
                "Fluid ingredients travel _in the tank_ instead of in buckets. Only a dock fills or empties it.");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_TANK_HOLDS), "Holds: %1$s %2$s mB");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_TANK_ALREADY_FITTED), "This crane already has a fluid tank");
        lang.accept(WareworksLang.key(WareworksLang.CRANE_TANK_BUSY),
                "The crane is pumping or pouring; wait until its trip ends");

        // ADR-085: the one way out of a Recipe Selector station's quarantine, which nothing else on the block shows.
        tooltip(lang, "block.wareworks.warehouse_input",
                "Where _items_ enter the warehouse. Can be filled by _belts_, _funnels_ and _Mechanical Arms_.",
                "When clicked with an empty hand",
                "Hands you an item a _Recipe Selector_ station _held back_ in its return input.");

        tooltip(lang, "block.wareworks.warehouse_output",
                "Hands out _items_ on a _redstone_ signal or takes the warehouse's _overflow_. Works with _funnels_ "
                        + "and _Mechanical Arms_.");

        // Issue #77: the fluid intake, the fluid counterpart of the warehouse input.
        tooltip(lang, "block.wareworks.fluid_intake",
                "Where _fluid_ enters the warehouse without a bucket. Stands in the rack wall like an _input_.",
                "When pumped into",
                "Takes any fluid with a _bucket_ from a _pipe_ on any side but the aisle, up to _4000 mB_.",
                "When a tank crane passes",
                "A crane with a _Crane Fluid Tank_ pumps it empty into a _Fluid Bay_ of that fluid.",
                "One fluid at a time",
                "Another fluid waits in its _pipe_ until the intake is empty.");

        // Issue #77: the fluid output, the fluid counterpart of the warehouse output.
        tooltip(lang, "block.wareworks.fluid_output",
                "Where _fluid_ leaves the warehouse without a bucket. Stands in the rack wall like an _output_.",
                "When powered",
                "Each _redstone pulse_ orders the set amount; a tank crane pours it in for a _pump_ to draw off.",
                "Filter",
                "A _bucket_ or another filled container names the fluid.",
                "Amount",
                "Hold use on the small box to set _1 to 4000 mB_ per pulse.",
                "With a Crane Fluid Tank",
                "Fitted in, it keeps a _stock_ of the fluid, so a pulse is served at once.");

        // ADR-095: the fluid filling station, where a player's own containers are filled from the fluid stock.
        tooltip(lang, "block.wareworks.fluid_filling_station",
                "Fills your own _buckets_ and _bottles_ with _fluid_ from the warehouse, brought by a tank crane.",
                "Large tanks",
                "A tank item that needs more than _4000 mB_ stays in and is filled over several trips.");

        tooltip(lang, "block.wareworks.warehouse_terminal",
                "Orders _items_ from the connected _warehouse_. Works with _funnels_ and _Mechanical Arms_.",
                "With a clipboard",
                "A _Schematicannon's_ checklist _clipboard_ orders all its unticked items at once.");

        tooltip(lang, "block.wareworks.warehouse_production",
                "Supplies your _machines_ with ingredients from a _pattern_. Works with _funnels_ and a _Mechanical "
                        + "Arm_.",
                "When a batch is lost",
                "The ring turns _red_; _Sneak-Right-Click_ restarts it.",
                "With a filter in a pattern cell",
                "Any item the _List_ or _Attribute Filter_ allows; the one with the most _stock_ first.");

        // Issue #34: what the block is and the one thing the Ponder scene cannot show a player holding the item.
        tooltip(lang, "block.wareworks.warehouse_crafter_feeder",
                "Lays a _production station's_ patterns into a _Crafter_ and triggers it once per run. Goes on the "
                        + "station's _back_; needs _rotation_.",
                "Where the result goes",
                "Put a _Warehouse Input_ in front of the _Crafter's_ output.");

        // Issue #54: what a maximum does, since players read "surplus is taken" into it, which only an overflow does.
        tooltip(lang, "block.wareworks.warehouse_stock_keeper",
                "Sets a _minimum_, a _maximum_ and a _reserve_ of the warehouse for each item.",
                "At a maximum",
                "The crane _stores no more_ and sends nothing away: the surplus _waits in the input_. An accepting "
                        + "_Warehouse Output_ with a negative rank takes it.");

        tooltip(lang, "block.wareworks.warehouse_home_point",
                "Where the crane waits when it has nothing to do.",
                "When there is more than one",
                "Each _crane_ uses _one_; any further one lights up _red_.");

        tooltip(lang, "block.wareworks.warehouse_controller",
                "Runs a _warehouse_. Goes directly _behind_ the _stacker crane_.");

        tooltip(lang, "block.wareworks.stacker_crane",
                "The _dock_ of a stacker crane. Needs _rotation_ through a _shaft_ from _below_; nothing connects "
                        + "at the sides. Without a _controller_ of its own, it becomes _another crane_ of the "
                        + "warehouse whose _rails_ it faces.",
                "When using the value panel",
                "Hold _Right-Click_ to set the _mast height_.");

        tooltip(lang, "block.wareworks.warehouse_rail",
                "Lays out the _aisles_ the crane drives on.",
                "When using a Wrench",
                "_Closes_ the rail, keeping two warehouses that touch apart.");

        // Issue #64: the crane door. The tooltips state only its shape (a closed full block) and that the wall around
        // it must be full blocks; what that means for a temperature mod is promised in the docs alone, for the tested
        // versions (ADR-090 D9), because every player reads these lines whatever mods they run.
        tooltip(lang, "block.wareworks.crane_door_sill",
                "A _rail_ that carries the bottom of a _Crane Door_ and closes the _rail level_.",
                "When used on a rail",
                "Replaces the rail in one step, in a _straight_ run only. _Sneak_ to place it beside the rail instead."
                );
        tooltip(lang, "block.wareworks.crane_door",
                "Stack it on a _sill_ up to the _mast top_: cranes pass, nothing else does.",
                "When a crane comes",
                "It _rolls up_ for it, yet for the game it stays a _closed full block_: no mob gets through. Build the "
                        + "wall around it of _full blocks_.");

        // Issue #37: the hand truck. Its name comes from the item builder; these are its description and messages.
        // ADR-084: it carries a pallet as well.
        tooltip(lang, "item.wareworks.hand_truck",
                "Carries a _chest_, _barrel_ or _pallet_ with _everything in it_.",
                "When used on a container or pallet",
                "Lifts it onto the truck.",
                "When loaded",
                "_Right-Click_ a surface to set it down. A pallet also goes into an _empty Rack Bay_ that holds it "
                        + "all. You walk _slowly_ and cannot _sprint_ or _glide_. It goes into _no other container_.");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_LOADED), "Hand Truck with %1$s");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_CARRYING), "%1$s stacks inside");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_CARRYING_LOOT), "Unopened loot");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_SLOWED), "Heavy: you walk slowly while carrying it");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_ALREADY_LOADED),
                "You are already carrying a loaded hand truck");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_NOT_ALLOWED), "You may not take this here");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_TOO_HEAVY), "Too much inside to carry (%1$s of %2$s KiB)");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_NO_ROOM), "No room to set it down here");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_PLACE_NOT_ALLOWED), "You may not set it down here");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_DROP_REFUSED), "Set it down with Right-Click");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_STAYS_WITH_YOU), "A loaded hand truck stays with you");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_LOADED_PALLET), "Hand Truck with a Pallet of %1$s");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_CARRYING_PALLET), "%1$s items on the pallet");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_BAY_NOT_EMPTY),
                "A pallet only goes into an empty rack bay");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_BAY_INCOMING),
                "A crane is bringing goods to this rack bay");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_BAY_FILTERED), "This rack bay's filter does not take %1$s");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_BAY_TOO_SMALL),
                "This rack bay holds %1$s of these, the pallet carries %2$s");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_BAY_WRONG_KIND),
                "A pallet goes into a rack bay, not a fluid bay");

        // Package mode (issue #40): the entrances of a warehouse that stores sealed Create packages only.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_PACKAGES_ONLY),
                "Takes only sealed packages");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_PACKAGER_IN_PACKAGE_MODE),
                "A Packager here would open the boxes: feed packages in with a funnel or a Package Frogport");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_LOOSE_REFUSED),
                "Last loose item refused: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_BOXES_HELD),
                "Boxes over a maximum, to take out by hand: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_PACKAGE_MODE_NEEDS_FILTER),
                "Package mode: boxes only with a Package Filter here");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_BAY_PACKAGE_MODE_LOOSE),
                "Package mode: loose goods only go out");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PORT_COLLECTS_PACKAGES),
                "Package mode: fetches boxes only, loose results stay");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_GROUP_AMOUNT_HINT),
                "Click for this many boxes, Shift for a buffer's worth, Ctrl for all");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_ORDER_ADDRESS), "%1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_LOOSE_HELD),
                "Loose items to take out by hand: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.PACKAGE_MODE_HAND_REFUSED),
                "Package mode: only sealed packages go into this warehouse");
        lang.accept(WareworksLang.key(WareworksLang.PACKAGE_MODE_TOOK_OUT),
                "Took %1$s out of the input");
        lang.accept(WareworksLang.key(WareworksLang.HAND_TRUCK_BAY_PACKAGE_MODE),
                "Package mode: a pallet of loose goods does not go into a rack bay");
        // Package mode's lockouts (issue #40, owner decision E6): what the terminal no longer does, and the one line every
        // block that would start production shows. Status-row lines, so they are short (PackageModeTextWidthTest).
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_MODE_REFUSED), "Off in package mode");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_MODE_FLUID), "Package mode: no buckets go out");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_PACKAGE_MODE_NO_PRODUCTION),
                "Package mode: nothing new is made here");
        // Package mode's terminal (issue #40, owner decisions E5 and E11): one row per address, what is inside, the loose
        // stock from before, and the address order's line in the production section.
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_GROUP), "Packages → %1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_GROUP_NO_ADDRESS), "Packages without an address");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_GROUP_INSIDE), "Inside:");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_GROUP_MORE), "and %1$s more");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_GROUP_NETWORK_ORDER), "Part of a network order");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_GROUP_HINT),
                "A click fetches sealed boxes of this address");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_LOOSE_STOCK),
                "Loose stock from before package mode: take out only");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_ORDER), "Packages x%1$s");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_ORDER_HERE), "%1$s of %2$s here");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_ORDER_DOOR), "%1$s of %2$s at the door");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_PACKAGE_ORDER_GONE), "%1$s taken out meanwhile");
        // Package mode's stock rules (issue #40, S5): a keeper row whose ghost is a Package Filter counts the packages of
        // its address; its minimum only signals, and an input refuses a box whose address is at its maximum.
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_INPUT_PACKAGE_AT_MAXIMUM),
                "Boxes for %1$s wait outside: at their maximum");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_PACKAGES_ROW), "Packages → %1$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_UNIT_PACKAGES), "Counts sealed packages addressed to %1$s");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_PACKAGES_MINIMUM_SIGNAL),
                "Minimum is a signal only: the warehouse does not pack");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_PACKAGES_MODE_OFF), "Package mode is off: this row does nothing");
        lang.accept(WareworksLang.key(WareworksLang.KEEPER_PACKAGES_NEED_ADDRESS),
                "Set an address on the Package Filter first");

        // Issue #44: the Warehouse Remote. Its name comes from the item builder; these are its description and messages.
        tooltip(lang, "item.wareworks.warehouse_remote",
                "Opens a linked _Warehouse Terminal_ from afar. The crane still delivers to the terminal or a "
                        + "package door, never into your hands.",
                "When used on a terminal while sneaking",
                "_Links_ the remote to it.",
                "When used",
                "Opens the linked terminal's screen within the server's range. Keep it in hand: putting it away "
                        + "closes the screen.",
                "While open from afar",
                "You can request, fetch and lay recipes, but not take items out or craft: do that at the terminal "
                        + "itself.");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_LINKED), "Linked to the Warehouse Terminal at %1$s, %2$s, %3$s");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_UNLINKED), "Remote unlinked");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_TOOLTIP_LINKED), "Linked to %1$s, %2$s, %3$s");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_TOOLTIP_LINKED_IN), "Linked to %1$s, %2$s, %3$s in %4$s");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_TOOLTIP_UNLINKED), "Not linked");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_NOT_LINKED),
                "Not linked: sneak and right-click a Warehouse Terminal");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_OTHER_DIMENSION),
                "The linked terminal is in another dimension");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_GONE), "The linked terminal is gone");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_OUT_OF_RANGE), "Out of range: %1$s blocks away, at most %2$s");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_NOT_LOADED), "The linked terminal's area is not loaded");
        lang.accept(WareworksLang.key(WareworksLang.REMOTE_NOT_ALLOWED), "You cannot use that terminal");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_REMOTE_TITLE), "Terminal via Remote");
        lang.accept(WareworksLang.key(WareworksLang.TERMINAL_CRAFT_REMOTE), "Craft in person: the result goes to you");

        severalCranes(lang);
        optimizer(lang);
        requester(lang);
        listDesk(lang);
    }

    /**
     * Issue #59: the List Desk — its description, its buttons, the texts of its cells and detail line, and the status
     * line's messages ({@code ListDeskStatus.Kind#langKey}; {@code NONE} shows the hint).
     */
    private static void listDesk(BiConsumer<String, String> lang) {
        tooltip(lang, "block.wareworks.list_desk",
                "Writes a _list of items and amounts_ onto a _Clipboard_, in the _Schematicannon's_ format, without a "
                        + "warehouse.",
                "When written",
                "_Terminals_, _Optimizers_ and Create's _Stock Keeper_ read it as it is.",
                "When loading",
                "Reads a clipboard back; from a _material list_ only the _missing_ amounts.");

        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_LOAD), "Load");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_WRITE), "Write");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_CLEAR), "Clear");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_LOAD_CONFIRM), "Replace?");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_WRITE_CONFIRM), "Overwrite?");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_CLEAR_CONFIRM), "Clear all?");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_AMOUNT), "Amount");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_STACKS), "Stacks %1$s + %2$s");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_ADD_CELL), "Click with an item to add it");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_CELL_AMOUNT), "%1$s (stacks %2$s + %3$s)");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_CELL_EXACT),
                "Only exactly this variant (name, enchantments, damage ...)");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_CELL_HINT),
                "Wheel: amount, Shift: a stack. Right-click: remove");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_SLOT), "Put a Clipboard here");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_HINT), "Click items into the list");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_WRITTEN), "Written. Entries: %1$s, pages: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_LOADED), "Loaded %1$s entries");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_LOADED_PARTLY),
                "Loaded %1$s entries, some lines left out");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_SKIPPED_DONE),
                "%1$s done lines without an amount skipped");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_CUT_OFF), "%1$s entries past 128 left out");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_TOO_LARGE), "%1$s items carry too much data");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_NOTHING_TO_LOAD),
                "There are no items on this clipboard");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_CLEARED), "List cleared");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_NOT_BLANK),
                "The clipboard already has writing on it");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_DESK_NOT_EMPTY), "The list is not empty");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_NO_CLIPBOARD),
                "Put a clipboard into the slot first");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_NOT_CREATE_CLIPBOARD),
                "Only Create's Clipboard can be written");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_LIST_EMPTY), "The list is empty");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_ALREADY_LISTED), "Already in the list");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_FULL), "The list holds at most 128 entries");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_GHOST_TOO_LARGE),
                "This item carries too much data");
        lang.accept(WareworksLang.key(WareworksLang.LIST_DESK_MESSAGE_LIST_TOO_LARGE),
                "No room left for more item data");
    }

    /**
     * Issue #45 (ADR-080, amended by ADR-081): the Schematicannon Requester — its description, its messages and its
     * goggle lines. Every status has a line of its own ({@code WareworksLang#requesterStatusKey}), so a red lamp always
     * says what to do. The "Skip missing Blocks" in two of them is Create's own option name, passed in as an argument,
     * so it reads exactly as on the cannon's screen in every language; the reason in the "cannot be made" line is the
     * production plan's own refusal sentence ({@code gui.production.plan.refusal.*}), passed in the same way.
     */
    private static void requester(BiConsumer<String, String> lang) {
        tooltip(lang, "block.wareworks.schematicannon_requester",
                "Orders what the _Schematicannon_ in front of it is _missing_ from a linked _Warehouse Terminal_. A "
                        + "_funnel and belt_ take it from the terminal's buffer to a chest beside the cannon.",
                "When clicked with a linked remote",
                "Keeps it as its _link_. Sneak with an empty hand to take it out.",
                "When the cannon is missing an item",
                "Orders it _from stock_ and has the rest _made_ by a pattern: up to a stack at a time, _never "
                        + "twice_.",
                "When the lamp is red",
                "Look with _Goggles_. A cannon placed by hand _skips missing blocks_: turn that off.");

        lang.accept(WareworksLang.key(WareworksLang.REQUESTER_LINKED),
                "Ordering through the Warehouse Terminal at %1$s, %2$s, %3$s");
        lang.accept(WareworksLang.key(WareworksLang.REQUESTER_OCCUPIED),
                "Take the remote out first: sneak and right-click with an empty hand");
        lang.accept(WareworksLang.key(WareworksLang.REQUESTER_REMOVED), "Remote taken out: orders given up");
        lang.accept(WareworksLang.key(WareworksLang.REQUESTER_SKIP_MISSING_WARNING),
                "This Schematicannon skips missing blocks: turn off \"%1$s\" in its screen, or it never asks for "
                        + "anything");
        lang.accept(WareworksLang.key(WareworksLang.REQUESTER_GRACE), "Wait after the buffer");
        lang.accept(WareworksLang.key(WareworksLang.REQUESTER_GRACE_SECONDS), "%1$s s");

        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_SCHEMATICANNON_REQUESTER), "Schematicannon Requester:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_REQUESTER_TERMINAL), "Terminal at %1$s, %2$s, %3$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_REQUESTER_TERMINAL_IN),
                "Terminal at %1$s, %2$s, %3$s in %4$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_REQUESTER_OWNER), "Orders as %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_REQUESTER_CANNON_MISSING), "Cannon is missing: %1$s x%2$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_REQUESTER_GAVE_UP),
                "Gave up an order of %1$s x%2$s after %3$s min and ordered again");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_REQUESTER_TIMEOUTS), "Orders given up: %1$s");
        for (RequesterStatus status : RequesterStatus.values()) {
            lang.accept(WareworksLang.key(WareworksLang.requesterStatusKey(status)), switch (status) {
                case NO_REMOTE -> "Put in a linked Warehouse Remote";
                case NO_CANNON -> "No Schematicannon in front";
                case SECOND_REQUESTER -> "Another requester already serves this cannon";
                case SKIP_MISSING -> "The cannon skips missing blocks: turn off \"%1$s\"";
                case CREATIVE -> "The cannon has a creative crate: nothing is missing";
                case NO_INVENTORY -> "Put a chest next to the cannon";
                case LINK_OTHER_DIMENSION -> "The terminal is in another dimension";
                case LINK_OUT_OF_RANGE -> "The terminal is %1$s blocks away, the range is %2$s";
                case LINK_NOT_LOADED -> "The terminal's area is not loaded";
                case LINK_GONE -> "The linked terminal is gone";
                case LINK_NOT_ALLOWED -> "%1$s may not use the terminal there";
                case NO_CONTROLLER -> "The terminal belongs to no warehouse";
                case PACKAGE_MODE -> "Package mode: the Requester orders nothing new";
                case NOT_PRINTING -> "The cannon is not printing";
                case BLOCKED -> "Cannon: %1$s";
                case PRINTING -> "The cannon has what it needs";
                case ORDERED -> "%1$s x%2$s ordered, %3$s delivered (%4$s)";
                case MAKING -> "%1$s x%2$s ordered, %3$s being made, %4$s delivered";
                case IN_BUFFER -> "%1$s lies in the terminal's buffer";
                case GRACE -> "Waiting %1$s s for %2$s on its way";
                case ORDERS_FULL -> "Four orders open: waiting";
                case CANNON_FULL -> "The cannon's inventories are full";
                case BUFFER_FULL -> "The terminal's buffer is full: empty it onto a belt";
                case OUT_OF_STOCK -> "The warehouse has no %1$s and no pattern makes it: trying again";
                case RESERVED -> "%1$s is held back by a Stock Keeper's reserve";
                case CANNOT_MAKE -> "%1$s is not in stock and cannot be made: %2$s";
                case MAKING_STOPPED -> "The warehouse has stopped making %1$s: check the machine, then resume it at "
                        + "the Warehouse Production";
                case TERMINAL_BUSY -> "The terminal's order slots are taken: waiting";
                case PRODUCTION_BUSY -> "The warehouse is busy making other things: waiting";
            });
        }
    }

    /**
     * Issue #46 (ADR-079): the Warehouse Optimizer — its description, its goggle lines and its screen. Every screen text
     * is held to the room it is drawn in, in both languages, by {@code OptimizerTextWidthTest}.
     */
    private static void optimizer(BiConsumer<String, String> lang) {
        tooltip(lang, "block.wareworks.warehouse_optimizer",
                "Moves the _free_ stock of the items it lists to _better storage locations_: a higher _priority_, "
                        + "and a filter that fits no worse.",
                "When Optimise is pressed",
                "The crane moves what fits _now_, whenever it has nothing else to do, for a limited number of "
                        + "_trips_. Reserved items stay put.",
                "With a clipboard",
                "Click a _Schematicannon's_ checklist _clipboard_ onto the list cell of its screen to add its "
                        + "unticked items.");

        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_WAREHOUSE_OPTIMIZER), "Warehouse Optimizer:");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_OPTIMIZER_ITEMS), "Items: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_OPTIMIZER_NO_ITEMS), "No items set");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_OPTIMIZER_NO_WAREHOUSE), "Not part of a warehouse");
        lang.accept(WareworksLang.key(WareworksLang.GOGGLES_OPTIMIZER_RUNNING),
                "Optimising: %1$s moved, %2$s trips left");

        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_ITEMS), "Items");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_EMPTY_ROW), "Empty row");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_BEST_SHORT), "Best");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_BELOW_SHORT), "Below");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MOVABLE_SHORT), "Move");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_BEST), "At the best priority");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_BELOW), "At lower priorities");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MOVABLE), "Could move now");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_BEST_HINT),
                "Stored at the highest priority that holds it");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_BELOW_HINT), "Stored at every priority below that");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MOVABLE_HINT),
                "Estimated room in better places");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MOVABLE_RESERVED),
                "Requested and reserved items stay put");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_PRIORITY), "Priority %1$s: %2$s");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_UNLOADED), "Not loaded: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_NONE_STORED), "None in stock");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MOVABLE_NOW), "Could move now: %1$s");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MOVABLE_UNKNOWN), "? = not every place is measured yet");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_ITEM_HINT),
                "Item sets it, an empty hand clears it");
        for (OptimizerScreenState.Pip pip : OptimizerScreenState.Pip.values()) {
            lang.accept(WareworksLang.key(pip.langKey()), switch (pip) {
                case IDLE -> "Not being optimised";
                case RUNNING -> "Being moved to better places";
                case DONE -> "Done: nothing more fits higher";
                case NOTHING_TO_MOVE -> "Nothing to move";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_PIP_HINT), "Click to optimise this item alone");
        // Why a row has nothing to move (issue #53), decided on the server. NONE_IN_STOCK keeps "Nothing to move".
        for (RelocationReason reason : RelocationReason.values()) {
            if (reason == RelocationReason.NONE_IN_STOCK)
                continue;
            lang.accept(WareworksLang.key(OptimizerScreenState.reasonKey(reason)), switch (reason) {
                case NONE_IN_STOCK -> throw new IllegalStateException("NONE_IN_STOCK reads as the pip's own text");
                case SPOKEN_FOR -> "All of it is requested or reserved";
                case NOT_REACHABLE -> "Its places cannot be reached now";
                case SAME_PRIORITY -> "All places have the same priority";
                case NO_HIGHER_PRIORITY -> "No place with a higher priority";
                case FILTER_DOES_NOT_FIT -> "Higher places' filters do not fit";
                case NO_ROOM_HIGHER -> "No free room at a higher priority";
                case ALREADY_ONE_PLACE -> "All of it lies in one place";
                case HOME_FULL -> "Its home place has no room left";
                case HOME_WORSE -> "Other places rank above its home";
            });
        }
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_REASON_HINT_PRIORITY),
                "Give better places a higher priority");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_REASON_HINT_FILTER),
                "A higher place needs a fitting filter");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_REASON_HINT_ROOM), "Make more room at a higher priority");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_REASON_HINT_REACH), "Load the chunk or mend the rails");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_REASON_HINT_HOME), "Make room in its home place");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_PIP_MERGING), "Being gathered into its home place");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_PIP_MERGED), "Done: all that fits is in one place");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_PLACES_SHORT), "#");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_PLACES), "Places holding it");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_PLACES_HINT), "Click to gather it in its home place");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MERGE), "Merge");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MERGE_HINT),
                "Gathers each item in its home place");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MERGE_NOW),
                "Only places that fit whole, with a free crane");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_LIST), "Clipboard");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_LIST_HINT),
                "Click a clipboard here to add its items");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_OPTIMISE), "Optimise");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_OPTIMISE_HINT),
                "Moves the listed items to better places");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_OPTIMISE_NOW),
                "Only what fits now, while the crane is free");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_CANCEL), "Stop optimising");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_CANCEL_HINT), "A trip under way is finished");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_HINT), "Set items, then press Optimise");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_NO_WAREHOUSE), "Not part of a warehouse");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_MISALIGNED), "Not in a warehouse: face the aisle");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_RUNNING), "Moved %1$s, %2$s trips left");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_FINISHED), "Done: moved %1$s");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_OUT_OF_TRIPS), "Out of trips: moved %1$s");
        lang.accept(WareworksLang.key(WareworksLang.OPTIMIZER_CANCELLED), "Stopped: moved %1$s");
        for (OptimizerScreenState.Message message : OptimizerScreenState.Message.values()) {
            if (!message.ownSentence())
                continue; // NONE says nothing; the two "not part of a warehouse" answers share the status line's keys
            lang.accept(WareworksLang.key(message.langKey()), switch (message) {
                case NONE, NO_WAREHOUSE, MISALIGNED ->
                        throw new IllegalStateException(message + " has no sentence of its own");
                // The count last, after a colon: it may be 1, and a fixed plural behind it would be wrong then.
                case ADDED -> "Items added: %1$s";
                case ADDED_NO_ROOM -> "Added %1$s; %2$s found no free row";
                case ALL_LISTED -> "Its items are listed already";
                case CLIPBOARD_EMPTY -> "No items on that clipboard";
                case NOT_A_CLIPBOARD -> "Click with a clipboard";
                case ALREADY_LISTED -> "That item is listed already";
                case NO_ITEMS -> "Set an item first";
                case TOO_MANY_ORDERS -> "Too many optimizers are busy";
            });
        }
    }

    /**
     * Issue #14 (ADR-075): several cranes on one warehouse — the dock's traffic lines, the controller's crane list, the
     * home point that names its crane, the terminal's crane line and the two crane sources read off the controller.
     * Every reason has its own sentence and names the crane it is about, because "why does my crane not move" has to
     * be answerable at the machine.
     */
    private static void severalCranes(BiConsumer<String, String> lang) {
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_CRANE_NUMBER), "Crane %1$s of %2$s");
        for (CraneTrafficInfo.Line line : CraneTrafficInfo.Line.values()) {
            if (line == CraneTrafficInfo.Line.NONE)
                continue;
            lang.accept(WareworksLang.key(line.langKey()), switch (line) {
                case NONE -> throw new IllegalStateException("NONE has no sentence");
                case PATH_HELD -> "Waiting for crane %1$s: it holds the rails at %2$s";
                case CRANE_STOPPED -> "Waiting for crane %1$s: it is stopped";
                case CRANE_UNLOADED -> "Waiting for crane %1$s: its chunk is not loaded";
                case GIVING_WAY -> "Giving way to crane %1$s";
                case WOULD_CUT_OFF -> "Waiting: stopping there would cut crane %1$s off from its dock";
                case NO_PATH -> "Waiting: no rails lead to its next stop";
                case NO_CONTROLLER -> "Waiting: the warehouse controller is not loaded";
                case MOVING_ASIDE -> "Moving aside for crane %1$s";
                case PARK_BLOCKED -> "Way to its parking spot blocked by crane %1$s";
                case STRANDED -> "Cut off from its dock: the rails between them are closed or gone";
            });
        }
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_STATUS_HOLDING), "Holding position");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_STATUS_MOVING_ASIDE), "Moving aside");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_TRAFFIC_WAITING_FOR), "Waiting for crane %1$s");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_RESERVED), "Reserved: %1$s to %2$s");
        // The estimate never counts a wait, and says so while there is one (ADR-075 §8.3).
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_TRIP_LEFT), "About %1$s s left");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_TRIP_LEFT_WAITING),
                "About %1$s s left, not counting the wait");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_MAST_SERVED),
                "Levels from %1$s up are served by the other cranes");
        for (DockJoinStatus.Reason reason : DockJoinStatus.Reason.values()) {
            lang.accept(WareworksLang.key(CraneTrafficLang.dockJoinKey(reason)), switch (reason) {
                case ONE_CRANE -> "Not a crane of warehouse %1$s: this server allows one crane per warehouse";
                case MAX_CRANES -> "Not a crane of warehouse %1$s: it has the %2$s cranes this server allows";
                // The foreign-dock hint: a dock with a controller of its own is a warehouse by itself, and a wall.
                case OWN_CONTROLLER -> "Faces warehouse %1$s, but has a controller of its own: a separate warehouse";
                case PENDING -> "Joins warehouse %1$s as another crane at its next rail check";
            });
        }
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_CRANES), "Cranes: %1$s (%2$s)");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_CRANES_REFUSED),
                "Docks left out: %1$s, this server allows %2$s cranes");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_ROSTER_JOB), "%1$s: %2$s to %3$s, about %4$s s");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_ROSTER_JOB_NO_TIME), "%1$s: %2$s to %3$s");
        for (CraneRoster.Activity activity : CraneRoster.Activity.values()) {
            lang.accept(WareworksLang.key(CraneTrafficLang.rosterKey(activity)), switch (activity) {
                case IDLE -> "%1$s: idle";
                case STORING -> "%1$s: storing";
                case RETRIEVING -> "%1$s: retrieving";
                case SUPPLYING -> "%1$s: supplying";
                case COLLECTING -> "%1$s: collecting";
                case HANDING_OVER -> "%1$s: handing over";
                case FILLING -> "%1$s: filling";
                case POURING -> "%1$s: pouring";
                case RELOCATING -> "%1$s: relocating";
                case WAITING -> "%1$s: waiting for crane %2$s";
                case MOVING_ASIDE -> "%1$s: moving aside for crane %2$s";
                case PAUSED -> "%1$s: paused";
                case UNLOADED -> "%1$s: its chunk is not loaded";
                case STRANDED -> "%1$s: cut off from its dock";
            });
        }
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_HOME_POINT_SERVING_CRANE), "Crane %1$s waits here");
        lang.accept(WareworksLang.key(CraneTrafficLang.GOGGLES_HOME_POINT_SECOND_CRANES),
                "Without effect: this warehouse has more home points than cranes");
        lang.accept(WareworksLang.key(CraneTrafficLang.CRANES_WORKING), "%1$s working");
        lang.accept(WareworksLang.key(CraneTrafficLang.CRANES_WAITING), "%1$s waiting");
        lang.accept(WareworksLang.key(CraneTrafficLang.CRANES_PAUSED), "%1$s paused");
        lang.accept(WareworksLang.key(CraneTrafficLang.CRANES_IDLE), "%1$s idle");
        lang.accept(WareworksLang.key(CraneTrafficLang.TERMINAL_CRANES), "%1$s cranes: %2$s");
        lang.accept(WareworksLang.key(CraneTrafficLang.DISPLAY_CRANE_WAITING_FOR), "%1$s, waiting for crane %2$s");
        lang.accept(WareworksLang.key(CraneTrafficLang.DISPLAY_CRANE_MOVING_ASIDE), "Moving aside for crane %1$s");
        lang.accept(WareworksLang.key(CraneTrafficLang.DISPLAY_CRANE_ROW), "%1$s %2$s");
        lang.accept(WareworksLang.key(CraneTrafficLang.DISPLAY_CRANE_ROW_WAITING), "%1$s Waiting for %2$s");
        lang.accept(WareworksLang.key(CraneTrafficLang.DISPLAY_CRANE_ROW_MOVING_ASIDE), "%1$s Moving aside for %2$s");
        lang.accept(WareworksLang.key(CraneTrafficLang.DISPLAY_CRANE_UNLOADED), "Not loaded");
        lang.accept(WareworksLang.key(CraneTrafficLang.DISPLAY_CRANE_STRANDED), "Cut off");
    }

    /**
     * Create item description of one rack bay ({@code docs/warehouse-system.md} §3.8). The three tiers share every
     * word but {@code stacks} and {@code carries}: the material decides how much a bay holds and what it may carry
     * above it, and nothing else about the block changes with it. Like every description it says what the block is
     * and the one thing the Ponder scenes do not show (issue #22); the goggles and the scenes carry the rest.
     *
     * @param stacks     how much one bay of this tier holds, as it is written in the summary
     * @param carries    the column rule for this tier, as it is written after "Nothing stronger on top:"
     * @param upgradable whether a kit makes this tier the next one (ADR-083); false for the top tier
     */
    private static void rackBayTooltip(BiConsumer<String, String> lang, String block, String stacks, String carries,
                                       boolean upgradable) {
        String summary = "A storage location for _one item type_, " + stacks
                + ". Works _by hand_ too, with no crane at all.";
        String placed = "Nothing _stronger_ on top: " + carries + ".";
        if (upgradable)
            tooltip(lang, "block.wareworks." + block, summary, "When placed", placed,
                    "With an upgrade kit", "Becomes the _next tier_ where it stands, goods included.");
        else
            tooltip(lang, "block.wareworks." + block, summary, "When placed", placed);
    }

    /**
     * Create item description of one upgrade kit (ADR-083): what it makes of which bay, and what stays.
     *
     * @param summary   which bay it fits and what it makes of it
     * @param behaviour what stays, and the column rule
     */
    private static void kitTooltip(BiConsumer<String, String> lang, String item, String summary, String behaviour) {
        tooltip(lang, "item.wareworks." + item, summary, "When used on a bay", behaviour);
    }

    /**
     * Create item description of one fluid bay ({@code docs/warehouse-system.md} §3.9). The two tiers share every word
     * but {@code buckets} and {@code carries}, as the three rack bays do.
     * <p>
     * It is the <b>first of the three places that say breaking a bay loses the fluid</b> (D7) — the goggle line and
     * the warning on the first punch are the other two — and it is the only one of the three a player reads <i>before
     * the block is ever placed</i>, so the "When broken" pair stays however short the rest gets.
     *
     * @param buckets    how much one bay of this tier holds, as it is written in the summary
     * @param carries    the column rule for this tier, as it is written after "Nothing stronger on top:"
     * @param upgradable whether a kit makes this tier the next one (ADR-083); false for the top tier
     */
    private static void fluidBayTooltip(BiConsumer<String, String> lang, String block, String buckets, String carries,
                                        boolean upgradable) {
        String summary = "A storage location for _one fluid_, " + buckets + ". _Pipes_ connect at the back.";
        String placed = "Nothing _stronger_ on top: " + carries + ".";
        if (upgradable)
            tooltip(lang, "block.wareworks." + block, summary, "When placed", placed,
                    "When broken", "_The fluid is lost._",
                    "With an upgrade kit", "Becomes the _next tier_ where it stands, fluid included.");
        else
            tooltip(lang, "block.wareworks." + block, summary, "When placed", placed,
                    "When broken", "_The fluid is lost._");
    }

    /** Create item description: summary plus condition/behaviour pairs ({@code .tooltip.conditionN/behaviourN}). */
    private static void tooltip(BiConsumer<String, String> lang, String descriptionId, String summary,
                                String... conditionBehaviourPairs) {
        if (conditionBehaviourPairs.length % 2 != 0)
            throw new IllegalArgumentException("conditions and behaviours must come in pairs: " + descriptionId);
        String prefix = descriptionId + ".tooltip.";
        lang.accept(prefix + "summary", summary);
        for (int i = 0; i < conditionBehaviourPairs.length / 2; i++) {
            lang.accept(prefix + "condition" + (i + 1), conditionBehaviourPairs[2 * i]);
            lang.accept(prefix + "behaviour" + (i + 1), conditionBehaviourPairs[2 * i + 1]);
        }
    }
}
