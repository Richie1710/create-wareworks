package dev.wareworks.network;

import java.util.Optional;

import dev.wareworks.content.listdesk.ListDeskMenu;
import dev.wareworks.content.station.FluidFillingMenu;
import dev.wareworks.content.station.OptimizerMenu;
import dev.wareworks.content.station.ProductionMenu;
import dev.wareworks.content.station.StockKeeperMenu;
import dev.wareworks.content.station.TerminalCraftOutcome;
import dev.wareworks.content.station.TerminalFluidOutcome;
import dev.wareworks.content.station.TerminalListOutcome;
import dev.wareworks.content.station.TerminalRequestOutcome;
import dev.wareworks.content.station.WarehouseTerminalMenu;
import dev.wareworks.util.WareworksLang;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * The mod's custom payloads and their handlers ({@code docs/architecture.md} ADR-019).
 * <p>
 * Block entity sync covers everything the world renders and the goggles show; payloads exist only for the warehouse
 * terminal screen, whose item list is far too large for a block entity update tag and is needed by exactly one player
 * at a time. All of them are play-phase payloads registered here, on the mod bus, from the {@code Wareworks}
 * constructor.
 * <p>
 * <b>Dist split.</b> The handlers of the clientbound payloads are registered on both sides (the network negotiation
 * requires it) but only ever run on a client, so this class may name the client handler class inside a handler body:
 * the reference is resolved when the method first runs, which never happens on a dedicated server. Nothing else in this
 * package touches client code.
 */
public final class WareworksNetwork {
    /**
     * Payload version; a change makes clients with an older Wareworks fail the connection instead of misbehaving.
     * <p>
     * <b>Bump it whenever the wire form of any payload changes</b> — a field added, removed or reordered, and also a
     * constant inserted into an enum a payload encodes by ordinal ({@link dev.wareworks.content.controller.RequestRejection}),
     * or whenever client and server change which of them applies an interaction. The negotiation only compares this string, and a decoder that reads the fields in the old order fails open rather
     * than loudly: it would show a refusal as an accepted request and then desynchronise the connection.
     * <p>
     * {@code "2"}: M7 added {@code pending} to {@link TerminalResultPayload} and {@code REQUEST_FULL} to
     * {@code RequestRejection}.
     * <p>
     * {@code "3"}: M11 added {@code producing} to {@link TerminalResultPayload}, the producible flag to
     * {@link TerminalStockPayload} and the three production payloads (ADR-024).
     * <p>
     * {@code "4"}: M11 (terminal production UI) added the producible <b>amount</b> to {@link TerminalStockPayload}, so
     * a terminal can offer "everything that can be made" with a number the server computed, and added
     * {@link TerminalOrdersPayload}. An M11 client reading the new stock entries with the old decoder would take the
     * amount's bytes for the next entry's item id, which is exactly the silent misreading this version string exists
     * to prevent.
     * <p>
     * {@code "5"}: M15 (stock rules, issue #3) added {@code RESERVED} to {@code RequestRejection} — a constant an
     * older client would decode as another reason, because {@link TerminalResultPayload} encodes it by ordinal — and
     * the two stock keeper payloads ({@link StockKeeperScreenPayload}, {@link StockKeeperRulePayload}). Part 2 of the
     * same milestone appended three {@code StockRuleStatus} values (also on the wire by ordinal, in both the terminal
     * stock entries and the keeper's screen rows) and gave both payloads a field each — a rule's storage cap and what
     * a paused rule's lost batch cost. Its terminal confirmation then added the acknowledgement to
     * {@link TerminalRequestPayload} — encoded as a tag, so an unknown one reads as "nothing accepted" and the server
     * asks instead of acting — and the new {@link TerminalConfirmPayload}. None of it needs a further bump:
     * {@code "5"} has never been released, so the whole of M15 ships behind one version string.
     * <p>
     * <b>{@code "6"} is M20</b> (recursive production, issue #4, ADR-032): {@code RequestRejection} gained
     * {@code PRODUCTION_PAUSED}, and that enum travels by <b>ordinal</b> in {@link TerminalResultPayload}. Appending a
     * constant shifts nothing, but an older client would read a reason it does not have at all, so the version string
     * makes it fail the connection instead of showing the wrong sentence. The same version covers the four fields an
     * order line gained ({@code ProductionScreenState.OrderView}: the plan it belongs to, its depth in it, its station's
     * address and whether it is waiting for an earlier step), which {@link TerminalOrdersPayload} and
     * {@code ProductionScreenPayload} both carry: they are appended at the end of a line, so a reader of the old shape
     * would stop one line in and desynchronise the rest of the packet. It also covers the stopped products a
     * {@code ProductionScreenPayload} carries after its orders and the new {@link ProductionResumePayload}, which an
     * older client would neither send nor understand. Part 2 appends two more fields to
     * {@link TerminalResultPayload} — the {@code PlanRefusal} behind a refusal and the <b>item it names</b>,
     * which is regularly not the item that was clicked. That enum travels by <b>name</b>, like a
     * {@code StoppedProduct}'s cause, so its declaration order stays free and a client on another build reads an
     * unknown refusal as none rather than as a shifted one. They are written after everything M15 sent, and the item
     * only behind a refusal, so an answer with no plan behind it costs one empty string; a reader of the old shape
     * would still stop at the end of the known fields and leave the rest in the buffer, which is exactly what this
     * version string prevents.
     * <p>
     * <b>{@code "7"} is M23</b> (order a whole list from a clipboard, issue #19, ADR-036): the three list payloads
     * ({@link TerminalListPayload}, {@link TerminalListAnswerPayload}, {@link TerminalListActionPayload}), which an
     * older client would neither send nor understand, and one appended field on {@link TerminalConfirmPayload} — the
     * {@link dev.wareworks.core.terminal.RequestScope} that says whether the answer belongs to the click or to the
     * clipboard order. That field travels by <b>name</b> and is written last, so a reader of the old shape would stop
     * before it and leave bytes in the buffer, which is exactly what this version string prevents.
     * <p>
     * <b>{@code "8"} is M24</b> (sort the terminal's stock list, issue #17, ADR-037): the two sort payloads
     * ({@link TerminalUsagePayload} server → client, {@link TerminalSortPayload} client → server), which an older
     * client would neither send nor understand. Both carry the chosen order by <b>name</b>, and no existing payload's
     * field order moved, so the bump is for the two new types alone.
     * <p>
     * <b>{@code "9"} is M32</b> (crafting at the terminal, issue #24, slice 1, ADR-059): the three crafting payloads
     * ({@link TerminalCraftPayload} client → server, {@link TerminalCraftViewPayload} and
     * {@link TerminalCraftAnswerPayload} server → client), which an older client would neither send nor understand.
     * Their actions and results travel by <b>name</b>, and no existing payload's field order moved, so the bump is for
     * the three new types alone. Each later slice of the issue that changes the wire bumps it again.
     * <p>
     * <b>{@code "10"} is slice 2 of issue #24</b> (Fetch at the crafting panel, ADR-062): the two craft order payloads
     * ({@link TerminalCraftOrderPayload} client → server, {@link TerminalCraftOrderStatePayload} server →
     * client), which an older client would neither send nor understand; two fields appended to
     * {@link TerminalCraftAnswerPayload} (the plan refusal by name and the measured question) and one to the
     * clipboard order's {@link TerminalListPayload} (why its last portion was refused), which a reader of the old shape
     * would stop before and leave in the buffer; the Fetch's values of {@code TerminalCraftResult} and the scope
     * {@link dev.wareworks.core.terminal.RequestScope#CRAFT} on {@link TerminalConfirmPayload}, both by name, which an
     * older client would read as a plain refusal and as a click — and answer in the wrong place; and the question an
     * answer was given to, in {@link TerminalListActionPayload} as in the craft order's payload, before the
     * acknowledgement, which a reader of the old shape would take for the acknowledgement's tag.
     * <p>
     * <b>{@code "11"} is slice 3 of issue #24</b> (missing ingredients and the chain offer): the Fetch question in
     * {@link TerminalCraftAnswerPayload} gained two fields after its named lines — why no production chain makes up
     * for the ingredient that binds, by name, and the item that reason names — which a reader of the old shape would
     * stop before and leave in the buffer. No new payload type.
     * <p>
     * <b>{@code "12"} is slice 4 of issue #24</b> (a recipe viewer's transfer button lays a recipe into the crafting
     * panel): the new {@link TerminalCraftLayPayload} (client → server), which an older server would not understand;
     * one field appended to {@link TerminalCraftViewPayload} — the grid the server laid, with its number, recipe and
     * whether to fold the panel out — which a reader of the old shape would stop before and leave in the buffer; and
     * the values {@code LAID} and {@code NOT_LAID} of {@code TerminalCraftResult}, by name, which an older client
     * would read as a plain refusal.
     * <p>
     * <b>{@code "13"} is M27</b> (order to a package door from the warehouse terminal, issue #18, ADR-065 D12): the
     * package door a click delivers to, as an optional block position, in {@link TerminalRequestPayload} before the
     * acknowledgement — which a reader of the old shape would take for the acknowledgement's tag — echoed in
     * {@link TerminalConfirmPayload} before the scope and in {@link TerminalResultPayload} right after the rejection,
     * both of which a reader of the old shape would misread from there on; the new {@link TerminalDoorsPayload} (server →
     * client), which an older client would not understand; and the two constants {@code NOT_A_DOOR} and
     * {@code DOOR_IGNORES_REDSTONE} appended to {@code RequestRejection}, which travels by ordinal and which an older
     * client would read as no reason at all. Nothing is saved for any of it.
     * <p>
     * <b>{@code "14"} is issue #30</b>: a click with an item on a storage filter slot (Warehouse Interface, Rack Bay,
     * Fluid Bay) is applied by the server on the press ({@code StorageFilterClicks}), and the client no longer starts
     * Create's warmup or sends its release {@code ValueSettingsPacket} for it. No payload's bytes changed, but the two
     * sides disagree about who applies the click: a newer client on an older server would set nothing and say nothing.
     * So the versions must not mix.
     * <p>
     * <b>{@code "15"} is issue #34</b> (the Warehouse Crafter Feeder, ADR-067): {@link ProductionScreenPayload}'s
     * {@code ProductionScreenState} carries the crafter feeder flag and one pattern check per slot, appended after the
     * stopped products, which a reader of the old shape would stop before and leave in the buffer; the check travels by
     * ordinal ({@code CrafterPatternCheck}), which an older client could not read at all. No new payload type.
     * <p>
     * <b>{@code "16"} is issue #35</b> (up to 36 production patterns, ADR-068): {@link ProductionScreenPayload}'s
     * {@code ProductionScreenState} may carry up to 36 patterns, pattern checks and stopped products (was 8). The bytes
     * did not change, but a reader with the old bound of 8 stops in the middle of the 9th pattern and reads its entries
     * as the order count, so the versions must not mix. No new payload type, no new field.
     * <p>
     * <b>{@code "17"} is issue #36</b> (the clipboard list question as a table, ADR-069): the list question in
     * {@link TerminalListAnswerPayload} carries one row per entry — its split, the planner's refusal by name with the
     * item it names, and the missing materials — instead of totals and five named entries. A reader of the old shape
     * would read the first row as totals, so the versions must not mix. {@link TerminalListActionPayload} is unchanged.
     * <p>
     * <b>{@code "18"} is M31</b> (asking the warehouse for a fluid, issue #21, ADR-073): {@link TerminalStockPayload}
     * gained its fluid half after the item entries — the fluid cells and this terminal's fill lines
     * ({@code content.station.TerminalFluids}), one zero byte when they did not change — which a reader of the old shape
     * would stop before and leave in the buffer; the two fluid payloads ({@link TerminalFluidRequestPayload} client →
     * server, {@link TerminalFluidQuestionPayload} server → client), which an older build would neither send nor
     * understand; and {@code RequestRejection.NO_EMPTY_CONTAINERS}, appended to an enum {@link TerminalResultPayload}
     * encodes by ordinal, which an older client would read as no reason at all. The cancel mark of a fill line reuses
     * {@link ProductionCancelPayload} unchanged: the server now also resolves its id against this terminal's fill
     * requests, so an older server would ignore the click. Nothing new is saved for any of it. A stock keeper row of
     * the screen's state ({@code StockKeeperScreenState.RowView}) also gained what it counts and its container's
     * capacity at its end, which an older reader would leave in the buffer, and {@link StockKeeperRulePayload} gained
     * the field value {@code StockKeeperRules.FIELD_UNIT}, which an older server would ignore.
     * <p>
     * <b>{@code "19"} is issue #14</b> (several cranes on one rail network, ADR-075): the terminal status in
     * {@link TerminalStatusPayload} carries the number of cranes and how many of them work, wait for another crane's
     * rails and are paused, appended after the crane's pause reason, which a reader of the old shape would stop before
     * and leave in the buffer. No new payload type.
     * <p>
     * <b>{@code "20"} is ADR-076</b> (a recipe viewer's transfer button at a production station): the new
     * {@link ProductionPatternLayPayload} (client → server), which an older server would not understand. Nothing else
     * changed.
     * <p>
     * <b>{@code "21"} is issue #44</b> (the Warehouse Remote, ADR-077): the extra data a terminal screen is opened with
     * gained the terminal's dimension and whether the screen was opened from afar, after the block position and the
     * buffer slot count. An older client would leave both in the buffer, look the terminal up in its own dimension and
     * close a screen opened from afar at once; an older server would send neither, and a newer client would read past
     * the end. Client and server also changed which of them may move items through a screen opened from afar (its
     * slots are locked on both sides). No payload type changed.
     * <p>
     * <b>{@code "22"} is issue #46</b> (the Warehouse Optimizer, ADR-079): the two optimizer payloads
     * ({@link OptimizerActionPayload} client → server, {@link OptimizerScreenPayload} server → client), which an older
     * build would neither send nor understand; and {@code CraneRoster.Activity.RELOCATING}, inserted after
     * {@code FILLING} into an enum the crane list of the controller's goggle data carries by ordinal, which an older
     * client would read as the activity after it. The goggle data is no payload, but it crosses the same connection, so
     * the versions must not mix. A crane's {@code RELOCATE} job saved by this build is dropped by an older one, which
     * spills what it carried at the dock.
     * <p>
     * <b>{@code "23"} is issue #45</b> (the Schematicannon Requester, ADR-080): no payload changed, but a new block
     * did. NeoForge's registry sync only refuses a client that lacks a key the server has, so an older client is kept
     * off a newer server, but a newer client would join an older server and find no requester there. The version was
     * raised for the release so that mixed pairs are refused both ways.
     * <p>
     * <b>{@code "24"} is issue #45 again</b> (the requester has items made, ADR-081): no payload changed, but the
     * requester's goggle data gained four statuses ({@code MAKING}, {@code CANNOT_MAKE}, {@code MAKING_STOPPED},
     * {@code PRODUCTION_BUSY}), which an older client reads as "no remote", and the plan refusal, the item it is about
     * and each row's made part, which an older client never shows. The goggle data is no payload, but it crosses the
     * same connection, so the versions must not mix.
     * <p>
     * <b>{@code "25"} is ADR-082</b> (filter cells in production patterns): {@link ProductionScreenPayload}'s
     * {@code ProductionScreenState} gained the filter flag of every pattern entry, the filter views after the checks,
     * and the items an order line uses after {@code waitingForStep}; a reader of the old shape would misread the entries
     * and leave the rest in the buffer. {@link TerminalOrdersPayload} carries the same order lines.
     * {@link ProductionPatternLayPayload} gained one optional item tag per cell after its count, which an older server
     * would read as the next cell. {@code CrafterPatternCheck.FILTER_NOT_CHECKABLE} (by ordinal),
     * {@code FeederStatus.FILTER_ITEM_REFUSED} (by name) and {@code PlanRefusal.NO_MATCHING_ITEM} (by name) are new.
     * {@link ProductionPatternPayload} is unchanged: the server tells a filter cell from the item. Saves gained
     * {@code Filter} on pattern entries and {@code Choice} on supply lines, and an order may hold up to 72 lines; an older
     * build reads a filter cell as an exact ingredient that is never in stock.
     * <p>
     * <b>{@code "26"} is ADR-083</b> (rack and fluid bay upgrade kits): no payload changed, but three new items did
     * ({@code rack_upgrade_kit_andesite}, {@code rack_upgrade_kit_brass}, {@code fluid_bay_upgrade_kit_brass}), and so
     * did a data component: ADR-084's {@code hand_truck_pallet}, a pallet carried on a hand truck, synced with every
     * stack that has one. As for {@code "23"}, NeoForge's registry sync only keeps an older client off a newer server,
     * so the version is raised for mixed pairs to be refused both ways. An older build cannot decode the component and
     * drops a truck that carries a pallet from the inventory, so pallets are set down before going back.
     * <p>
     * <b>{@code "27"} is ADR-085</b> (M36, the Recipe Selector): {@link ProductionScreenPayload}'s
     * {@code ProductionScreenState} carries a selector view and the per-slot selector checks after its filter views, and
     * every {@code OrderView} (also in {@link TerminalOrdersPayload}) a selector wait and its item after the items it
     * uses; a reader of the old shape would leave them in the buffer. The new {@link ProductionSelectorPayload} (client
     * → server) switches a station's selector off. New blocks ({@code recipe_selector}, {@code ender_recipe_selector}),
     * the {@code selector_link} item component, and the goggle data of the production station and of the two selectors
     * grew; a box's recipe slip is vanilla {@code custom_data} and needs no version.
     * <p>
     * <b>{@code "28"} is package mode</b> (issue #40): {@code RequestRejection} grew {@code PACKAGE_MODE} and
     * {@code DOOR_STRIPS_ADDRESS} at its end, and {@code TerminalResultPayload} carries a reason by ordinal, so an older
     * client would read them as nothing it knows. The craft and list results, the requester status and the door states
     * that grew travel by name. Package mode's terminal (issue #40, slice S4) belongs to the same version: every
     * {@link TerminalStockPayload} entry ends with a package-group flag and, for the row of an address, its content
     * summary; the new {@link TerminalPackageOrderPayload} (server → client) carries the address order's line; and
     * {@code RequestRejection} grew {@code PACKAGE_ORDER_ELSEWHERE} after the two above. The cancel mark of that line
     * goes through the unchanged {@link ProductionCancelPayload}, whose id the server now also resolves against the
     * terminal's address order. Package mode's stock rules (slice S5) too: a stock keeper row's unit
     * ({@code RuleUnit}, which grew {@code PACKAGES}) travels in {@code StockKeeperScreenState} by ordinal instead of the
     * old fluid flag, and an input's goggle data may carry the address of a box refused at a rule's maximum. The
     * server also tells each player at login whether package mode is on ({@link PackageModeSwitchPayload}).
     * <p>
     * <b>{@code "29"} is the unreleased version after 0.24.0-beta</b>, raised once for it: {@link OptimizerScreenPayload}'s
     * {@code OptimizerScreenState} carries the {@code misaligned} flag after {@code linked} (issue #52) and every row a
     * reason after its pip (issue #53, {@code RelocationReason} by ordinal + 1); a reader of the old shape would misread
     * the rows. A Warehouse Input's goggle data may carry why its items wait ({@code NotStored}, by name), and the store
     * reason {@code NO_LOCATION_FOR_TYPE} is new; both travel by name.
     * <p>
     * <b>{@code "30"} is the unreleased version after 0.25.0-beta</b>: {@code OptimizerScreenState} carries the merge flag
     * of the order after its trips left and every row the number of places the item lies in after its reason (issue
     * #57, ADR-088), and {@code RelocationReason} has three more values; {@code OptimizerAction} gained MERGE and
     * MERGE_ROW (by name).
     * <p>
     * <b>{@code "31"} is issue #55</b> (fluid ingredients in production patterns, ADR-089): {@link ProductionPatternPayload}
     * gained an optional fluid id after its count (a fluid cell is edited through entry indices after the pattern's own
     * cells), and {@code ProductionScreenState} carries the fluid cells of each slot after the selector checks; a reader
     * of the old shape would leave them in the buffer. {@code CrafterPatternCheck} gained {@code FLUID_CELL} (by
     * ordinal, appended). The production station's goggle data may carry a count of patterns with a fluid. Saves gained
     * the optional {@code FluidCells} list on a pattern slot; an older build ignores it, so a pattern that has only fluid
     * cells and an item result loses its fluid on the next save.
     * <p>
     * <b>{@code "32"} is the unreleased version after 0.28.0-beta</b>: {@code RestockOutcome} grew {@code FLUID_PATTERN}
     * at its end, and every row of {@code StockKeeperScreenState} carries the outcome by ordinal, so an older client
     * would read it as "this rule applies nothing".
     * <p>
     * <b>{@code "33"} is the List Desk</b> (issue #59): {@link ListDeskActionPayload} (client → server) and
     * {@link ListDeskStatePayload} (server → client) are new; nothing else changed shape.
     * <p>
     * <b>{@code "34"} is the Crane Beacon</b> (crane lights): a new item ({@code wareworks:crane_beacon}) that an older
     * client does not know, and the dock's client packet may carry the {@code Upgrades} list and the {@code Stuck}
     * flag.
     * <p>
     * <b>{@code "35"} is the Crane Fluid Tank</b> (issue #70, ADR-093): a new item ({@code wareworks:crane_fluid_tank})
     * with a new data component ({@code wareworks:crane_tank_content}) that an older client does not know, the dock's
     * {@code Upgrades} list may hold a tank beside the beacon, and its client packet may carry the tank's fluid
     * ({@code CraneTank}).
     * <p>
     * <b>{@code "36"} is the fluid intake and fluid output</b> (issue #77, ADR-094): new blocks
     * ({@code wareworks:fluid_intake}, {@code wareworks:fluid_output}) that an older client does not know, whose client
     * packets carry new tags (the intake's {@code IntakeTank} and {@code FluidGoggleSummary}), and three new crane job
     * types an older build drops.
     * <p>
     * <b>{@code "37"} is the fluid filling station</b> (ADR-095): a new block ({@code wareworks:fluid_filling_station})
     * and menu type an older client does not know, whose client packet carries new tags ({@code Selected},
     * {@code LastFill}, {@code FillSummary}), and two new payloads: {@link FluidFillingSelectPayload} (client → server)
     * and {@link FluidFillingRowsPayload} (server → client).
     * <p>
     * <b>{@code "38"} is production patterns with a fluid result</b> (issue #82, ADR-096): {@link ProductionPatternPayload}
     * gained entry {@code 12} (the fluid result, {@code count} in mB), {@link ProductionPatternLayPayload} an appended
     * optional fluid result after its fluid cells, and {@code ProductionScreenState} an appended section of the slots
     * that make a fluid ({@code PatternView#fluidResult}). Saves gained the optional {@code FluidResult} tag on a pattern
     * slot; an older build ignores it and reads such a slot as a pattern without a result. A
     * {@code StoppedProduct} gained an appended {@code fluid} flag (a fluid's own safety stop) and
     * {@code ProductionScreenState.OrderView} an appended optional fluid id (an order that makes a fluid, its amounts in
     * mB), which the terminal's order payload carries too. Saves gained the order tag {@code ResultFluid} (written
     * instead of {@code Result}, so an older build drops such an order) and the controller tag {@code FluidPauses}.
     * The terminal's fluid make offer appends to three more: {@link TerminalFluidQuestionPayload} an optional fluid make
     * (the made fluid's container portions and the containers made for it), the acknowledgement of
     * {@link TerminalFluidRequestPayload} the made fluid in mB and the made container count, and
     * {@code TerminalFluids.Row} (in {@link TerminalStockPayload}) a {@code makeableFluid} flag; its state travels by
     * name, so the appended {@code MAKEABLE} reads as {@code OK} on a build that does not know it.
     * <p>
     * <b>{@code "39"} is restock through patterns that use fluids</b> (issue #83, ADR-097): {@code RestockOutcome}
     * ordinal 12 means {@code WAITING_FOR_FLUID} (it was {@code FLUID_PATTERN}) and 13..16 are appended
     * ({@code NO_TANK_CRANE}, {@code STATION_TOO_SMALL}, {@code NO_FLUID_BAY}, {@code NO_FLUID_INTAKE});
     * {@code StockKeeperScreenState.RowView} carries a missing fluid as its filled bucket in the missing item it
     * already had, so its wire format is unchanged but an older build would read ordinal 12 wrongly.
     * <p>
     * <b>{@code "40"} is Recipe Selector stations that make a fluid</b> (issue #91, ADR-099): {@code SelectorWait}
     * ordinals 24..26 are appended ({@code NO_FLUID_RETURN}, {@code FLUID_RETURN_MISSING}, {@code FLUID_NO_BUCKET}).
     * {@code RestockOutcome} ordinal 17 ({@code NO_FLUID_RETURN}) and {@code RequestRejection.NO_FLUID_RETURN} (by
     * ordinal in {@link TerminalResultPayload}) are appended; {@code FluidRowState.NO_FLUID_RETURN} travels by name, so
     * an older build would read it as {@code OK}. {@code ProductionScreenState.OrderView} gains an appended optional
     * {@code selectorWaitFluid} (the fluid a wait names, R8) and {@code SelectorView} appended {@code selectionFluid},
     * {@code holdFluid}, {@code fluidReturn} and {@code fluidPatternsWithoutReturn}.
     */
    public static final String VERSION = "40";

    private WareworksNetwork() {
    }

    /** Mod-bus listener, added in the {@code Wareworks} constructor. */
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);
        registrar.playToClient(TerminalStockPayload.TYPE, TerminalStockPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalStock);
        registrar.playToClient(TerminalStatusPayload.TYPE, TerminalStatusPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalStatus);
        registrar.playToClient(TerminalResultPayload.TYPE, TerminalResultPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalResult);
        registrar.playToClient(TerminalOrdersPayload.TYPE, TerminalOrdersPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalOrders);
        registrar.playToClient(TerminalConfirmPayload.TYPE, TerminalConfirmPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalConfirm);
        registrar.playToClient(TerminalDoorsPayload.TYPE, TerminalDoorsPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalDoors);
        registrar.playToServer(TerminalRequestPayload.TYPE, TerminalRequestPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalRequest);
        registrar.playToServer(TerminalFluidRequestPayload.TYPE, TerminalFluidRequestPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalFluidRequest);
        registrar.playToClient(TerminalFluidQuestionPayload.TYPE, TerminalFluidQuestionPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalFluidQuestion);
        registrar.playToClient(TerminalListPayload.TYPE, TerminalListPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalList);
        registrar.playToClient(TerminalListAnswerPayload.TYPE, TerminalListAnswerPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalListAnswer);
        registrar.playToServer(TerminalListActionPayload.TYPE, TerminalListActionPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalListAction);
        registrar.playToClient(TerminalUsagePayload.TYPE, TerminalUsagePayload.STREAM_CODEC,
                WareworksNetwork::onTerminalUsage);
        registrar.playToServer(TerminalSortPayload.TYPE, TerminalSortPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalSort);
        registrar.playToServer(TerminalCraftPayload.TYPE, TerminalCraftPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalCraft);
        registrar.playToClient(TerminalCraftViewPayload.TYPE, TerminalCraftViewPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalCraftView);
        registrar.playToClient(TerminalCraftAnswerPayload.TYPE, TerminalCraftAnswerPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalCraftAnswer);
        registrar.playToServer(TerminalCraftOrderPayload.TYPE, TerminalCraftOrderPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalCraftOrder);
        registrar.playToClient(TerminalCraftOrderStatePayload.TYPE, TerminalCraftOrderStatePayload.STREAM_CODEC,
                WareworksNetwork::onTerminalCraftOrderState);
        registrar.playToServer(TerminalCraftLayPayload.TYPE, TerminalCraftLayPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalCraftLay);
        registrar.playToClient(TerminalPackageOrderPayload.TYPE, TerminalPackageOrderPayload.STREAM_CODEC,
                WareworksNetwork::onTerminalPackageOrder);
        registrar.playToClient(PackageModeSwitchPayload.TYPE, PackageModeSwitchPayload.STREAM_CODEC,
                WareworksNetwork::onPackageModeSwitch);
        registrar.playToClient(ProductionScreenPayload.TYPE, ProductionScreenPayload.STREAM_CODEC,
                WareworksNetwork::onProductionScreen);
        registrar.playToServer(ProductionPatternPayload.TYPE, ProductionPatternPayload.STREAM_CODEC,
                WareworksNetwork::onProductionPattern);
        registrar.playToServer(ProductionPatternLayPayload.TYPE, ProductionPatternLayPayload.STREAM_CODEC,
                WareworksNetwork::onProductionPatternLay);
        registrar.playToServer(ProductionCancelPayload.TYPE, ProductionCancelPayload.STREAM_CODEC,
                WareworksNetwork::onProductionCancel);
        registrar.playToServer(ProductionResumePayload.TYPE, ProductionResumePayload.STREAM_CODEC,
                WareworksNetwork::onProductionResume);
        registrar.playToServer(ProductionSelectorPayload.TYPE, ProductionSelectorPayload.STREAM_CODEC,
                WareworksNetwork::onProductionSelector);
        registrar.playToClient(StockKeeperScreenPayload.TYPE, StockKeeperScreenPayload.STREAM_CODEC,
                WareworksNetwork::onStockKeeperScreen);
        registrar.playToServer(StockKeeperRulePayload.TYPE, StockKeeperRulePayload.STREAM_CODEC,
                WareworksNetwork::onStockKeeperRule);
        registrar.playToClient(OptimizerScreenPayload.TYPE, OptimizerScreenPayload.STREAM_CODEC,
                WareworksNetwork::onOptimizerScreen);
        registrar.playToServer(OptimizerActionPayload.TYPE, OptimizerActionPayload.STREAM_CODEC,
                WareworksNetwork::onOptimizerAction);
        registrar.playToServer(ListDeskActionPayload.TYPE, ListDeskActionPayload.STREAM_CODEC,
                WareworksNetwork::onListDeskAction);
        registrar.playToClient(ListDeskStatePayload.TYPE, ListDeskStatePayload.STREAM_CODEC,
                WareworksNetwork::onListDeskState);
        registrar.playToServer(FluidFillingSelectPayload.TYPE, FluidFillingSelectPayload.STREAM_CODEC,
                WareworksNetwork::onFluidFillingSelect);
        registrar.playToClient(FluidFillingRowsPayload.TYPE, FluidFillingRowsPayload.STREAM_CODEC,
                WareworksNetwork::onFluidFillingRows);
    }

    // --- server --------------------------------------------------------------------------------------------------

    /**
     * A player asked their open terminal screen for items, delivered here or to one of the warehouse's package doors
     * (M27, issue #18, ADR-065). The payload is only a hint: the menu the player really has open decides, and the
     * terminal validates player, amount, aisle, door and item against the server's own state.
     * <p>
     * A cost the player has not accepted is answered with the question and nothing else: no request was made (M15
     * part 2, docs/warehouse-system.md §3.6.6). The screen puts it up, and a confirmation comes back as another request
     * payload, which is measured again. Either answer names the door the server measured the click for
     * ({@link TerminalRequestAnswers}).
     */
    private static void onTerminalRequest(TerminalRequestPayload payload, IPayloadContext context) {
        Player player = context.player();
        Optional<TerminalRequestOutcome> outcome = WarehouseTerminalMenu.submitRequest(player, payload.containerId(),
                payload.key(), payload.amount(), payload.acknowledged(), payload.door());
        if (outcome.isEmpty() || !(player instanceof ServerPlayer serverPlayer))
            return;
        PacketDistributor.sendToPlayer(serverPlayer, TerminalRequestAnswers.answer(payload, outcome.get()));
    }

    /**
     * A player clicked a fluid cell of their open terminal screen, or pressed Fetch in its fluid question (M31, issue
     * #21, ADR-073). The payload is only a hint: the menu the player really has open decides, and the terminal
     * validates reach, amount, aisle, door and fluid against the server's own state. A fluid request always asks
     * first, so the first answer is the question ({@link TerminalFluidQuestionPayload}); a Fetch whose numbers still
     * name exactly the question the server measures now is carried out and answered like an item click
     * ({@link TerminalResultPayload}), both naming the door the server used.
     */
    private static void onTerminalFluidRequest(TerminalFluidRequestPayload payload, IPayloadContext context) {
        Player player = context.player();
        Optional<TerminalFluidOutcome> outcome = WarehouseTerminalMenu.submitFluidRequest(player,
                payload.containerId(), payload.fluid(), payload.amountMb(), payload.acknowledged(), payload.door());
        if (outcome.isEmpty() || !(player instanceof ServerPlayer serverPlayer))
            return;
        PacketDistributor.sendToPlayer(serverPlayer, TerminalRequestAnswers.answer(payload, outcome.get()));
    }

    /**
     * A player pressed one of the clipboard order's buttons in their open terminal screen (M23, issue #19,
     * {@code docs/warehouse-system.md} §3.4.4).
     * <p>
     * The payload is only a hint: the menu the player really has open decides which terminal is meant, the terminal
     * re-validates reach and aisle, and it acts on the clipboard in its <b>own</b> list slot. A Fetch whose three
     * numbers do not cover what the list really costs is answered with the question and nothing else — no request, no
     * production order, no promise — exactly as a click that crosses a reserve is ({@code §3.6.6}).
     */
    private static void onTerminalListAction(TerminalListActionPayload payload, IPayloadContext context) {
        Player player = context.player();
        Optional<TerminalListOutcome> outcome = WarehouseTerminalMenu.submitListAction(player, payload.containerId(),
                payload.action(), payload.acceptedMissing(), payload.acceptedProducing(), payload.acceptedDropped(),
                payload.acknowledged(), payload.question());
        if (outcome.isEmpty() || !(player instanceof ServerPlayer serverPlayer))
            return;
        PacketDistributor.sendToPlayer(serverPlayer, new TerminalListAnswerPayload(payload.containerId(),
                outcome.get().result(), outcome.get().question()));
    }

    /**
     * A player pressed the sort button on their open terminal screen (M24, issue #17, ADR-037).
     * <p>
     * The payload is only a hint: the menu the player really has open decides, the order is read by name and an
     * unknown one reads as the default. Nothing is requested and no item moves — this stores one enum constant on that
     * player, so their terminals open in the same order next time, on any terminal and after a reconnect.
     */
    private static void onTerminalSort(TerminalSortPayload payload, IPayloadContext context) {
        WarehouseTerminalMenu.submitSort(context.player(), payload.containerId(), payload.sort());
    }

    /**
     * A player used the crafting panel of their open terminal screen (M32, issue #24, ADR-059): a changed grid to
     * preview, or a click on the result to craft.
     * <p>
     * The payload is only a hint: the menu the player really has open decides which terminal is meant, the terminal
     * re-validates reach, and the recipe is resolved on the server for the grid's exact keys. A preview is answered by
     * the menu's next push ({@link TerminalCraftViewPayload}); a craft is answered here, to the acting player only.
     * The crafted items need no packet of their own: they are in the menu's slots, which vanilla syncs.
     */
    private static void onTerminalCraft(TerminalCraftPayload payload, IPayloadContext context) {
        Player player = context.player();
        Optional<TerminalCraftOutcome> outcome = WarehouseTerminalMenu.submitCraft(player, payload.containerId(),
                payload.action(), payload.cells(), payload.hint());
        if (outcome.isEmpty() || !(player instanceof ServerPlayer serverPlayer))
            return;
        PacketDistributor.sendToPlayer(serverPlayer, TerminalCraftAnswerPayload.of(payload.containerId(),
                outcome.get()));
    }

    /**
     * A player pressed Fetch on the crafting panel of their open terminal screen, or one of the buttons of the craft
     * order it started (issue #24, slice 2, ADR-062).
     * <p>
     * The payload is only a hint: the menu the player really has open decides which terminal is meant, the terminal
     * re-validates reach and aisle, the recipe is resolved on the server, and the whole fetch is measured on the server
     * before anything is requested. A Fetch whose consent does not cover what it would really bring is answered with
     * the question and nothing else — no request, no promise — exactly as a clipboard's Fetch is. The answer goes to
     * the acting player only; the order's state reaches every screen at the terminal with the menus' own pushes.
     */
    private static void onTerminalCraftOrder(TerminalCraftOrderPayload payload, IPayloadContext context) {
        Player player = context.player();
        Optional<TerminalCraftOutcome> outcome = WarehouseTerminalMenu.submitCraftOrder(player, payload);
        if (outcome.isEmpty() || !(player instanceof ServerPlayer serverPlayer))
            return;
        PacketDistributor.sendToPlayer(serverPlayer, TerminalCraftAnswerPayload.of(payload.containerId(),
                outcome.get()));
    }

    /**
     * A recipe viewer laid a recipe into the crafting panel of the player's open terminal screen (issue #24, slice 4).
     * <p>
     * The payload is only a hint: the menu the player really has open decides which terminal is meant and must be the
     * terminal the payload names, the terminal re-validates reach and the lock of a running craft order, the server
     * picks one item per cell from the payload's candidates by its own buffer and stock, and the picked grid is checked
     * against the server's recipe manager. Nothing moves and nothing is requested. The answer goes to the acting player
     * only; the laid grid itself follows with the menu's next push ({@link TerminalCraftViewPayload#lay()}).
     */
    private static void onTerminalCraftLay(TerminalCraftLayPayload payload, IPayloadContext context) {
        Player player = context.player();
        Optional<TerminalCraftOutcome> outcome = WarehouseTerminalMenu.submitCraftLay(player, payload);
        if (outcome.isEmpty() || !(player instanceof ServerPlayer serverPlayer))
            return;
        PacketDistributor.sendToPlayer(serverPlayer, TerminalCraftAnswerPayload.of(payload.containerId(),
                outcome.get()));
    }

    /**
     * A player edited a pattern in their open production station screen. The payload moves no item: the server writes
     * a ghost entry into the station's pattern slot after resolving the menu the player really has open
     * ({@code docs/warehouse-system.md} §3.5).
     */
    private static void onProductionPattern(ProductionPatternPayload payload, IPayloadContext context) {
        ProductionMenu.submitPattern(context.player(), payload.containerId(), payload.pattern(), payload.entry(),
                payload.key(), payload.count(), payload.fluid());
    }

    /**
     * A recipe viewer's "+" at a production station (ADR-076). The new pattern arrives with the next push of the screen,
     * and a refusal is said over the hotbar, since the screen has no status row.
     */
    private static void onProductionPatternLay(ProductionPatternLayPayload payload, IPayloadContext context) {
        Player player = context.player();
        ProductionMenu.submitLay(player, payload).ifPresent(result -> {
            switch (result) {
                case LAID -> {
                }
                case NOT_A_RECIPE -> player.displayClientMessage(
                        WareworksLang.translateDirect(WareworksLang.PRODUCTION_LAY_NOT_A_RECIPE), true);
                case MAKES_ITS_INGREDIENT -> player.displayClientMessage(
                        WareworksLang.translateDirect(WareworksLang.PRODUCTION_LAY_MAKES_INGREDIENT), true);
                case UNKNOWN_FLUID -> player.displayClientMessage(
                        WareworksLang.translateDirect(WareworksLang.PRODUCTION_LAY_UNKNOWN_FLUID), true);
            }
        });
    }

    /**
     * A player gave up on a production order, from the station's pattern screen or from a warehouse terminal
     * ({@code docs/warehouse-system.md} §3.5, §3.4.2). One payload serves both screens because the request is the same
     * one — an order id — and because <b>which</b> screen may cancel it is not decided by the payload but by the menu
     * that player really has open: each of the two resolves the id against its own state and refuses everything else
     * (the station its own orders, the terminal its aisle's). A player with neither screen open reaches nothing, and a
     * menu that is not the named one answers empty without spending any budget, which is why trying both is safe.
     * <p>
     * Cancelling moves no item.
     */
    private static void onProductionCancel(ProductionCancelPayload payload, IPayloadContext context) {
        Player player = context.player();
        if (ProductionMenu.submitCancel(player, payload.containerId(), payload.orderId()).isEmpty())
            WarehouseTerminalMenu.submitCancel(player, payload.containerId(), payload.orderId());
    }

    /**
     * A player lifted the <b>safety stop</b> from inside a production station's screen (M20, issue #4, ADR-032): the
     * stopped row says which of this station's products the warehouse has stopped making, and a click on it says that the
     * machine behind the station is worth another batch.
     * <p>
     * The payload carries no item ({@link ProductionResumePayload}): the station's own patterns decide what may be
     * resumed, so nothing here is trusted. It moves no item and answers the player with what was lifted and what it cost.
     */
    private static void onProductionResume(ProductionResumePayload payload, IPayloadContext context) {
        ProductionMenu.submitResume(context.player(), payload.containerId());
    }

    /**
     * A player clicked the Recipe Selector row of a production station's screen (ADR-085): the red mark switches the
     * selector off. The payload names only the menu and the action; the station decides whether it may.
     */
    private static void onProductionSelector(ProductionSelectorPayload payload, IPayloadContext context) {
        ProductionMenu.submitSelector(context.player(), payload.containerId(), payload.action());
    }

    /**
     * A player edited a rule in their open warehouse stock keeper screen. The payload moves no item: the server writes
     * a ghost item and three clamped numbers into the keeper's row after resolving the menu the player really has open
     * ({@code docs/warehouse-system.md} §3.6).
     */
    private static void onStockKeeperRule(StockKeeperRulePayload payload, IPayloadContext context) {
        StockKeeperMenu.submitRule(context.player(), payload.containerId(), payload.row(), payload.field(),
                payload.key(), payload.value());
    }

    /**
     * A player clicked in their open Warehouse Optimizer screen (issue #46, ADR-079). The payload moves no item: the
     * server writes a ghost item into a row, reads the clipboard on its own copy of the player's cursor, or asks the
     * warehouse to start or stop an order, after resolving the menu the player really has open. An action this build
     * does not know does nothing.
     */
    private static void onOptimizerAction(OptimizerActionPayload payload, IPayloadContext context) {
        payload.action().ifPresent(action -> OptimizerMenu.submit(context.player(), payload.containerId(), action,
                payload.row(), payload.key()));
    }

    /**
     * A player clicked in their open List Desk screen (issue #59). The payload moves no item: the server edits the
     * desk's list of ghosts, or writes or reads the clipboard in the desk's own slot, after resolving the menu the player
     * really has open. An action this build does not know does nothing.
     */
    private static void onListDeskAction(ListDeskActionPayload payload, IPayloadContext context) {
        payload.action().ifPresent(action -> ListDeskMenu.submit(context.player(), payload.containerId(), action,
                payload.index(), payload.key(), payload.seen(), payload.amount()));
    }

    /**
     * A player clicked a fluid cell in their open fluid filling station screen (ADR-095): the station selects that
     * fluid, or clears its selection for an empty one. Resolved against the menu the player really has open.
     */
    private static void onFluidFillingSelect(FluidFillingSelectPayload payload, IPayloadContext context) {
        FluidFillingMenu.submitSelect(context.player(), payload.containerId(), payload.fluid());
    }

    // --- client --------------------------------------------------------------------------------------------------

    private static void onTerminalStock(TerminalStockPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onStock(payload);
    }

    private static void onTerminalStatus(TerminalStatusPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onStatus(payload);
    }

    private static void onTerminalResult(TerminalResultPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onResult(payload);
    }

    private static void onTerminalOrders(TerminalOrdersPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onOrders(payload);
    }

    private static void onTerminalConfirm(TerminalConfirmPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onConfirm(payload);
    }

    /** What a click on a fluid cell of the open screen would mean, asked before anything is promised (M31). */
    private static void onTerminalFluidQuestion(TerminalFluidQuestionPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onFluidQuestion(payload);
    }

    /** The package doors a click at the open screen may deliver to (M27, issue #18). */
    private static void onTerminalDoors(TerminalDoorsPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onDoors(payload);
    }

    private static void onTerminalList(TerminalListPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onList(payload);
    }

    private static void onTerminalListAnswer(TerminalListAnswerPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onListAnswer(payload);
    }

    /** The order this player chose and how often they have asked for each item type (M24, issue #17). */
    private static void onTerminalUsage(TerminalUsagePayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onUsage(payload);
    }

    /** What the open screen's crafting grid makes and what the aisle says about its items (M32, issue #24). */
    private static void onTerminalCraftView(TerminalCraftViewPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onCraftView(payload);
    }

    /** The answer to a craft click or a craft order action of the open screen (M32, issue #24). */
    private static void onTerminalCraftAnswer(TerminalCraftAnswerPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onCraftAnswer(payload);
    }

    /** How far the open screen's terminal has got with its craft order, and the grid it locks (issue #24). */
    private static void onTerminalCraftOrderState(TerminalCraftOrderStatePayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onCraftOrder(payload);
    }

    /** The switch as the server holds it (issue #40): a client's screens and goggles read this, not the config. */
    private static void onPackageModeSwitch(PackageModeSwitchPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.content.packagemode.PackageModeGate.setClientView(payload.enabled());
    }

    /** Server: tells a player who joins whether this world's warehouses are in package mode (issue #40). */
    public static void sendPackageModeSwitch(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player,
                new PackageModeSwitchPayload(dev.wareworks.content.packagemode.PackageModeGate.enabled()));
    }

    private static void onTerminalPackageOrder(TerminalPackageOrderPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.TerminalScreenUpdates.onPackageOrder(payload);
    }

    private static void onProductionScreen(ProductionScreenPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.ProductionScreenUpdates.onState(payload);
    }

    private static void onStockKeeperScreen(StockKeeperScreenPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.StockKeeperScreenUpdates.onState(payload);
    }

    private static void onOptimizerScreen(OptimizerScreenPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.OptimizerScreenUpdates.onState(payload);
    }

    private static void onFluidFillingRows(FluidFillingRowsPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.FluidFillingScreenUpdates.onState(payload);
    }

    private static void onListDeskState(ListDeskStatePayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient())
            dev.wareworks.client.gui.ListDeskScreenUpdates.onState(payload);
    }
}
