# Create: Wareworks

> Mechanical Storage & Intralogistics for Create

Create: Wareworks is an addon for [Create](https://github.com/Creators-of-Create/Create) that adds physical, automated
high-bay warehouses. Racks of chests, barrels and vaults line an aisle, and a kinetic **stacker crane** travels down it
to store and retrieve items. The rails may **turn corners and split**, so a warehouse can follow the shape of your base
and reach into every room of it: the crane rolls onto the shared block, swings a quarter turn and drives on down the
next aisle, and goods from every aisle of the shape come back to the one block you collect them at. Nothing is
teleported: every item you put in or take out is carried by the crane, where you can watch it happen.

**The machine is the feature.**

## Screenshots

| | |
|---|---|
| ![A stacker crane on its rail, arm extended into a chest](docs/screenshots/stacker-crane.png) | ![A warehouse aisle with dock, rails, controller, stations and 42 storage locations](docs/screenshots/warehouse-aisle.png) |
| The crane: chassis on bogies, a braced mast with brass flanges, lift carriage, telescopic arm and grabber reaching into a chest. | A whole aisle: crane dock, rail line, controller, input and output station, and three levels of storage locations on both sides. |
| ![The crane travelling down the aisle with items on its arm](docs/screenshots/crane-carrying-items.png) | ![The arm extended into a rack at the second level](docs/screenshots/crane-arm-in-rack.png) |
| Travelling to a storage location with items on the arm; the drive cog turns with the kinetic network. | Looking down the aisle: the arm reaches through the port of a storage location. |

![Eight blocks: stacker crane, warehouse rail, controller, interface, input, output, terminal and production station](docs/screenshots/blocks.png)

| | |
|---|---|
| ![The warehouse terminal from the screen side](docs/screenshots/warehouse-terminal.png) | ![The same terminal from the aisle side, showing the crane's arm port](docs/screenshots/warehouse-terminal-aisle.png) |
| The warehouse terminal from the player's side: a recessed display and a take-out tray where requested items come out. | The same block from the aisle, where the crane reaches in through the arm port. |

| | |
|---|---|
| ![A wall of rack bays seen from the aisle, cobblestone on the pallets](docs/screenshots/rack-wall-aisle.png) | ![A rack wall of brass, andesite and wooden bays with goods in them](docs/screenshots/rack-bay-tiers.png) |
| Rack bays from the aisle: uprights at an even pitch, the load beams running on from bay to bay, and the item each one stores standing at the front of it. | The three materials in the one order the column rule allows — brass low, then andesite, then wood — each row holding something different. |

![The showcase warehouse seen from the world spawn](docs/screenshots/showcase-world.png)

| | |
|---|---|
| ![Looking back down the aisle between two rack walls towards the crane](docs/screenshots/showcase-aisle.png) | ![The warehouse output with its lever, the hopper below it and the chest it fills](docs/screenshots/showcase-output.png) |
| Storage locations on both sides across three levels, the rail line down the middle and the crane at the dock. | The output side: the brass output with its filter item, the lever that requests it, and a hopper draining into a chest. |

## Features

* **Stacker Crane** (dock block): a kinetic machine on a rail aisle. Its crane (base with bogies, braced mast, lift
  carriage, telescopic arm, grabber, drive cog) is fully animated; travel, lift and arm speed follow the RPM. Create-like
  sounds for travel, rail joints, lift, arm, picking and dropping. Its goggles say how **busy** it has been over the last
  minute, and where that minute went — travelling, turning (with the corners it took), and at a rack — plus the trips it
  made and the items it moved.
* **Warehouse Rail**: lays out the aisles. **Rails that touch connect**, so your warehouse is simply all the rails in
  front of the dock — it may bend round corners, **split** into side aisles and even close into a **ring**, and the
  block two runs share is a corner or a junction the crane turns at. Every straight run is **one** aisle with one
  letter, however many junctions it passes through, and a rack standing beside a corner or a junction belongs to the
  aisle its interface faces away from. A **wrench closes a rail**, which is how you keep one out of the warehouse.
* **Crane Door** (sill and door parts, [issue #64](https://github.com/Richie1710/create-wareworks/issues/64)): a roller
  door that lets cranes drive through a wall between two rooms. Use a **Crane Door Sill** on a rail in a straight run
  and it takes the rail's place in one step (sneak to place one beside the rail instead), then stack **Crane Doors** on
  it up to the top of the mast. The door belongs **in a wall of full blocks**: it rolls up for a crane on its line and
  closes behind it, but for the game it is always a **closed full block**, at rail level too, so mobs, items and players
  never pass (build a door of your own beside it) and it never stops a crane. Seen from the side, a door standing on its
  own shows only its two thin curtains. Sealing is only its shape: tested airtight with **Tough As Nails 10.1.0.13**,
  and with **Cold Sweat 2.4.5** it stops the hearth's heat like a solid wall (Cold Sweat still warms a player standing
  right against any one-block wall). Nothing is promised for other mods. Its goggles warn when the door is lower than a
  crane's mast top, when a stack stands on a plain rail or a dock instead of a sill (the rail level is then not sealed)
  and when a rail joins the sill from the side.
* **Warehouse Controller**: sits behind the dock, letters every aisle of its warehouse (the first from its own value box,
  each further one the next free letter), finds storage locations and stations, keeps a stock index and plans store and
  retrieve jobs. It never moves items itself. Its goggles say how big the warehouse is, which aisles it has and — if the
  rails stop short of what you laid — where and why, plus how busy the crane has been. **Right-click it with an item you
  named in an anvil** and the aisle at its dock carries that name from then on: `Warehouse A — Ores`, and the aisle list
  reads `A Ores · B Metals · C 14`, where an aisle without a name still shows its length. A plain name tag clears it.
* **Warehouse Interface**: turns any inventory with an item capability (chests, barrels, Create vaults, modded storage)
  into an addressable storage location such as `A-03-07R`. Its filter slot decides what may be stored there, and a
  priority on the same slot decides which of the suitable locations fills first. A renamed item right-clicked on it names
  **its** aisle, and every rack of a named aisle then reads `Address: A-03-07R (Ores)` — the address never goes away, so
  the signs you wrote by hand still point at the same rack.
* **Rack Bay** (wooden, andesite, brass): a storage location that **is** the block — one item type, a great deal of
  it, and **no warehouse interface in front of it**, so a fifty-bay rack wall is fifty blocks instead of a hundred.
  A wooden bay holds **64 stacks**, an andesite one **256** and a brass one **1,024** (all three server config), and
  the goods on its pallet grow in four steps as it fills, so you read how full a wall is by walking past it — no
  goggles, nothing to open, and still visible at any distance. A bay is drawn as a **rack frame** — an upright at each
  end, a load beam across the front and back, the pallet on it, open towards the aisle — and **two bays side by side
  share the upright between them**, so a wall grows into one structure the way real pallet racking does rather than
  into a row of boxes. Up close it also shows **which** item it stores: the item itself stands at the front of the
  bay, flat things standing up to be read, so you can walk an aisle and see what every location is for. It needs **no
  warehouse at all**: a wooden bay is six planks and two andesite alloy, with no machine anywhere in its chain, so you
  can put up a wall the evening you make your first andesite alloy and fill it by hand — a plain right-click moves
  **one item**, Shift a whole **stack**, in both directions. A funnel, a chute, a belt or a hopper fills one directly
  as well. Only when a crane's aisle reaches it does the same block **also** become an addressable storage location,
  with its own filter and priority, and what it already held is counted on the spot. A bay may carry **nothing
  stronger above it**, so a wall is upgraded from the bottom up — with an **upgrade kit** right-clicked on a bay it
  becomes the next tier where it stands, goods, filter and priority included, so nothing has to be emptied — and
  breaking a full one **loses nothing**: you get the empty bay back and its whole load as a single **pallet** on the
  floor. Copper fluid bays have a kit to brass as well.
* **Fluid Bay** (copper, brass): the same idea for **fluids** — a storage location that **is** a tank. One bay holds
  **one fluid**, **64 buckets** in copper and **256** in brass (both server config), with its own address, filter and
  priority, so a tank wall is one block per 64 buckets instead of a multiblock; for scale, a Create Fluid Tank holds 8
  buckets per block. You read it by **looking at it**: the fluid stands in the bay in its own colour, so lava glows and
  a bay that holds a quarter looks like it. **Create's pipes connect on every face but the one towards the aisle**, so
  a Mechanical Pump fills a whole bay from a lava lake and a second one feeds a machine from it, and a **bucket in your
  hand** works in both directions — whole or not at all, never half. Put a filled container in its filter slot and the
  **fluid inside it** is what belongs there; leave it unfiltered and it keeps the first fluid that arrives. A tank
  standing beside a rack of the same facing **shares the upright** with it, because a wall is a wall. And the **crane**
  closes the loop: put a bucket of lava into a warehouse input and the warehouse carries the whole container to a bay
  that takes lava, the bay **drains it** (unless something is waiting for that filled bucket itself: a production order
  that makes it, a request or order the shelves cannot cover, or a Stock Keeper minimum counting it as an item; then it
  is shelved as an item), and the crane shelves the now-empty bucket as ordinary stock — so the
  warehouse holds **lava as a fluid** and **a bucket as stock**, both counted and both readable on the controller's
  goggles and on a display board. Two things are deliberately different from a rack bay, and the game says both before
  you meet them: a **funnel, a chute, a belt or a hopper cannot fill a fluid bay** (it would keep your empty bucket, so
  use a pipe, your hand or the crane), and **breaking a full one loses the fluid**, exactly as breaking a Create Fluid
  Tank does — the item description, the goggles and the first hit on the block all warn you, and the empty bay comes
  back. And a fluid can be **asked for at a terminal**: the crane takes empty buckets out of stock, a bay fills
  them, and they are carried straight on to the terminal, one bucket per trip. The terminal says first which
  containers and how many trips that takes, turns the row red when no empty container is in stock and, when one of
  your production stations makes buckets, offers to have them made; bulk goes through a pipe at the back.
* **Warehouse Input**: the andesite hand-over point for belts, funnels, chutes, hoppers and Mechanical Arms feeding the
  warehouse. Put a **Create Packager** against it and it becomes an **in door** for addressed **Create packages**:
  arriving boxes are opened and their contents stored like anything else.
* **Warehouse Output**: the warehouse's **port**, in three directions. It either **requests** the item in its filter slot
  — on a redstone pulse, or continuously while a signal is held, which keeps a machine supplied without a clock — or it
  **accepts** what the warehouse cannot keep, as an overflow behind every rack or as a diversion in front of them, or it
  **collects**: the crane reaches through the port into the inventory behind it and fetches a machine's result into
  storage, so no belt has to lead back to the aisle. Funnels, chutes, hoppers and Mechanical Arms take the items out of a
  requesting or accepting port either way. A **Create Packager** against it makes it an **out door**: what the
  warehouse hands over leaves as a package, addressed by a plain sign. Details in the **The warehouse port** and
  **Packages at the door** sections below.
* **Fluid Intake** and **Fluid Output** ([issue #77](https://github.com/Richie1710/create-wareworks/issues/77)): the
  input and the output for **fluids, without a bucket**. Pipe any fluid that has a bucket into a Fluid Intake (4000
  mB, one fluid at a time) and a crane with a **Crane Fluid Tank** pumps it empty into a Fluid Bay. Give a Fluid Output
  a bucket as its filter and a redstone pulse, and the crane pours the set amount (1 to 4000 mB, 1000 at first) into
  it for your pump to draw off; a Crane Fluid Tank fitted into the output keeps a 4000 mB stock, so a pulse is served at
  once. See **Fluid in and out without a bucket** below.
* **Fluid Filling Station**: fills **your own buckets and bottles** from the warehouse's fluid stock, so you need no
  empty buckets in storage. Pick a fluid in its screen, put empty containers in, and a tank crane brings exactly what
  they need; you watch the fluid run into each container. See **Fluid in and out without a bucket** below.
* **Warehouse Terminal**: a searchable screen showing the whole warehouse's stock; click an item and the crane
  delivers it into the terminal. Its grid is ordered by what there is most of, by what **you** request most often, or
  by name — your choice, remembered for you. Or hand it a whole **list**: put a clipboard with a Schematicannon's
  material checklist into its list slot, and the warehouse works the list off in portions and ticks
  each entry off as it delivers it. A **crafting grid** folds out beside the screen: lay a recipe with ghost items (or
  in one click with **JEI**'s **+**, if you play with JEI), press **Fetch** and the crane brings exactly what is missing
  for the crafts you want — an ingredient the warehouse lacks it offers to have **made first** at your own machines —
  then craft it by hand from what it delivered, without walking to a crafting table.
* **Warehouse Production Station**: holds production patterns; the crane delivers ingredients to it for your own Create
  machines, a funnel, chute, belt or Mechanical Arm carries them on, and the product comes back into storage. Order
  something whose **ingredients have to be made first** and the whole chain is planned at the click — one order per step,
  at your own machines. A pattern cell can hold a Create **List or Attribute Filter**, such as "any plank", and the
  warehouse then uses the allowed item it holds most of. Wareworks never crafts on its own; at a terminal you can craft
  by hand from what the crane delivered.
* **Warehouse Crafter Feeder**: makes a **vanilla Crafter** the machine behind a production station. It sits on the
  station's back, lays each order's ingredients into the Crafter exactly as the pattern's grid shows them and pulses the
  Crafter once per run; the result goes into a Warehouse Input in front of the Crafter. While it is attached, the
  station's patterns are checked against real crafting recipes, and one that is not a recipe is shown red and never
  ordered. Needs rotation.
* **Recipe Selector**: lets one **Mechanical Saw** (or a **Basin** under a Mixer or Press) make several products in
  turn. Linked to a production station and placed against the machine, it sets the machine's recipe filter before
  each order, so the saw cuts stairs, then slabs, then walls instead of cycling through every stonecutting recipe. The
  station switches to another product only once the line is empty and the last product is back, through a **return
  input** of its own that stores nothing but what the station makes. A second one on a brass funnel or Smart Fluid Pipe
  sets that output filter along with it. See **One machine, several products** below.
* **Ender Recipe Selector**: the same for a **factory far away**. Every package the station sends carries a **recipe
  slip**; the selector sits on the factory's unpacking Packager and sets the saw's recipe before the package is
  opened, however the package came (Robo Bee, train, frogport or by hand).
* **Warehouse Stock Keeper**: holds the warehouse's stock rules — one item per row plus a **minimum**, a **maximum** and
  a **reserve**. It holds no items itself; a row's item is only a name, and nothing you click into it is used up.
* **Warehouse Optimizer**: tidies up on request. List up to 16 items (or click a clipboard onto its screen), see how
  much of each lies at which storage priority, and press **Optimise**: the crane moves the free stock of those items
  into better storage locations, a higher priority with a filter that fits no worse, whenever it has nothing else to
  do and for a limited number of trips. Requested and reserved items stay put, and nothing moves unless you ask.
* **Warehouse Home Point**: says "wait here". Place it beside the rails where your next job usually starts and, on a
  warehouse of more than one aisle, the crane drives back and waits in front of it once it has had nothing to do for a
  while — and drops that trip the instant there is real work, even mid-corner. Without one the dock stays the crane's
  home; on a single straight aisle the machine stands where its last job left it, as it always did. One per warehouse:
  a second one lights up red and says so.
* **Schematicannon Requester**: feeds a Create **Schematicannon** from the warehouse. Set it against the cannon and put
  a linked **Warehouse Remote** in: whenever the cannon stops for a missing item, the requester orders it at the
  remote's terminal, **from stock first**, and has what the warehouse lacks made through a production pattern. It
  orders a stack at a time at most and never more than the cannon's chest holds or, by the cannon's material list, the
  schematic still needs (a pattern makes whole runs, so a few extra items may go into stock), and **never twice**
  while an order is on its way. The crane delivers into the terminal as for a click; your funnel and belt take the
  items on to the cannon. A lamp lights while it orders and turns red when it needs you; goggles say why. See
  **Printing from the warehouse** below.
* **Upgrade kits** (Andesite and Brass Rack Upgrade Kit, Brass Fluid Bay Upgrade Kit): right-click a bay with the kit
  of its next tier and it **becomes that tier where it stands**, with its goods or fluid, its filter, its priority and
  its place in the warehouse; nothing is emptied, broken or sorted back in. One kit per step (wood to brass takes two),
  no downgrade, and a column is upgraded **from the bottom up**, as the column rule asks. A Deployer can use them too.
* **Hand Truck**: moves a **chest, trapped chest or barrel with everything in it**. Right-click the container with the
  empty truck and it goes onto the truck, name, lock and an unopened loot table included; right-click the ground and it
  is set down again, facing you. While the truck is loaded you walk at **half speed** and cannot sprint or glide (a
  server can change all three), and a loaded truck goes into no other container and cannot be dropped. An empty truck
  in your inventory costs nothing. Warehouse blocks, ender chests and shulker boxes stay where they are. It also lifts
  the **pallet** a broken rack bay leaves behind, whole: set it down again on the floor, or right-click an **empty Rack
  Bay** that holds all of it to put the whole load in at once.
* **Warehouse Remote**: opens a **Warehouse Terminal's screen from afar**. Sneak and right-click a terminal to link the
  remote, then right-click anywhere within the server's range (256 blocks by default) to open it. What you order is
  still delivered by the crane into the terminal or to a package door, never into your inventory.
* **List Desk**: writes a **list of items and amounts onto a Create Clipboard**, in exactly the format of a
  Schematicannon's material list, **without a warehouse**. A terminal fetches such a list, an optimizer imports it and
  Create's Stock Keeper reads it. **Load** reads a clipboard back into the desk, from a material list only the amounts
  still missing. See **Writing a list at a List Desk** below.
* **Crane lights** ([issue #65](https://github.com/Richie1710/create-wareworks/issues/65)): every Stacker Crane has a
  small **status lamp** (green ready, yellow working, blinking red on a fault, dark without rotation). The **Crane
  Beacon** is a turning warning light for the mast: click it onto the crane dock (one per crane), take it out again
  with a Wrench, and **dye it** to tell your cranes apart; on a fault it turns red. Drawn light only, nothing in the
  world gets brighter; `rendering.showCraneLights` in `config/wareworks-client.toml` turns it off on your client.
* **Crane Fluid Tank** ([issue #70](https://github.com/Richie1710/create-wareworks/issues/70)): a 4000 mB tank for a
  Stacker Crane. Click it onto the crane dock (one per crane, beside a beacon); the crane then pumps the fluid a
  production pattern needs out of a Fluid Bay into its tank and pours it into the **production station's own tank**, so
  your Basin gets its water through a **pump and a pipe** from the station: no buckets, no funnel, no Item Drain. You
  can watch the level rise at the bay and fall at the station. A Wrench takes the tank out **with its fluid**; only a
  dock fills or empties it, and a tank fitted with fluid in it first pumps that fluid back into a Fluid Bay. See **A pattern can name a fluid** below.

**Mechanical Arms** can use the stations directly: the warehouse input only as a target to put items into, and the
output, terminal and production station only as a source to take items from. Clicking a station again with the arm
does not switch that. The warehouse interface, controller, crane dock and rails are not arm targets.

**Stock displays** work through Create's **Display Link**, so you build them with the display blocks you already know.
Put a link on the controller or the terminal for a **warehouse summary** (letter, status, aisles, storage locations in
use, item types, items) or a **stock list** of the most stocked item types; on a warehouse output or interface for the
**stock of the item in its filter slot**; and on the crane dock for the **crane's status** — what it is doing, what it
carries and which address it is heading for — or for its **throughput**, the busy share of the last minute with
travelling, turning and rack time under it. A warehouse summary names the aisles you have named. For **one number**,
pick **Warehouse Number** on the controller or the terminal and choose in the Display Link screen what it shows: items
stored, item types, fluid stored, locations in use, in total or as a percentage, open requests, production orders,
stock rules below their minimum or at their maximum, stopped products, accepting or collecting ports, or misaligned
blocks. That is the source for Nixie Tubes, which show one line: with "Items" in the screen's **Label** box they read
`Items 176`. Nixie tubes, display boards and lecterns show the text in your own language. A sign accepts it too, but it
keeps whatever language the server writes it in — English on a dedicated server, for everyone — because a sign stores
plain text. Create's own display sources behave the same way.

**Stock rules** let you tell a warehouse how much of something it should hold. One row of a **Warehouse Stock Keeper**
carries an item and three numbers: a **minimum** the warehouse tries to keep (a comparator on the keeper calls for the
item, and the warehouse even orders it from your own machines), a **maximum** it stores at most, and a **reserve** it
never hands to your automation. Details are in the **Stock rules** section below.

Also included: goggle information on every block, Create-style item descriptions, Ponder scenes for nearly all of them (not
yet for the home point and the optimizer), English, German and Spanish translations (Spanish by
[@albertosaurio65](https://github.com/albertosaurio65)), and recipes at mid-game Create tier.

Items only ever move in the crane's grabber, and nothing is lost or duplicated when blocks break, chunks unload or the
server restarts.

**A server operator can let an aisle keep itself loaded while it has work**, so a warehouse that restocks, exports or
collects on its own does not stop the moment you walk away. It is a **chunk loader** and it is **switched off** in the
shipped configuration; the **Chunk loading** section below says what it does, what bounds it and how to see every chunk
the mod holds.

## Status: beta

Wareworks is in **beta**. The warehouse itself is complete: storing and retrieving, the terminal, production chains,
stock rules, branching rail networks, rack and fluid bays, ports and packages. It is covered by more than 500 in-world
tests, a robustness run (chunk unloads, save and rejoin, blocks broken mid-job, all with an item count) and a test of
every change to saved data.

What beta promises:

* **Your worlds keep working.** A world saved with one beta loads in the next; when saved data changes, a tested
  migration carries it over.
* **No item is lost or duplicated by the warehouse.** A report of one is treated as the most serious kind of bug.
* Features may still grow and their screens change before 1.0.

Please report problems on the [issue tracker](https://github.com/Richie1710/create-wareworks/issues), and keep a
backup of your world, as with any mod in beta.

## Requirements

| | |
|---|---|
| Minecraft | 1.21.1 |
| NeoForge | 21.1.250 or newer |
| Create | 6.0.10 |
| JEI (optional, client only) | any JEI for 1.21.1 (19.8.4.110 or newer), if installed |
| CC: Tweaked (optional) | 1.116.1 or newer, if installed: computers can read stock and place requests |

## Installation

Download the jar from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/create-wareworks) and put it into
your `mods` folder next to Create.

## Quick start: build your first warehouse

The build *is* the configuration; there is no setup screen.

1. **Place the Stacker Crane dock** looking in the direction the aisle should run.
2. **Power it from below.** The dock takes rotational force only through a shaft underneath (4 SU per RPM by default).
   Higher RPM means a faster crane; how much faster, and how much stress it takes, is server config (see
   [Balancing the crane](#balancing-the-crane)).
3. **Lay Warehouse Rails** in a line in front of the dock. Their number is the aisle length (up to 32 by
   default). Scroll the **Mast Height** value box on the dock for the number of levels.
   *You may bend and split:* lay a second run at right angles to the first and the block they share becomes a corner
   the crane turns at; a rail leaving a run **sideways** makes a junction and starts the next aisle. A T, a cross, a
   comb of side aisles and even a ring are all **one** warehouse, and every straight run keeps **one** letter however
   many junctions it passes through. Close a rail you want left out with a **wrench**.
4. **Put the Warehouse Controller directly behind the dock**, facing it. Its **Aisle** value box sets the letter (A–Z)
   the aisle at the dock starts with; any further aisle gets the next free letter by itself.
5. **Build the racks.** Two kinds of storage stand side by side in one aisle, and both are addressed the same way.
   For **bulk goods** — cobblestone, deepslate, ore, anything you have thousands of — set **Rack Bays** straight into
   the rack positions: one block per location, one item type each, and nothing in front of or behind them. For the
   **long tail** — the items you own three of — put chests, barrels or vaults beside the aisle and a **Warehouse
   Interface** in front of each, brass port towards the inventory, plate towards the aisle. Clicking the side of a bay
   or of an interface you already placed copies its facing, so a rack row goes up quickly. A wooden bay costs six
   planks and two andesite alloy, so you can put a wall of them up before any of this exists and fill it by hand:
   right-click with an item for one, Shift for a stack, an empty hand to take them back out.
6. **Place a Warehouse Input** at a rack position with its opening towards the aisle and feed it with a belt, funnel,
   chute, hopper or Mechanical Arm. The crane stores whatever arrives.
7. **Place a Warehouse Output** the same way. Put the item you want into its filter slot, hold right-click to set the
   amount, and give it a **redstone pulse**: the crane fetches the items and drops them into the output, where a funnel,
   chute or Mechanical Arm can pull them out. The same block is also the warehouse's **overflow** — hold right-click on
   it with a **wrench** to turn it around (see **The warehouse port**).
8. **If your rails bend, place a Warehouse Home Point** at a rack position where you want the crane to wait — beside the
   terminal is the usual choice. Its plate faces you like every station, its lamp comes on once your crane really uses
   it, and the crane drives back to it whenever it has had nothing to do for a few seconds. Skip this and the dock stays
   its home; on a single straight aisle the machine stands where its last job left it, as it always did.
9. **Put on Engineer's Goggles** and look at any block: addresses, stock, reservations, the crane's job and the
   controller's planning result are all shown.

Hold **W** over any Wareworks item for a Ponder scene that shows the same steps. Nearly every block has
one (the home point and the optimizer have none yet): the crane and the rail share the overview, the controller shows storing
and retrieving, the interface adds addressing and storage filters, the terminal and the production station have their own
scenes (placing and requesting, and feeding a machine from the warehouse), the output has three more for its port
directions — requesting, accepting and collecting, the last of which the production station shows as well, because it is
how a machine's result comes home — and the stock keeper has three (what each of its three numbers governs, a warehouse
that restocks itself, and the overflow a maximum makes necessary). A fourteenth scene, **Chains of Production Orders**,
shows a whole chain being ordered and run, and belongs to the terminal and the production station alike, because a chain
is planned by a click at one and run at the other. The fifteenth, **Rails Around a Corner**, is the second scene of the
rail and the crane: rails connecting where they touch, the block two runs share becoming a corner, the machine swinging
a quarter turn on it, and the two racks that one corner block serves. The sixteenth, **Rails That Split**, is their
third: side aisles leaving one run in the middle of it, the junction block that belongs to both aisles, the one letter
a straight run keeps through every junction, the machine driving straight over one junction and round the bend at
another, goods from all three aisles arriving at the one output beside the dock, and the two racks beside a junction
that only their facing tells apart. The seventeenth, **Packages at a Warehouse Door**, builds both package doors in
front of you and teaches the one rule that decides their direction. The eighteenth to twentieth belong to the **rack bays**,
all three tiers, in the order a player meets the block rather than the order the warehouse would: **Storing Bulk Goods
in a Rack Bay** shows one bay standing alone with no warehouse anywhere — both hand gestures, the one item type it
learns and forgets, the load growing on its pallet, and the break that resets the bay and leaves its whole load on
the floor; **Building a Rack Wall** shows the wall, the three materials and the rule that a bay carries nothing
stronger above it, and ends with an upgrade kit making a filled column andesite from the bottom up (it is the scene of
the two rack kits as well); and **Rack Bays in a Warehouse Aisle** brings the rails to a bay somebody had already filled by
hand. The twenty-first, **Fluids Travel in Containers**, belongs to both **fluid bays** and to the terminal, and
teaches the one thing about fluids you could not guess: a bucket in the hand and a pipe at the back, then a bucket of
lava dropped into a warehouse input, the bay draining the whole container, and the **empty bucket coming back as
ordinary stock** — ending on the two things a fluid bay is deliberately worse at than its item sibling, that a funnel
cannot fill one and that breaking a full one loses the fluid. The twenty-second, **Delivering to a Package Door**,
belongs to the terminal and the output: the port with a Packager at its back that is a door, the sign that names it,
the terminal's door button that sends a click there, the crane filling the door and your redstone sending the box,
what always comes to the terminal instead, and the Stock Link that takes a door out of the choice. The
twenty-third, **Crafting with a Vanilla Crafter**, belongs to the Crafter Feeder and the production station: the feeder
on the station's back, the Crafter in front of it and the input in front of the Crafter, an order of torches laid and
crafted run by run, and the red pattern that is never fetched. The twenty-fourth, **Carrying Containers with the Hand
Truck**, belongs to the **Hand Truck**: a chest loaded with everything in it, the slow walk, and the chest set down
again, then a pallet lifted whole and where it may be set down. The twenty-fifth, **Asking the Warehouse for Fluid**,
belongs to both **fluid bays** and the terminal: the fluid row and its question, an empty bucket carried from a rack bay to the fluid bay,
filled there and taken straight on to the terminal, the red row when no empty container is in stock, and the pipe
at the bay's back for bulk. The twenty-sixth belongs to the **Schematicannon Requester**: the requester set against a
cannon, a linked remote put in, the cannon's "Skip missing Blocks" switched off, the missing items running from the
terminal over a funnel and a belt into the cannon's chest, and the red lamp when the warehouse has neither the item
nor a pattern that makes it. The twenty-seventh, **Making Several Products on One Saw**, belongs to the **Recipe
Selector** and the production station: the unfiltered saw cycling, the selector linked, placed and given its return
input, stairs and then slabs, the item that comes back unexpected and how to take it out, and the Basin under a Mixer.
The twenty-eighth, **Setting a Far Factory's Recipe with Recipe Slips**, belongs to the **Ender Recipe Selector** and
the production station: the four sneak-clicks, the saw set as a package arrives, the slab package waiting in its port
until the line is empty, and the two ways of bypassing the selector to avoid. The twenty-ninth, **Fluid in a Production Pattern**, belongs to the production
station: the short layout with a tank crane first, then the fluid cell, the filled bucket a crane without a tank
brings, the machine behind the station that needs no arm, and the warnings about arms and depots. **The Crane Fluid
Tank** has a scene of its own: the tank fitted on the dock, the crane pumping at a fluid bay and pouring into the
station, the pump and pipe to the Basin, and the Wrench taking the tank out. The **List Desk** has one of its own, **Writing Lists Without a Warehouse**: the desk
with a clipboard in its slot, items clicked into the list, the written clipboard carried to a terminal's list slot, and
Load taking only the missing amounts from a Schematicannon's material list.

## Balancing the crane

How fast the crane runs and how much stress it takes are server settings, in the section `[crane]` of
`config/wareworks-server.toml` (for a single world: `<world>/serverconfig/wareworks-server.toml`). The crane follows the
RPM of the shaft under its dock, so every speed is a factor per RPM:

| Key | Default | What it does |
|---|---|---|
| `stressImpact` | 4.0 | SU per RPM, so it works as a multiplier: 8.0 is twice the load, 0 none at all |
| `travelBlocksPerTickPerRpm` | 1/384 | travel along the aisle: two thirds of a block per tick at 256 RPM |
| `liftBlocksPerTickPerRpm` | 1/512 | the lift: half a block per tick at 256 RPM |
| `armExtendPerTickPerRpm` | 1/192 | the arm, in full extensions per tick: at most one, which it reaches at 192 RPM |
| `maxBlocksPerTick` | 1.0 | a hard speed cap for travel and lift |

**`maxBlocksPerTick` caps travel and lift, not the arm.** The quarter turns at corners run off travel, so it caps them
too. With the default factors it is never reached up to Create's default top speed of 256 RPM: one block per tick
would take 384 RPM to travel and 512 to lift. Lower it to have an effect: at 0.25 the crane travels no faster from 96
RPM on and lifts no faster from 128 RPM on, while the arm still speeds up. The file lists every key with its comment;
this doubles the load (8 SU per RPM, 2048 SU at 256 RPM) and keeps travel and lift at a quarter block per tick at most:

```toml
[crane]
	stressImpact = 8.0
	maxBlocksPerTick = 0.25
```

The speed keys take effect as soon as the server has read the saved file (a dedicated server sends its config to a
player on joining, so players already online animate the crane with the old values until they rejoin). **A changed
`stressImpact` reaches a network when the crane joins it again.** Create keeps the stress it read when the crane joined
its kinetic network, so a network that is already running goes on counting the old value. Break the shaft under the dock
and place it again, or change the speed that drives it (scroll a creative motor, or a Rotation Speed Controller in front
of the crane, to another RPM and back), and the network counts the new value at once. A restart is not enough on its
own: the crane reads the new value, but Create does not add the network up again while it loads, so a Stressometer, and
a network that was overstressed, can keep the old total until something in that network changes. Reconnect the shaft
after a restart as well. On a dedicated server the goggles and tooltips of players already online show the old impact
until they rejoin.

To slow down a single crane, drive it through Create's **Rotation Speed Controller**: the crane follows the RPM of its
own shaft, and at a lower RPM it also takes less stress.

## Requesting items

**Warehouse Terminal.** Place it at a rack position while standing where you want to read it: the screen faces you, and
the controller turns the crane's intake port towards the aisle by itself. The wrench turns the screen to another side,
never onto the port. Right-click it to open it, whatever you are holding, except the items that work on the terminal
itself: the wrench turns it, the Mechanical Arm selects it, a clipboard opens its own editor (a list goes in through the
slot in the screen, see **Hand it a list**), goggles are put on and a Display Link links to it. Like a chest, you sneak
to place a block against it.

* Type to search; `@create` matches a mod id. One button hides everything the warehouse holds none of.
* One button cycles the **order** of the grid: **most available first**, **most used** or **by name**. Hovering it
  says which order is on, what that order does and which one the next press gives. "Most used" puts the items *you*
  keep fetching first, which is what a warehouse holding hundreds of item types needs; each request counts **once**,
  whatever amount it asked for, so one ctrl-click on a thousand cobblestone does not outrank a hundred deliberate
  clicks. Only **your own** requests count — a redstone request at a port counts for nobody. The order you pick and
  what the terminal has learned about you are remembered **per player**, so they are the same at every terminal of the
  warehouse and still there after you rejoin, and on a server everybody has their own. An old habit **fades** as a new
  one grows, so the list follows what you are building now; until you have requested anything, "most used" is simply
  "most available first". A **clipboard list** counts every item type on it once, so the lists you fetch again and
  again are what it learns from most.
* The list **holds still while you use it**. A request raises that item's count, and the new counts take effect the
  next time you ask for a list — when you press the sort button, type in the search or flip the filter — so clicking
  one cell twice always asks for the same item instead of the row sliding away under the cursor. What the warehouse
  really holds also always comes first: an item it has run out of keeps its row behind everything you can have now,
  whether a production station could make it or a stock keeper is calling for it.
* **Click** to request the amount in the scroll input, **shift-click** for a stack, **ctrl-click** for everything
  available. Holding **Alt** skips the confirmation a stock rule would ask for (see **Stock rules**), and combines with
  either of the other two.
* Repeated clicks on the same item are merged into one request and one crane trip.
* A warehouse with a **package door** (see **Packages at the door**) shows one more button, left of your inventory:
  it chooses whether a click delivers **here** or to one of the doors. Every screen opens on here.
* An item whose **ingredients have to be made first** is ordered as a whole chain; it appears as one line with the step
  that is working, and a click on that line lists every step with the address of its machine (see **Production**).
* Delivered items land in the terminal's own slots. Take them by hand, or let a funnel, chute or Mechanical Arm pull
  them onward.

**Hand it a list.** Beside the terminal's delivery slots there is one more slot, for a **clipboard**. Put a clipboard
with a list of items in it, press the **list button**, and the warehouse works the whole list off: it fetches what it
can, **ticks each entry off on the clipboard as it delivers it**, and waits whenever the terminal is full instead of
refusing — so a whole building's worth of material arrives in portions while you carry the crates to the site. Pick the
clipboard up at any time and the ticks tell you what arrived and what is still outstanding: the list is the order and
its receipt in one. A **Schematicannon** writes its material checklist straight onto a clipboard, so "build this
schematic" becomes "hand the warehouse the shopping list". **A clipboard you type yourself does not work as a list:**
the warehouse reads the item attached to an entry and its amount, never the text, and typing a line attaches no item. In
Create the Schematicannon's checklist is what carries them, and a **List Desk** writes such a list from items you pick
(see **Writing a list at a List Desk** below). That checklist cannot be retyped, but you can tick off what
you do not want before you hand it in. If the list
wants more than the warehouse has, or if something on it would have to be **produced** first, the terminal asks before
it starts and tells you the numbers for the whole list. Underneath it is nothing new: every entry becomes an ordinary
request, so batching, filters, priorities, reserves and maxima all still apply and the crane fetches every single item
itself.

**Writing a list at a List Desk.** The **List Desk** is a block of its own and needs no warehouse. Right-click it to
open it (sneak to place a block against it) and put a **Create Clipboard** into the slot at its top right.

* **Fill the list with ghosts.** Click a cell with an item on the cursor to put that item there, or click the **+**
  cell after the last entry to add it; **Shift-click** an item in your inventory to add it too. Only a ghost is taken:
  the real item stays on the cursor or in your inventory, and nothing in the desk ever moves a real item. An item that
  is already on the list is not added twice; its cell is selected instead and the desk says "Already in the list".
  Items are taken **exactly**, with name, enchantments and damage; a small dot on a cell and a line in its tooltip
  say that only exactly this variant will be fetched. **Right-click** a cell to remove it, and the entries after it
  close the gap.
* **Amounts.** The **mouse wheel** over a cell adds or takes one, with **Shift** one stack *of that item* (64 iron,
  16 ender pearls, 1 pickaxe). Or click a cell with an empty hand to select it, then click the amount field under the
  grid and type: digits only, **Enter** or a click elsewhere sets it, **Esc** leaves the field without changing the
  amount (a second Esc closes the window), and an empty field keeps the old amount. Every entry holds **1 to
  1,000,000**; beside the field the desk shows it as stacks and a rest.
* **The grid shows the clipboard's pages.** Each row of seven cells is one page of the clipboard, numbered on the left;
  scroll with the wheel over the page numbers or the scroll bar, or with the arrow keys, Page Up/Down, Home and End. A
  list holds up to **128 entries** (19 pages).
* **Write** puts the list onto the clipboard: seven entries to a page with a `>>>` line between the pages, each entry
  with its item, its amount and the line `x64 | 1▤ +0` (stacks of the item's own size), exactly as a
  **Schematicannon's material list**. So a Warehouse Terminal fetches the whole list, a Warehouse Optimizer imports
  it, and Create's own **Stock Keeper** reads it as it is. The written clipboard is **read-only**, like the
  Schematicannon's, so the text can never say a different amount from the one the warehouse reads; you can still tick
  entries off, as the terminal does. Its name, if you gave it one at an anvil, stays. Only Create's Clipboard can be
  written. If the clipboard already has writing on it, **Write** turns red ("Overwrite?") and a second click within
  three seconds writes over it, so notes or addresses are never lost by a slip; swapping the clipboard in between
  cancels the question.
* **Load** reads a clipboard back into the desk: its items and amounts, never its text. Lines without an item (notes,
  addresses, `>>>`, the Schematicannon's warning line) are skipped. Ticked entries come back unticked with their amount,
  so a list the terminal has worked off can be written again. **From a Schematicannon's material list it takes only the
  amounts still missing**; the lines that are already complete carry no amount and are skipped and counted. The same
  item twice is added up into one entry, and past 128 entries the rest is left out; the desk says how many lines it
  skipped. Load **replaces** the list; if the desk is not empty, Load asks "Replace?" first. The clipboard itself is not
  changed by a load.
* **Clear** empties the whole list after a second click.
* The desk **keeps its list** (also when the world is saved), so you can write as many copies as you like, one
  clipboard after the other. **Breaking the desk loses the list**: write it onto a clipboard first. The clipboard in the
  slot drops when the desk is broken. A schematic never carries the clipboard, and it carries the list only when it
  was saved with Schematic and Quill's **instant upload**: an ordinary save is taken on your client, which is never
  sent the list, so a desk printed from it is empty and a print from it leaves a standing desk's list as it is.
* **There is no search field.** With **JEI** installed you can drag an item from JEI's list onto a cell or the **+**
  cell; without JEI you take the items from your inventory. JEI stays optional.

To fetch a list, put the written clipboard into a terminal's list slot (see **Hand it a list** above). For the
optimizer, click the clipboard onto its list *before* the terminal has fetched it: the optimizer imports only entries
that are not ticked off.

**Craft at the terminal.** The button with the grid icon beside your inventory folds out a crafting grid. Lay a
recipe in it with **ghost** items — nothing is ordered and nothing moves while you do:

* **Right-click** an item in the stock list to pick it up as a ghost, then **left-click** grid cells to stamp it in;
  it stays on the cursor, so one pick fills the whole ring of a chest. **Esc** puts it down.
  **Shift + right-click** an item to drop it straight into the next free cell. Right-click a cell to clear it, or
  press **Clear** for the whole grid.
* **With JEI**, look a crafting recipe up in JEI while the terminal is open and press its **+**: the whole recipe is
  laid at once and the grid folds out, again without ordering anything. Where an ingredient may be any of several
  items, such as any planks, the terminal prefers what has already been delivered into it, then what the warehouse
  holds most of, then what your machines can make — never a damaged, enchanted or renamed item while a plain one would
  do — and every cell of one ingredient gets the same item. A missing ingredient does not stop the **+**: the grid
  shows what is missing. While a fetch runs, the **+** is greyed out.
* The result appears under the grid, with **xN**: how many items the ingredients delivered here make right now. A cell
  drawn solid is here; a faded one is not, and its tooltip says how many the warehouse has.
* **Fetch** the ingredients: set how many items you want in the amount field and press **Fetch**, the play button
  under the grid; its tooltip says how many you will get and lists what will be fetched of each item first. The crane
  brings exactly what the terminal is still missing — what was already delivered counts — while a bar under the grid
  counts the deliveries, and the grid stays locked to that recipe until they have all arrived. The red cross at the
  end of the bar gives the fetch up: what arrived stays, the rest stays in the racks. A fetch carries on while you are
  away and runs beside a clipboard list; one that can make no progress for a minute pauses until someone presses "Try
  the rest of the fetch again".
* Fetch counts whole crafts: it rounds the amount up to whole crafts and says how many items you get. Stone Bricks
  x4 is one craft from 4 Stone; x5 is two crafts, 8 bricks from 8 Stone, and the tooltip adds "Crafts: 2 (4 each)".
  If the warehouse holds too little of an ingredient, or the terminal has room for fewer crafts once everything
  already on its way there has arrived, it asks once — "Only x2 of x4 fit here" — and Yes fetches exactly those two.
  If not even one more craft is possible, it says why and orders nothing.
* **Missing ingredients can be made first.** A cell whose item the warehouse is short of shows a blue **+** when one
  of your production stations has a pattern for it, and turns red with a red **!** while the safety stop holds that
  item. Fetch then asks before anything is ordered — "Oak Planks x4 will be made first." — and tells you how many
  items the racks alone could serve ("Without making: x1"). Yes has your machines make the ingredients, exactly as a
  click would order the chain, and the crane brings them; what a whole run makes beyond that stays in the racks. If no
  chain can help, Fetch names why, for example "Oak Log is missing". Only the ingredients are made: the recipe in the
  grid is always yours to craft.
* When the ingredients have arrived — by Fetch, or the usual way with a click in the list or a clipboard — **click the
  result** to craft once, or **Shift-click** to craft as many as the delivered items allow. The result goes into your
  inventory, or into the terminal when your inventory is full; leftovers such as a cake's empty buckets go into the
  terminal, or into your inventory when the terminal is full. If something is missing or there is no room, nothing is
  used up and the terminal says why.

Your grid is your own — two players at one terminal each lay their own — and the last 16 terminals you used each
keep the grid you laid there until you leave the world or server. While a fetch runs, though, everyone at that
terminal sees its recipe, so nobody changes it half way, and it stays in the grid afterwards in place of the one
you had laid there. Wareworks never crafts on its own: a recipe runs only when you click the result.

**From afar, with a Warehouse Remote.** Sneak and right-click a terminal with the remote to link it, then right-click
anywhere within 256 blocks (the server can change that) to open that terminal's screen, titled "Terminal via Remote".
Sneak and right-click into the air to unlink it. You can order items and fluids, choose a package door, fetch a clipboard list
or a grid's ingredients and lay recipes from JEI, exactly as at the terminal. The crane still delivers into the
terminal or to the door, so from afar you cannot take items out of its slots, move the clipboard or craft; collect and
craft at the terminal itself. Keep the remote in the hand you used: putting it away, walking out of range or the
terminal's area unloading closes the screen. The remote loads no chunks, so the terminal's area must be loaded by
something else, and it works in the terminal's own dimension unless the server allows more. A terminal that is broken
and placed again needs a new link.

**Printing from the warehouse.** A **Schematicannon Requester** keeps a Create Schematicannon supplied while it prints.
Build it like this: a terminal near the cannon, a **funnel** on the terminal pulling from its delivery slots, a **belt**
to a **chest beside the cannon**, and the requester set against the cannon (it faces the cannon by itself when you
place it against one). Link a Warehouse Remote to the terminal, then right-click the requester with it: the remote goes
into its cradle and stays there. When the cannon stops because an item is missing, the requester orders it at that
terminal: **from stock first**; what the warehouse lacks it has made through a production pattern, exactly as a
terminal click would, and it never orders more made than the schematic still needs; a pattern makes whole runs, so a
few extra items may be made, and they go into stock (a Stock Keeper's reserve still holds items and ingredients
back). At most a stack, or what the schematic still needs according to the cannon's material list if that is less (an
item the list does not show is ordered a stack at a time from stock, and only what the cannon reports missing is
ordered made of it); never more than the cannon's chest has room for; and nothing at all while the chest or the
terminal is full. It orders an item **once**, waits while the order is on its way, while it lies in the terminal and
for a short grace while it travels the belt (10 seconds by default; set it on the value box on the back, 0 for a funnel
straight into the chest), and only then orders that item again if the cannon still needs it. An order that has not
arrived after 10 minutes of the warehouse being able to serve it is given up and placed again (the server can change
that); while an order is being made, that switch waits for the machine, which has its own production timeout. An item
the warehouse has neither in stock nor a pattern for shows a red lamp: new stock is noticed within a second, a new
pattern within five. A pattern that cannot run says why ("Oak Log is missing") and is tried again every five seconds.
* **Having things made** uses the same production stations, patterns and machines as a click at the terminal: the
  goggles say "x16 ordered, 11 being made" while your machine works. If the machine swallows a batch, the warehouse
  stops making that item (the requester's lamp turns red and says so) until you resume it at the Warehouse Production
  Station.
  Taking the remote out gives back only the requester's own share: production already running finishes, and its items
  go into stock.
* **Turn off "Skip missing Blocks"** in the cannon's screen. A cannon placed from its item has it on and then never
  asks for anything; the requester tells you when you put the remote in, and stays red until you do.
* **One terminal per printing cannon** is simplest. Several requesters may order through one terminal, but sending the
  items from one terminal to the right cannon is up to your funnels and filters. One requester per cannon: a second one
  on the same cannon stays red, and while one of them still has an order on its way, the other waits for it.
* **A Stock Keeper's reserve holds items back** from the requester, and ingredients from what it has made, as from
  redstone and computers. Strict items such as a patterned banner are ordered with exactly their patterns; for any
  other item the plain one is preferred, and with none in stock the one a pattern makes.
* The remote's rules apply: the terminal must be within its range, in the same dimension unless the server allows
  more, and in a loaded area; the requester never loads chunks. The player who put the remote in is its owner, and the
  requester orders only where they may use blocks, checked again whenever they are online. Claim mods count only as far
  as they hook Minecraft's own "may use this block" check (`mayInteract`). Sneak and right-click with an empty hand to
  take the remote out: what is still on its way is given up.

**Warehouse Output.** No screen: set the filter slot and amount, then send a redstone pulse. This is the automatable
path for your factory — and the same block can keep asking by itself, or take items *in*, which is the next section.

## The warehouse port

The **Warehouse Output** is the warehouse's general **port**. It has three settings, all on the block: the **filter** you
already know, a **redstone behaviour**, and a **direction with a rank**.

**When it acts.** *Hold* right-click on the filter slot and pick one of the three rows:

* **On a pulse** — one action per rising edge. This is what an output has always done, and what a pulse clock drives.
* **While powered** — it keeps going while the signal is high.
* **Unless powered** — it keeps going while the signal is *low*, so the port works with no wiring at all and a single
  lever switches it off.

**What it does.** *Hold* right-click on the port's own box with a **wrench** — hold a wrench to configure the port,
anything else to set the filter, so the two never get in each other's way:

* **Request** (the default): the crane brings what the filter names. Set to *while powered*, the port asks again by
  itself as soon as the last load has arrived, with **never more than one trip in flight** — so a machine behind it stays
  supplied without you building a clock. The crane never brings more than the port can take: it sets off once the whole
  trip fits, or a full stack of a larger request, and while nothing empties the port it gets on with the rest of the
  warehouse instead of waiting in front of it.
* **Accept** with a rank: the crane brings the items that arrived at a **warehouse input** and would otherwise be stored.
  A **negative** rank makes the port an **overflow** — every storage location wins over it, so it only ever gets what the
  warehouse cannot keep. A **positive** rank makes it a **diversion** — it takes incoming items *before* they are stored.
  Several accepting ports are ranked among each other by their number.
* **Collect**: the crane reaches *through* the port into the inventory right behind it — a machine's output chest, a
  barrel under a drop-off, a buffer — takes what is there and stores it. This is the way back for a machine: the crane
  brings the ingredients to a production station, your machine works, and the same warehouse fetches the result without
  you building a return belt. This row has no number, because a collecting port never competes for a place in the racks.

The filter still says which items an accepting port handles at all; a port **without** a filter takes anything. What you
build behind the port decides where the items go — a belt, a furnace, a way back to a farm. **Wareworks never destroys
anything:** if a port is full, the input backs up exactly as it does when the warehouse is full, and the controller's
goggles say so.

An accepting port is easy to spot from inside the aisle: it turns **andesite** around the opening the crane reaches into,
and its rank is drawn on the plate on the back. A **collecting** one turns **copper** there. Goggles add what a port
accepts or collects, its redstone setting, whether it is active right now, how many items it has handed over or fetched
and — while it collects — what its last look into the machine found and, if the warehouse did not take those items, why;
the controller counts "Accepting ports" and "Collecting ports". A Create **clipboard** copies a port's whole policy — filter, amount, redstone behaviour and rank
— onto the next one.

**What a collecting port will not do.** It only ever reaches into the one inventory directly behind it — nothing is
searched for, and whatever that side of the machine hands out is what it takes, so a filter is worth setting. It stops at
a stock rule's **maximum** and leaves the items where they are when the warehouse is full, it never pushes anything
*into* your machine, and it refuses an inventory that is already a storage location of the same aisle (its goggles say
so). Whenever the warehouse will not take what is waiting, the port itself says why, so you can read it standing at your
machine instead of walking to the controller. Your own requests always come first, and several collecting ports take turns with each other and with the warehouse
inputs.

The combination this was built for: a stock rule's **maximum** keeps 8 of something, everything above it leaves through
an unwired overflow (*accept*, *unless powered*, rank −1, no filter) instead of jamming your input belt — and a lever
turns that off again when you want the warehouse to fill up.

Items in a port are **not stock**: they are never counted, never fetched back and never stored again. An output placed
before this feature existed is a port that requests on a pulse, which is exactly what it did.

## Packages at the door

A warehouse can hand its goods over as addressed **Create packages**, and take packages in — with a **Create Packager**
and a plain **sign**, and nothing else. Hold **W** over a Warehouse Output or a Warehouse Input for the Ponder scene
*"Packages at a Warehouse Door"*, which builds both doors in front of you, and over a Warehouse Terminal or a Warehouse
Output for *"Delivering to a Package Door"*, which orders goods to one (see **Ordering to a door** below).

**The out door.** Put a Packager one block behind a **Warehouse Output** so its **back** touches the block — which is
how it faces itself when you place it against the port. Hang a sign on the Packager, write `Base North` on it, and
power the Packager. Everything the warehouse puts in that port leaves as a box addressed `Base North`, and a funnel, a
chute or a Frogport takes it from there. (The sign is the address of a door driven by **redstone**. Put the Packager on
a Create logistics network with a Stock Link and the network addresses its boxes instead — and the door stops answering
redstone altogether, which is the gold line below.)

For the "when", a **Smart Observer** looking at the port is the build worth learning: it keeps its signal up while
anything is still in the port, so the door empties itself. A plain redstone pulse works too — one box per rising edge,
then a two-second cooldown.

An **overflow** port works the same way, so what your warehouse cannot keep can leave your base in boxes instead of
jamming your input belt.

**The in door.** Put a Packager behind a **Warehouse Input** the same way. Boxes pushed into it by a belt funnel, a
chute, a Frogport, a Postbox or a train are opened and their contents stored in the racks. No redstone at all.

**Which station the Packager's back touches is the whole of it.** A port only ever hands items *out*, so a Packager
there can only pack; an input only ever takes items *in*, so a Packager there can only unpack. There is nothing to
configure and no way to wire a door the wrong way round.

**Put the goggles on and the door tells you what it is doing.** A port says *"Hands over as a package"* and
*"Addressed to: Base North"*; an input says *"Takes packages apart"* and *"Packages opened: 12"*. Three lines are
gold, because they are the three ways a door goes quiet:

* *"No address — hang a sign on the Packager"*. A box with no address is only ever delivered to a Package Port with no
  name of its own — or to one named `*`, which Create treats as a catch-all — so a chain conveyor will carry it past
  every other named one.
* *"The Packager is linked to a logistics network and ignores redstone"*. A **Stock Link** on the Packager puts it on a
  network, and from that moment it ignores every pulse and every lever — Create says nothing about it anywhere, and the
  door simply never opens again. Take the link off and it works. While the link is on, this line stands **instead of**
  the address line: a linked Packager never reads the sign, so promising you an address there would be a lie.
* *"A box has been waiting at the Packager: is anything taking it?"*. A Packager that holds a box makes no other, so a
  door whose funnel you forgot, or whose belt stopped, stands still after its first box. The line appears once you have
  watched the box wait ten seconds, longer than a working belt funnel waits for a belt turning at 3 RPM or more, and
  goes as soon as something takes it. Nothing watches the door while nobody looks, so keep your goggles on the port
  for ten seconds before you trust that no box is stuck (the terminal's door list counts the same way, from when a
  screen of the warehouse is open).

**What to expect of it.** One box holds up to nine stacks and a door sends about one box a second, so a big order
leaves as several boxes. A stray item standing in the port rides along in the box. An input opens a package **whole or
not at all**, so a box of four different items needs **room** for all four stacks at once — a free slot each, or a slot
already holding that very item with space left. Until it has that, the box waits in the funnel and the input says
*"Last package refused: stacks in it 4, free slots 1"* — which means wait for the crane, not rebuild the door. A box
addressed somewhere else is opened anyway: the sign on a door is for the boxes that **leave** it. And a box that
reaches an input with no Packager behind it is simply stored as an item. It is a stock row of its own: a box is its
item plus its address, its contents and its look, so two boxes almost never share a row (package mode below lists them
by address instead).

**Ordering to a door.** A requesting Warehouse Output with a Packager at its back is a **door** the terminal can
deliver to, named by the sign on its Packager. In the terminal's screen, the button left of your inventory chooses
where a click in the stock list goes: **click** it for the next door, **scroll** over it, or **right-click** it to go
back to **here**. Its tooltip lists the doors, each with its rack address or what is wrong with it: *no address*,
*port full* and *box waiting* in gold (you can still order, but look at the door), *ignores redstone* in red for a
Packager with a Stock Link, which can never send and cannot be chosen. While a door is chosen its name stands in gold
at the top right of the screen, the item under your mouse is tinted gold, and its tooltip says where a click sends it.
The answer names the door — *"Iron Ingot x64 to Base North"*, or *"To Base North: Oak Log is missing"* when part of the
order had to be made and could not be — and the status line then counts what the door is still waiting for. A
question about a stock rule names the door too, and a Yes delivers there. Orders to a door share it with the door's
own redstone, because requests have no owner: a click for the item on the door's filter merges into the door's own
request, and a large one can make the door's own pulses refused as *request full*. A door set to *while powered* or
*unless powered* does not top itself up while any order to it is open, and a chain ordered to the door holds back the
door's own chains until it is done. In a warehouse with very many outputs the list looks at no more than 64 of them,
in rack order and leaving out accepting and collecting ports, and the door button's tooltip says so when it stopped
before the last one; a warehouse with no door among those 64 shows no door button at all. The button offers at most
16 doors, the first in rack order; any further doors are only counted in its tooltip's "+N more" and cannot be chosen.

The crane carries the goods into the door's port, never more than the port can take, and your own redstone has the
Packager box them with the sign's address; the warehouse never packs anything itself, and what happens after the
port is your build. The screen opens on *here* every time, so nobody ends up sending goods somewhere they did not
choose, and a door that breaks or gets a Stock Link while it is chosen sends your clicks back here and says so.
**Clipboard lists** and the crafting panel's **Fetch** always deliver to the terminal. There is no cancel button for
an order to a door: turn the door out of *Request* with the wrench, which cancels what it waits for, the door's own
request included, and sends anything the crane is carrying to it back into storage.

Two notes if you build with the rest of Create's logistics. A **Frogport** will not pull a box out of the port itself,
but it will out of the Packager — so sit it on the Packager, or use a funnel or chute. And a storage location you
dedicated with a **Package Filter** will accept nothing once your door is opening packages, because what the crane
stores then is iron and planks rather than boxes.

## Storage filters and priorities

Right-click the filter slot on the lower half of a Warehouse Interface's aisle face with an item, and that storage
location only accepts that item. List, Attribute and Package Filters work exactly as elsewhere in Create. The filter is
set the moment you press the button, so holding it a little longer or moving the mouse does not lose the click, and a
short click with an empty hand clears it again. A Rack Bay and a Fluid Bay have the same slot on their aisle face.

* **An empty slot accepts everything.**
* **Dedicated locations fill first**, before unfiltered ones. A deny-list filter only excludes items, so such a location
  is treated like an unfiltered one.
* **Filters restrict storing only.** Retrieval is never blocked, and changing a filter never moves or deletes stored
  items.
* **Items that match no filter need an unfiltered location.** Without one, the input keeps its items and the
  controller's goggles say that no filter accepts them.

![A rack row of four storage locations, three of them showing their filter item](docs/screenshots/storage-filters.png)

**Priorities.** *Hold* right-click on the same slot **with an empty hand** (or a wrench) to set a priority from **0**
to **9**; with an item in hand the click sets the filter instead. A **higher** number fills first: among the locations
that are equally suitable, the crane fills the highest one first, so the vault by the door can fill before the far end
of the aisle. The number is drawn on the block while it is not 0, and a Create clipboard copies filter and priority
together down a whole rack wall.

* **Filled first, emptied last.** Every order (terminal, outputs, lists, computers, production ingredients) takes the
  item from the location with the **lowest** priority that holds it, so overflow chests left at 0 are drained before
  your prioritised racks; among locations of the same priority the crane takes the shortest way. A warehouse without
  priorities fetches as it always did. Raising a priority never moves what is already stored (unless you ask a
  Warehouse Optimizer to, below), and a running job keeps its target.
* **It never overrules a filter**, and it never mixes item types: a dedicated location still wins, and a location that
  already holds the incoming item still wins. The priority decides between the locations that are otherwise equal.

**Tidying up with a Warehouse Optimizer.** Prioritised a rack wall after the warehouse filled, or built new racks beside
a full overflow? Place a **Warehouse Optimizer** into the rack, right-click it and set the items to move: click an item
onto a row, or click a clipboard with a Schematicannon's checklist onto the list cell left of the status line to add the
items it lists that are not ticked off (typed lines carry no item and add nothing). Each
row shows how many lie at the best priority that holds the item, how many lie below it, and about how many could move
now. Press **Optimise** (or a row's dot for that item alone) and the crane carries the items up, from the lowest
priority first, whenever it has no request, production order or arrival to deal with. It moves only the free surplus:
what a request, a production order or a stock rule's reserve needs stays where it is. A target must have a higher
priority and a filter that fits the item no worse, so nothing leaves a chest dedicated to it for a general rack, and
nothing ever goes into a fluid bay. An order ends when nothing more fits anywhere better or after
`optimizer.tripsPerRequest` trips (32 by default); press again later to move what fits then. The red mark on the status
line stops it, and a trip under way is finished. When an item has nothing to move, its row's dot turns gold and its
tooltip says why: *All places have the same priority*, *No place with a higher priority*, *No free room at a higher
priority*, *Higher places' filters do not fit*, *Its places cannot be reached now*, or that all of it is requested or
reserved, each with what to do about it. *Nothing to move* is left for an item the warehouse holds none of.
**Merging an item kept in several places.** A small number beside each row says in how many places the warehouse
holds the item. Press **Merge** (beside Optimise, or click a row's number for that item alone) and the crane gathers
the item into its **home**: the place whose store filter names it, otherwise the place that already holds the most of
it on the highest priority that holds it at all (a tie goes to the place that comes first in the aisle). The smallest
place is emptied first, and only when all of it fits the home; nothing goes into a lower priority or a filter that fits worse, and
new items of that type are stored in the same home, so the crane does not spread them again.

## Production

A **Warehouse Production Station** holds patterns: a 3 × 3 grid of ingredients plus one result. Once a pattern is set,
the result can be ordered at the terminal even at zero stock. The crane delivers the ingredients to the station, your
machine does the work, and the product comes back through an ordinary warehouse input. The terminal shows each order's
state ("waiting for ingredients", "at the machine", "waiting for the result", "complete") and lets you cancel it.
Ingredients that already went into a machine are not recovered.

**And if the ingredients themselves have to be made first, that works too.** Order a button when the warehouse holds
nothing but logs: at the moment you click, the warehouse looks at the patterns your stations hold and works out the whole
chain — planks from logs at your saw, the button from those planks at your crafter — and then either creates **every step
at once** or refuses the click and tells you the item that is really missing ("Oak Log is missing"). Nothing moves until
the whole chain is possible, so the crane never starts carrying logs for something it could not have finished.

* **Every step is an ordinary order at one of your machines, and every intermediate travels through a real rack.** The
  crane brings the logs to your saw, the planks come back through a warehouse input and are **stored**, and the crane then
  fetches those very planks to the next machine. There is no machine-to-machine shortcut and nothing is held invisibly.
  Wareworks still orders; your machines still make everything.
* **A step that is waiting for an earlier step is handed nothing at all.** A machine cannot run on half a set, so a chain
  that goes wrong does not leave part-sets of ingredients sitting in three machines.
* **The terminal shows a chain as one line**, with the step that is actually working named on the right ("now: Oak
  Planks"). Click the line and you get every step with its state and the **rack address of the machine it runs at**, so
  you know which block to walk to — and one button gives the whole chain up, after telling you what that costs.
* **How long a chain may be is up to you, not to a depth setting.** Two server settings bound it instead:
  `maxProductionPlanSteps` (how many orders one click may create — **1 switches chains off entirely**) and
  `maxPlanIngredientItems` (how many ingredient items one click may put into your machines, over every step). A click that
  is too large is made **smaller** rather than refused. A chain that would come back to an item it has already made — two
  patterns that are inverses of each other — is refused before anything is converted.
* **A redstone request can start a chain too**, one at a time per output, so a clock cannot stack chains into the same
  machines while the first one is still working.

**If a machine eats a batch, the warehouse stops making that item — and says so where the machine is.** This now covers
every kind of order: your own click, a redstone request, a step of a chain and the warehouse's own restocking. The station
in front of the machine lights a red ring around its openings, its goggles and its screen name the item and what the loss
cost, the controller and an aisle display count it, and ordering it again is refused with "the warehouse has stopped making
it" instead of "not in stock". Check the machine, then **sneak-right-click the station** or click the red row in its
screen, and it makes the item again — and you are told how many ingredients were delivered and never came back. It
never retries by itself.

| | |
|---|---|
| ![The sawmill loop](docs/screenshots/showcase-sawmill.png) | ![The mechanical crafter loop](docs/screenshots/showcase-crafters.png) |
| **Sawmill:** station → hopper → belt → Mechanical Saw → warehouse input. Pattern: 1 andesite alloy → 6 shafts. | **Mechanical crafters:** station → belt → three filtered brass funnels → hoppers → Mechanical Crafters → warehouse input. |

Practical notes:

* **A Mechanical Arm can feed your machine straight from the station.** Select the production station as the arm's
  source and the machine as its target; the order moves on to "waiting for the result" once the arm has taken the
  ingredients, just as with a funnel.
* **Mechanical crafters need filtered feeds and hopper buffers.** A crafter slot holds exactly one item, so each funnel
  must be filtered to one ingredient. A crafter also accepts nothing while its group is working, so put a hopper
  between each funnel and its crafter to hold the next ingredient.
* **Give a Mechanical Saw a recipe filter.** Saws also run stonecutting recipes and cycle through every matching
  recipe, so an unfiltered saw makes the wrong item most of the time. For a saw that makes several products, let a
  **Recipe Selector** set the filter (below).
* **Wareworks does not check patterns against recipes** — unless a Crafter Feeder is attached (below). A pattern whose
  machine cannot make the result never produces anything, and the order times out.
* **A step is completed by items really arriving in the warehouse.** Putting the intermediate into a rack by hand does not
  finish a step — that is what keeps the safety stop honest — so let the chain run, or cancel it and order the parts
  separately.
* **"Can be made now" only ever counts one level.** An item that only a chain can make is offered without a number; the
  click then plans the chain exactly and names the item in the way if it cannot.

**A vanilla Crafter can be the machine.** Put a **Warehouse Crafter Feeder** on the back of a production station, a
**Crafter** in front of the feeder and a **Warehouse Input** in front of the Crafter's output, and give the feeder
rotation. The feeder faces any way but into its station; facing it along the rack wall puts the Crafter behind the next
rack position, where the input stands right in front of it. A placed Crafter faces the player and cannot be turned
later, so place it before the input: stand in the input's empty rack position and look out at the Crafter's spot. Every
pattern of the station is now one recipe for the Crafter, cell for cell:

* **The feeder lays one order at a time.** Once the crane has delivered an order's ingredients, they go straight from
  the station into the Crafter's slots, up to a stack per slot, and the feeder pulses the Crafter once per run — one run
  every 8 ticks at 32 RPM or more. The next order is laid only into an empty Crafter, so two orders never mix. The slots
  the pattern leaves empty are switched off while it runs and switched back on afterwards; the feeder itself holds no
  items.
* **Patterns are checked against real crafting recipes while a feeder is attached.** A pattern that is no recipe, has
  more than one item in a cell, or claims another result than the recipe makes is drawn red in the station's screen with
  the reason, and the warehouse never offers or orders it, so no ingredient is fetched for nothing.
* **It never lets the Crafter drop anything.** Before every pulse it checks that the result and every remainder (a
  cake's buckets) fit into the block in front of the Crafter's output; if not, it waits and its goggles say why — as they
  do for a missing Crafter, no rotation, a grid changed by hand or another redstone signal on the Crafter. The order's
  usual timeouts and the safety stop still apply.
* **Wareworks still crafts nothing itself**: the vanilla Crafter does. For recipes larger than 3 × 3, Create's
  Mechanical Crafters stay the tool.
* Server config: `crafterFeederRequiresRotation` (default on) and `crafterFeederStressImpact` (2.0, like a Mechanical
  Crafter).

**A pattern can name a fluid.** Besides its 3 × 3 items, a pattern has **two fluid cells** (between the grid and the
arrow, with the other ingredients; the result stands alone right of the arrow): click one with a **filled bucket** and it holds that fluid, the mouse wheel sets the millibuckets one run
takes (50 mB a notch, Shift 250, Ctrl 1000; at most 1000 mB, the size of a Basin's tank), a right-click empties it. That
is for the recipes of a **Basin under a Mechanical Mixer** that need water or lava, for example mud from dirt and 250
mB of water. Order the product at the terminal as always:

* **With a Crane Fluid Tank (the short way).** Fit a **Crane Fluid Tank** to a crane that reaches the station and a
  fluid bay of that fluid. The crane then pumps **exactly** the millibuckets the order needs (no rounding to buckets)
  into its 4000 mB tank and pours them into the station's tank: **two compartments of 2000 mB**, one fluid each. Your
  machine is a **Mechanical Pump on any side but the aisle** and a pipe into the Basin under the Mixer (each pipe with
  exactly two connections), a filtered funnel for the item ingredients, and the Basin's spout into a Warehouse Input.
  Nothing can be piped *into* the station, and the crane never pumps anything back out of it. With two fluids,
  compartment 1 leaves at the back and bottom and compartment 2 at the left, right and top (seen from the aisle); the
  station's goggles say which. A compartment's leftover is used first by the next order of that fluid. If both
  compartments hold other fluids, a third fluid waits until you pump one empty; a full compartment makes the crane wait
  with the rest in its tank. An order that waits for the tank route does not time out. Once a line goes by tank it
  stays so: if you take the last tank out, it waits for one instead of switching to buckets. The Ponder scene **The
  Crane Fluid Tank** shows it. Without a tank crane, everything below applies.
* **Without a tank, the crane brings the fluid as filled buckets**, never as fluid: it takes empty buckets out of stock, fills them at
  a fluid bay of that fluid and carries them to the station, whole buckets only (one bucket serves four runs of 250
  mB). So choose an amount that **divides 1000 mB**; any other amount works, but a rest stays in your machine and the
  tooltip says so in gold. The warehouse needs the fluid in a bay and **empty buckets in stock**, and it says which is
  missing ("Not enough fluid for …", "No empty container for …"). At most **two filled buckets** wait at one station,
  and they count against its buffer slots.
* **Your own machine turns the bucket into fluid — no Mechanical Arm.** An arm has no way to reach an Item Drain. The
  layout that is tested: an **extracting brass funnel** at the station with **the filled bucket as its filter**, an
  **Item Drain** under the funnel, a **pump and a pipe** from the drain into the Basin (every pipe must have exactly two connections: a pipe with a free open end pours
  half of the water away, so wrench a pipe that shows an open stub), the Mixer two blocks above it, a second filtered funnel for the other ingredients, and
  the Basin's spout into a Warehouse Input (keep the spout's side free: Create turns the spout away from a blocked
  side, and then the mud stays in the Basin). The Ponder scene **Fluid in a Production Pattern** shows the principle
  in a simplified layout; the exact positions the automated test runs are in `docs/manual-test-checklist.md`.
* **Three warnings.** A **Mechanical Arm that can also reach the Basin** puts filled buckets into the Basin's item
  slots, and the warehouse cannot stop that. A **depot is no way out for the empty bucket**: it holds one and the drain
  jams behind it; use a funnel over a chest, a belt, or the Warehouse Input (the drain pushes the empty bucket out of a side you do not
  choose, so put the sink on every free side). And the drain **stalls on a third bucket**
  until the Mixer has used some of the fluid; the cap of two buckets and an amount that divides 1000 keep it moving.
  The empty bucket then comes back into the warehouse as ordinary stock; at a **Recipe Selector** station it may also
  go through the selector's return input (see below) without stopping the station.
* **Known limits.** Filled buckets that are **left in the station's buffer** after a cancel or a timeout are not taken
  out by the crane: they count against the cap of two, so take them out (the goggles show "Filled containers left in
  the buffer" while no order is open), or the next order of that fluid waits. **Shift-clicking a bucket** from your
  inventory still writes an *item* cell, not a fluid cell; click it onto the fluid cell instead. A fluid cell keeps only
  the fluid: a potion becomes its base fluid, item components of the container are dropped.
* **A bucket in the grid is an item.** It is never turned into a fluid, because some recipes use the bucket itself.
  While a fluid cell of the same pattern asks for that fluid too, the bucket's cell is framed in orange with a "!"
  and its tooltip says that an order pays both; if you only need the fluid, clear the bucket's cell.
* **A filled bucket can be the result.** A pattern may make, say, a water bucket (your Spout fills an empty bucket).
  While an order waits for it, the crane **shelves** the returned bucket instead of pouring it into a Fluid Bay, and
  only as many as are awaited. If no shelf has room, it waits in the input and the input's goggles say "awaited as an
  item: needs shelf room, not a Fluid Bay" (no overflow port takes it past the bay; a diversion port takes incoming
  items as ever). The order's timeout keeps running meanwhile, and once nothing waits for the bucket it is poured as
  usual. A crane that already carries such a bucket and has to find a new place for it tries a shelf (after a store or
  collect trip also an input), then a bay that can take it, and only then a port or an output, as for any carry of that
  kind. The warehouse cannot tell your machine's bucket from one you drop in yourself. The same
  goes for a Stock Keeper minimum on the bucket, but only when the row counts **items** (a bucket row starts out
  counting fluid; click the small "B" beside its name, which then shows "x").
* **A pattern needs a result.** While a pattern has ingredients but nothing right of the arrow, it is never offered or
  ordered: the empty result cell and its tab show a gold "?", their tooltips and the arrow's say why, and the
  station's goggles name the pattern. Put what the machine makes there (it fills in by itself only for a crafting
  recipe).
* **What it does not do:** a Crafter Feeder refuses a pattern with a fluid cell
  (a Crafter cannot take one) and package mode makes nothing so the cells stay inert. A Stock Keeper minimum is
  restocked through such a pattern like through any other, by tank or by bucket; while a fluid it needs is missing the
  row says "The fluid is not available" and names the fluid. JEI's "+" lays a recipe's fluid inputs as fluid cells. **Downgrading** to an older Wareworks
  loses the cells: a pattern that has only fluid cells is empty after the next save there.

**Fluid in and out without a bucket.** Three stations stand in the rack wall facing the aisle, like the input and the
output, and are served only by cranes with a **Crane Fluid Tank**:

* **Fluid Intake.** Pump fluid into it on any face but the aisle; it holds **4000 mB of one fluid**. Another fluid
  waits in its pipe until the intake is empty, so build one intake per fluid you want to store at the same time. A
  tank crane comes as soon as there is fluid, pumps out **everything that is there** (also less than a full load, and
  what flowed in on its way) and pours it into a Fluid Bay of that fluid or an empty one. If no bay has room, or a
  Stock Keeper's maximum for the fluid is reached, the intake fills up, the pipe waits and the goggles say why. A
  pipe that never stops cannot keep a crane to itself: other work goes first.
* **Fluid Output.** Click its filter with a **bucket** (or another filled container) of the fluid. **Hold use on the
  small box** above the filter to set what one pulse orders on Create's value board: 1 to 40 mB, 25 to 1000 mB or 100
  to 4000 mB, **1000 mB** at first. Each **rising redstone edge** orders that amount once (pulses add up, at most
  `maxOpenRequestsPerOutput` of them); a tank crane pumps it from a Fluid Bay and pours it into the output, and your
  **Mechanical Pump** draws it off on any face but the aisle. Nothing can be piped into the output.
* **Or have it made.** **Hold use on the filter box** with an empty hand and choose **"From stock, else make it"**
  ("From stock only" is the default). A pulse the Fluid Bays cannot serve then has the missing fluid made through a
  pattern that makes it (see **A pattern can make a fluid** below), and the crane delivers it once it is stored; the
  goggles say "Being made" or why it cannot be made, and the order starts by itself once the cause is fixed.
* **With a stock.** Right-click a **Crane Fluid Tank** onto the output and it keeps **4000 mB** of the filter fluid in
  stock: the crane fills it when it has nothing more urgent to do, and a pulse is served from it at once. A Wrench
  takes the tank out with its fluid; breaking the output drops it with its fluid.
* **Changing the filter** drops the pulses still waiting, and the crane first takes the old fluid back into storage,
  then brings the new one.
* **What is lost.** Breaking an intake loses what is in its buffer, breaking an output what is ready for your pipes
  (one line in the server log each, as breaking a Create Fluid Tank does).
* **Which fluids.** Any fluid that **has a bucket**, from Create or another mod (molten metals from Create: Metalwork
  or Metallurgy work the same); a fluid without a bucket, such as Create's tea, is refused at the pipe. The Ponder
  scenes **The Fluid Intake** and **The Fluid Output** show both, the second with a Basin under a Mixer.
* **Fluid Filling Station.** A third station for the rack wall fills the containers you bring. Right-click it to open
  its screen: search the fluids in stock (amounts in buckets, in mB below one bucket), click one to choose it
  (right-click clears it) and put empty containers into the left slot. A tank crane brings exactly what the waiting
  containers need, up to **4000 mB a trip** (four buckets or sixteen bottles), and the station fills one **whole**
  container after the other under its nozzle, with the fluid running into it; the filled ones wait in the right slot.
  Buckets, glass bottles (water only) and anything a Create Spout can fill work, one kind of container at a time; one
  that needs more than 4000 mB, or cannot hold the chosen fluid, is refused. Nothing is ever left in the station, so
  breaking it loses no fluid and drops its containers. Funnels and hoppers fill and empty it on any face but the
  aisle. Without a tank crane, without enough of the fluid in one bay for a container, or with a full output, the
  screen and the goggles say why in red. Take the containers out or choose another fluid while a crane is on its way,
  and the crane takes its load back to a bay. The Ponder scene **The Fluid Filling Station** shows it.

**A pattern can make a fluid.** Click the result cell of a pattern with a **filled bucket** and the pattern makes that
fluid, 1000 mB per run at first; the mouse wheel sets 1 to 1000 mB, and a second click with the same bucket makes the
bucket item the result again. JEI's "+" lays a Create recipe that makes one fluid, such as chocolate from milk, sugar
and cocoa beans in a heated Basin under a Mixer (250 mB per run).

* **Send the fluid back through a Fluid Intake.** A Basin cannot pour into an intake: let its spout pour into an
  **Item Drain** and pump the drain into a **Fluid Intake** in the rack wall. A crane with a **Crane Fluid Tank**
  collects it into a Fluid Bay, and only that counts for the order, once. Fluid piped straight into a bay's back, or
  taken back from a Fluid Output, counts for nothing. Any intake will do, so another machine feeding the same fluid
  into an intake counts too.
* **At the terminal** a fluid that can be made is listed even when none is in stock ("Can be made here"). Ask for more
  than the stock holds and the terminal offers to serve what is there now and make the rest first, into empty buckets
  in stock (or buckets a pattern makes). An order needs room in a Fluid Bay for what it makes.
* **In a chain** an item whose pattern needs a fluid that is short gets that fluid made first, for example two Bars of
  Chocolate from an empty chocolate bay. With a tank crane the made fluid goes by tank; without one it still needs
  empty buckets in stock.
* **Waiting and stopping.** While the made fluid waits at an intake for room in a bay or for a tank crane, the order
  does not time out. The station's goggles show the progress, and while nothing arrives they say where the made
  fluid has to go. A lost batch stops only that fluid, shown and resumed at the station like an item.
* **A fluid minimum.** A Stock Keeper row that counts a fluid (in buckets) is restocked through such a pattern: the
  warehouse orders the fluid made once and waits for it. It needs a crane with a Crane Fluid Tank, a Fluid Intake that
  crane reaches and a Fluid Bay with room; if one is missing, or an ingredient such as milk, the row says which and
  orders nothing. Restock stays one step: if milk must be made too, give milk its own minimum.
* **Not yet:** a pattern with two results (an item and a fluid, or two fluids), a fluid without a bucket (tea) or more
  than 1000 mB per run is refused. The Crafter Feeder does not take such patterns; a Recipe Selector station does
  (below).

**One machine, several products: the Recipe Selector.** Sneak-click the production station with a **Recipe
Selector**, place it against the saw (facing up) or against the Basin under a Mixer or Press, and sneak-click the
Warehouse Input the products come back through. From then on:

* **One product at a time.** Orders for the same product run together; an order for another product waits for its
  turn, and the terminal, the station's screen and the goggles say so. The selector sets the saw's filter only once
  nothing of the old product's ingredients is in the buffer, on its way, in the machine or still to come back. A
  waiting order does not time out.
* **Only the return input completes an order**, and it stores only what the station makes, plus the **empty buckets
  of the station's own fluid cells** (also ones that arrive after the order has ended; such a bucket completes no order,
  unless this station is itself making empty buckets right then). Anything
  else that comes back stays in the input and **stops the station**: click the input with an empty hand to take it out, then
  sneak-click the station (or click the red "Held" row in its screen). The same stop follows an order that ended while its
  ingredients were still in the line. It never resumes by itself.
* **Patterns are checked against the machine's real recipes.** A pattern no recipe makes in whole runs, one with
  several possible amounts or one that makes its result only by chance is drawn red with the reason and never ordered
  there.
* **A filter item you put into the machine yourself is never overwritten**, and a filter changed by hand is set back.
  Cancelling an order already in the machine lets what is in the line come back first.
* **For a factory far away**, use the **Ender Recipe Selector**: sneak-click the factory's saw or basin with it, then
  the station (it now puts a recipe slip into every package it sends), then the return input, and **sneak-place** it on
  the factory's unpacking Packager, in the Packager's chunk. A package for another product waits in its port until the
  saw and the chest behind the Packager are empty; old packages and packages of another station are refused. Never
  feed packages straight into the saw, and do not let a port push into the chest past the Packager: both bypass the
  selector.
* **A Basin with a selector can make a fluid too**, in turn with its item recipes (chocolate, then Andesite Alloy, then
  chocolate again). Write the pattern as one recipe run (250 mB of chocolate from 1 sugar, 1 cocoa beans and 250 mB of
  milk) and **sneak-click a Fluid Intake with the selector**: it becomes the station's fluid return. The Basin's spout
  pours into an Item Drain and a pump draws it into that intake; a crane with a Crane Fluid Tank stores it, and only
  fluid from that intake counts for the station's orders. The station still needs its return input for items, also
  when it only makes fluids. Without a bound intake the pattern has a red line and nothing orders the fluid ("Its
  station has no fluid return"). The Ender Recipe Selector does not make fluids: packages carry none.
* **Output filters follow too.** If the product leaves by a **brass funnel**, a **brass belt funnel** or a **Smart
  Fluid Pipe**, link a second Recipe Selector to the station and **sneak-place** it on that funnel or pipe. At every
  switch it sets the funnel to the new item, or the pipe to the new fluid, together with the machine and only once the
  machine is empty, so you never change those filters by hand. A funnel on a fluid line and a pipe on an item line stay
  closed. Up to four per station; the machine's own selector must be placed first. A plain click with a selector on a
  funnel or pipe does nothing (sneak to place it), andesite funnels have no filter and are refused, and the Ender
  Recipe Selector cannot drive one. An old item still lying on the drain at a switch stays there until you take it off.
* Switch a selector or the slips off in the station's screen. A Basin's fluid recipe works when the pattern has the matching fluid cells (the
  Basin's heat is not checked); the Ender tier refuses fluid cells. Deployers, presses on belts and Crafter
  Feeder stations are not supported. Server config: `selector.localRange` (32), `selector.machineRange` (16) and
  `selector.remoteProbe` (by default, after a restart, after the slips were switched on and after a stop, the first
  order of a new product at a far factory sends one run, until the right product has come back).

## Stock rules

A **Warehouse Stock Keeper** is where you tell a warehouse how much of something it should hold. Place it into a rack
like any other station and right-click it: each row takes one item and up to three numbers. Scroll a number to change
it, Shift-scroll for whole stacks, right-click it to switch it off. The row's item is only a name — nothing you click
in is used up, and the keeper itself never holds an item.

The three numbers do three different things:

* **Minimum — what comes in.** "Keep 256 planks." While the warehouse holds fewer, the **comparator** on the keeper
  calls for the item, so a farm or a hand-built line runs exactly as long as it is needed. And if a Warehouse Production
  Station in the same aisle has a pattern for the item, the warehouse **orders it by itself**: the crane fetches the
  ingredients to the station, your machine makes the product, and it comes back through an ordinary warehouse input. One
  number is all of it — no second setting, no schedule. The warehouse usually settles a little above your number,
  because a pattern makes whole runs — but never above a maximum you also set, and never by spending something another
  rule is itself short of. If your numbers leave no room for a whole run ("keep exactly 64, made four at a time"), the
  row says so instead of ordering.
* **Maximum — what may be stored.** "Store at most 2048 cobblestone." Above it the crane stops accepting the item, and a
  warehouse input holding it **backs up on purpose**: that is the rule working, not a jam. The controller's goggles and
  an aisle display say so ("At maximum: 1"), and nothing that is already stored is ever thrown away or moved out.
* **Reserve — what may go out to automation.** "Never let the last 64 andesite alloy go to a machine." A redstone request
  at a Warehouse Output stops at the reserve, and so do the ingredients of anything the warehouse makes for itself.
  **You are never stopped:** a request at a terminal is served down to the last item, and the row tells you that you are
  going below the reserve.

**If a machine eats a batch, the warehouse stops.** Ingredients that have gone into one of your machines cannot be
recovered. So the first time an order ends with the ingredients delivered and nothing coming back — a broken
machine, an unpowered one, a pattern that machine cannot make — the warehouse **stops making that item** and waits for
you: a differently coloured lamp on the keeper, a red ring on the production station in front of the machine, a stopped
line in the goggles of both, on the controller and on an aisle display, and the row in either screen tells you what the
loss cost. Check the machine, then click the keeper row's mark (or simply edit the rule again), or sneak-right-click the
production station, and it makes the item once more. It never retries by itself, because it cannot tell a fixed machine
from a broken one. The stop covers **every** kind of order — your own click and a redstone request as well as the
warehouse's own restocking — and it blocks planning too, so the next click cannot quietly rebuild the same chain into the
same broken machine.

**The terminal asks before one of your own clicks crosses a line you drew.** A click that reaches into a reserve, spends
a reserved item as the **ingredient** of something the warehouse has to make for you, or would leave more in the racks
than a maximum allows, opens a short question naming the exact number and item. Hold **Alt** while clicking to skip it.
Nothing is requested until you confirm, and what the answer costs is measured again at that moment, so a warehouse that
moved in the meantime asks you again rather than acting on an old yes.

An aisle may hold several keepers; their rows together are the aisle's rules, up to `maxStockRules` (32 by default). A
second rule for the same item is ignored and says so, so you can always see which row is in charge. Setting
`maxRestockOrders` to 0 in the server config switches the automatic ordering off, while every rule keeps capping and
reserving.

## Chunk loading (for server operators)

A warehouse does things on its own now: it refills its own minimums, hands surplus out through a port and fetches a
machine's result back into storage. All of that stops when the chunks around the aisle stop ticking — which is the moment
you walk away.

Wareworks can keep those chunks loaded, and it is honest about what that means:

> **This is a chunk loader.** It is **switched off** in the shipped configuration, and nothing about it happens until a
> server operator turns it on.

Turn it on by raising `chunkLoading.maxTicketedAislesPerLevel` in `config/wareworks-server.toml` (per world:
`<world>/serverconfig/wareworks-server.toml`). What you get, and what bounds it:

* **Only while the aisle has work.** An aisle holds chunks while its crane has a job, a request is open or a production
  order is running (an automatic restock is one of those). The moment it is idle it lets go — after a short linger, so a
  burst of jobs cannot make it flap. It is never a permanent loader for a warehouse that is standing still.
* **Only its own chunks.** Every aisle's box plus one block on every side, counted once where two aisles share a chunk:
  the controller, the dock, the rails, the racks, the inventories behind them and the machine behind a collecting port.
  Usually 2 to 8 chunks for one straight aisle, 10 to 12 for a warehouse with a corner in it.
* **Three caps, and going over one costs nothing.** `maxTicketedAislesPerLevel` limits how many **warehouses** of one
  dimension may hold at once, `maxChunksPerAisle` how many chunks one whole warehouse may hold (default 10), and
  `maxHoldTicks` how long a single hold may last (1 hour by default) before it lets go and waits for its work to really
  change. (The two keys keep their older names; the unit they count has been one whole warehouse since rails may bend.)
  A warehouse over a cap holds **nothing at all** and behaves exactly as it did before: the crane pauses while its
  chunks are away and continues when they come back. Its goggles say which cap stopped it, with both numbers — and
  lowering a cap under a warehouse that is already holding makes it let go, rather than leaving the hold above the
  number you just set.
* **No crops, no mobs.** Held chunks tick blocks and block entities — the crane, your furnaces, funnels and belts — but
  not random ticks, mob spawning or inhabited time. This loads a warehouse, not a farm. (A forced chunk also lets its
  eight neighbours tick their blocks, exactly as vanilla `/forceload` does, so the loaded area is a little larger than
  the chunk count you are shown.)
* **You can find every ticket.** `/wareworks chunks` (permission level 2, the same as `/forceload`) lists every holding
  **warehouse** of every dimension with its position, its letter, chunk count, reason and age, then the totals and, per
  dimension, how many chunks any mod force-loads there with block tickets next to how many are force-loaded in total. A
  warehouse the per-warehouse cap refused gets a row of its own saying how many chunks it would have needed.
  `/wareworks chunks release <x y z>` frees one warehouse in the dimension you run it in — like every `/forceload`
  subcommand — and `release all` frees every dimension, including the warehouses that were queued behind a cap, so
  nothing at all is left holding. You need this command: `/forceload query` cannot see a mod's tickets.
* **Nothing survives its owner.** Break, replace or remove the warehouse controller and its chunks are released in the
  same tick. A hold does survive a restart on purpose, so a job that was running is still running afterwards — but only
  as a single chunk until the controller has confirmed it still has work, and a hold whose controller is gone is dropped
  with a line in the log. An aisle that let go because its hold ran out of time, or because you released it, stays that
  way across a restart too: it holds again when its work really changes, or once that work is done.

One thing it deliberately cannot do: a **collecting** port only notices its machine while its own chunk ticks, so an
idle aisle with nothing pending unloads and will not see a furnace that finishes later. The separate opt-in
`chunkLoading.maxCollectHoldAislesPerLevel` keeps a collection that is **already running** alive across the gap between
one machine output and the next; it cannot start one. It is a cap of its own, and an aisle waiting behind it says so on
its goggles.

## Package mode (for server operators)

A server can make every warehouse of a world a **warehouse for sealed Create packages**: it takes in only packages,
stores each box as it is, and hands boxes out by their address. This is for a post-office or cold-storage build, where
Packagers pack goods at the factory, the warehouse keeps the boxes, and the terminal sends them on unopened.

> **It is switched off in the shipped configuration**, and with the switch off nothing about any warehouse changes: no
> behaviour, no saved data.

**Switching it on.** Set `enabled = true` in the `[packageMode]` section of `wareworks-server.toml` and load the world
again: the setting is read when a world loads, not while it runs.

* **Server:** edit `<world>/serverconfig/wareworks-server.toml` (or `defaultconfigs/wareworks-server.toml` for new
  worlds), then restart the server.
* **Single player:** the file lives inside the save: `saves/<world>/serverconfig/wareworks-server.toml`. Open the world
  once so the file exists, quit to the title screen, edit the file, and open the world again.

There is one switch for the whole world; it puts every warehouse of that world in package mode, and switching it off
again (and reloading) gives you ordinary warehouses back with every box still stored.

**What changes while it is on:**

* **Inputs take sealed packages only.** A loose item from a funnel, chute, hopper, belt or Mechanical Arm is refused
  and waits where it is — on your belt, in your funnel. Route it elsewhere with a Package Filter on the funnel or
  tunnel. The input's goggles name the last item it refused. A Packager behind an input is refused the box instead of
  opening it (unless everything in it is a result an order from before the switch may still let in, see below), and a
  rack bay takes no loose items from automation, by hand or off a hand truck pallet.
* **Boxes are stored as themselves.** Address and contents are never touched; the warehouse never packs, and unpacks
  only the returns of orders from before the switch. A
  crane carries one box per trip (every box is its own item), and it puts no box into an **empty** rack bay unless the
  bay has a Package Filter, so a rack wall does not fill up with one box per bay. Chests and barrels behind interfaces
  are the usual storage. The bay's goggles say when it needs a Package Filter, and the controller's planning line says
  "boxes need a rack bay with a Package Filter or a chest" when that is all that stops a box. The one exception is a
  box that already left the warehouse and has nowhere else to go, for example an address order given up while the crane
  carries the box: it may then go into an empty bay without a Package Filter (such as the one it came from) rather than
  staying in the crane.
* **The terminal lists one row per address** ("Packages → Base North") with what the boxes hold in the tooltip; the
  search finds an address by its contents. A click on a row fetches that many boxes, sealed, to the terminal or to a
  package door (Shift asks for a buffer's worth, Ctrl for all). A terminal runs one such order at a time: further
  clicks for the same place join it, a click for another place is refused until it ends or is cancelled. The loose stock from before the switch follows in its own greyed
  section and can still be clicked out, so a warehouse can be emptied.
* **Nothing is made.** The crafting panel, Fetch, a recipe viewer's "+" and clipboard lists are greyed out with the
  reason ("Off in package mode"), and fluid cells hand out no buckets ("Package mode: no buckets go out"; a pipe at the
  bay's back still drains it); no production order starts from the terminal, a computer, a Schematicannon
  Requester or a Stock Keeper's minimum (its row says "Package mode: nothing is made"). Orders that were already
  running when the world loaded still finish: their loose results are let back in through an input, but only as many as
  the ingredients the crane really delivered to the machine make (none while an order still waits for its
  ingredients), plus one empty container per filled one it was given. What one order lets in is counted down as the
  crane stores it, also after the order ended. A byproduct, anything beyond that, and the late results of an order the
  server forgot in a restart are refused and wait on your belt for a hand. Recipe Selector holds stay releasable by
  sneak-click as always.
* **Loose items already in an input stay there.** Loose items that were in an input's buffer when the world loaded
  with the switch on (or that got into one another way, such as a crane's leftovers) are never stored: the input's
  goggles count them ("Loose items to take out by hand"), and a click on the input with an empty hand takes them out.
  The same click takes out a box that a stock rule's maximum keeps out of the warehouse.
* **Doors keep the address only with a sign.** A Packager door re-addresses every box with its sign, so a Packager door
  **without** a sign is refused (it would wipe the address). A requesting port with no Packager is a door too: the box
  leaves it unchanged.
* **Stock rules count boxes.** A Stock Keeper row whose item is a Package Filter with an address counts the boxes of
  that address (Create's wildcards work: "Base*" counts "Base North" and "Base South"). Its maximum keeps further boxes
  out of the input, so they wait with their sender; its reserve holds boxes back from redstone requests and computers;
  its minimum only lights the lamp and drives the comparator — the warehouse never packs, so wire that signal to your
  own Packager.

**What it does not do.** Fluids still enter fluid bays by pipe. A computer still sees every box on its own. Loose
items can still get in where no Wareworks block is asked: a chest filled by hand behind an interface, or a chest set
down by a hand truck behind one. An empty box fed to a Packager behind an input is destroyed by Create before the
warehouse sees it. A crane that was already carrying loose items out of an input when the world was saved (with the
switch off) finishes that one trip after the reload and stores them, at most one load per crane; likewise a box it was
already carrying may still land in an empty bay. The `[packageMode]` section and the network version are part of every install, used or not.

## FAQ

**Why is the same item in several rack bays?** The crane stores an item into the bay that already holds it, and opens
a second bay only when that one cannot take it. That happens when:

* **the first bay is full** (64 stacks for a wooden bay, 256 for andesite, 1,024 for brass);
* **items were put in without the crane**: a click on a bay, a funnel, a hopper, a chute or a Mechanical Arm puts them
  into exactly the bay they face, and an empty bay takes any item type;
* **the items are not quite the same**: a renamed item, an enchanted one or one with other data components is a type of
  its own, so it gets a bay of its own;
* the bay that holds it **could not be reached** when the item was stored (an unloaded chunk, a broken rail).

**What does the Warehouse Optimizer do, and what not?** It moves the items you list **up in priority**: from a storage
location to one with a **higher** priority whose filter fits the item no worse. That is all it does. It does **not**
merge an item that lies in two places of the same priority (that is what **Merge** does, when you press it), it does
not sort, and with every bay at the default priority 0 Optimise has nothing to do. Give the places you want filled first a higher priority, then press Optimise. When a
row moves nothing, its gold dot tells you why.

**Why do items wait in the Warehouse Input?** Mostly because **each rack bay holds one item type** until it is empty
again. A wall of forty bays holds forty item types, however much room is left in them: sixteen colours of wool and
sixteen of carpet take 32 bays before anything else arrives. The next new type then has no free bay and waits in the
input. Nothing is lost, and the input's goggles say *Not stored: no free place for this item type*. Add bays, or put a
chest behind a Warehouse Interface for the long tail of types you own only a few of. The other reasons the input shows
are a full warehouse, a full accepting port that was the only place left, a storage filter that takes the item nowhere, a
stock rule at its maximum, or in package mode a box that needs a bay with a Package Filter.

**My input fills up at a maximum.** That is the maximum working: it only says how much may be **stored**, so above it
the crane takes no more and the rest **waits in the Warehouse Input** on purpose (*Not stored: a stock rule for these
items is at its maximum*). With one input, everything behind that item waits too. A maximum never sends anything away;
to do that, add an **overflow**: a Warehouse Output switched to *accept* with the wrench, with a **negative rank** and a
chest or a belt behind it. It takes whatever is above the maximum (see [The warehouse port](#the-warehouse-port), and
the Ponder scene "An Overflow for a Warehouse"). If what you really want is a large store that is used up first, do not
set a maximum at all: set only a **minimum**, and give the extra chests or bays a **lower priority** than your main
racks. They are filled last and emptied first, and the minimum counts them as stock too.

## Compatibility

### JEI and EMI

Wareworks needs no recipe viewer. **JEI** is an optional extra: with any JEI for Minecraft 1.21.1 (19.8.4.110 or
newer; tested with 19.8.4.110, 19.19.6.236, 19.21.0.247, 19.57.0.451 and 19.64.0.454), its **+** on a crafting recipe
lays the recipe into a warehouse terminal's crafting grid while the terminal's screen is open (see **Craft at the
terminal**). Create 6.0.10 is built against JEI 19.21.0.247, and with an older JEI Create's own JEI integration does
not load; Wareworks' **+** works either way. Without JEI nothing changes. JEI is only needed on the client: a server needs none, and a player
without it lays recipes by hand. Shift on the **+** does the same as a plain click, because laying a recipe moves no
items; the amount field says how many items Fetch brings ingredients for.

With a **Warehouse Production** screen open, the **+** on a recipe of any JEI category writes it into the selected
pattern tab, with its result and amounts: a crafting recipe in its own grid, so it suits a Crafter Feeder, and a
machine's recipe, such as Create's saw, in the cells in order. Recipes a pattern cannot hold, such as one that makes a
fluid, needs more than two fluids or more than 1000 mB of one, have a greyed-out **+** that says why. A recipe's fluid
inputs are laid as fluid cells.

**EMI** is not supported directly: Wareworks has no EMI plugin, so with EMI and no JEI, EMI's **+** does not work at
the terminal, and the crafting grid works exactly as without a recipe viewer.

### CC: Tweaked

With **CC: Tweaked** (1.116.1 or newer) installed, a **Warehouse Terminal** is a peripheral of type
`wareworks_terminal`: a computer next to it, or connected through a wired modem, can read the terminal's stock list,
place requests delivered into the terminal or through one of its package doors, and follow its open requests.

```lua
local terminal = peripheral.find("wareworks_terminal")
local ok, result = terminal.request("minecraft:iron_ingot", 16)
```

A computer request is an ordinary request, like a warehouse output's redstone pulse: the crane fetches the items, a
stock rule's reserve holds items back from it, and the usual caps (`maxTerminalRequestAmount`, the open request limits)
apply. There are no events and no cancel yet. A server can switch computer access off with `computers.computerAccess`.
Without CC: Tweaked nothing changes. The full Lua API with examples is in [docs/computercraft.md](docs/computercraft.md).

### Create: Electro Energetics

The **Electric Motor** of Create: Electro Energetics is an ordinary Create rotation source, so it drives a stacker crane
through the shaft under the dock like any other motor; Wareworks needs no setting for it. What to know, with CEE's
default config:

* **Below 80 V the motor stops** (`motorMinVoltage`), and with it the crane, which waits as on any lost rotation and
  carries on when the voltage is back.
* **Its stress capacity depends on the voltage, not on the speed:** V² / 30 SU (`motorResistance` 30 Ω). A sagging
  supply can therefore overstress the network, and the crane waits until the capacity is back.
* The crane needs 4 SU per RPM (`stressImpact`), so a motor driving only the crane needs about:

| Crane speed | Stress | Voltage |
|---|---|---|
| 64 RPM | 256 SU | 88 V |
| 128 RPM | 512 SU | 124 V |
| 256 RPM | 1024 SU | 175 V |

The motor turns at 32 RPM until you set its speed. A different CEE or Wareworks config (`motorMinVoltage`,
`motorResistance`, `rotorStressMultiplier`, `stressImpact`) changes these numbers; anything else on the same network adds
its own stress.

### Create: Schematic Checker (for server operators)

A server that runs **Create: Schematic Checker** has to list Wareworks in `config/CSC/config.toml`. The checker's
mod-whitelist mode is on out of the box (`WhiteListModEnable = true` under `[core]`), so unless you switched it off,
your server is affected. Add `"wareworks"` to `WhiteListModList` and **keep every entry that is already in it: append,
do not replace the list.** The checker ships with a list of its own — in 2.27.47 `create`, `minecraft`,
`createaddition`, `railways`, `copycats` and nine more — and every mod a replaced list leaves out loses the block data
of its blocks in every upload:

```toml
[core]
WhiteListModList = [ ...the entries already there..., "wareworks" ]
```

Without it, the checker removes Wareworks blocks that carry block data from every uploaded schematic — in the report
that led here ([#25](https://github.com/Richie1710/create-wareworks/issues/25)), every rack bay. The hologram still
shows them, because it is drawn from your own copy of the file, but the Schematicannon and its material checklist work
from the server's copy and leave them out.

Listing Wareworks is safe: **Create prints a Wareworks block with its settings and never with its contents.** Only
settings can travel — a filter (one item of it), a priority, a port's amount, rank and redstone mode, the aisle letter,
the mast height, a stock keeper's rules and a List Desk's list. The rules and the list travel only in Schematic and
Quill's instant upload: an ordinary save is taken on your client, which is never sent them, and a print from it leaves a
standing keeper's rules and a standing desk's list as they are. Items, fluids, buffers, the crane's load, clipboards and orders never travel. A printed rack bay, fluid bay,
station or crane is empty, a print over a standing one leaves what it holds and what it counts where it is, and a
pallet caught in the saved area is left out of the print (an operator's creative instant print is the exception: it
keeps every entity as it was saved, so a saved pallet comes along). The schematic file itself can contain a block's
contents, just as it contains a chest's; Create never places them. In-world tests save and print every Wareworks
block, configured and stocked, through Create's own schematic code, and fail on any item that travels.

## Building from source

Requires a JDK 21 (`JAVA_HOME` must point to it).

```bash
./gradlew build              # compile, run unit tests, build the jar into build/libs
./gradlew runClient          # development client
./gradlew runServer          # development dedicated server (run/server)
./gradlew runGameTestServer  # in-world GameTests; exit code = number of failures
./gradlew runData            # data generation into src/generated/resources
./gradlew runVisualTest      # client screenshots into run/visual/screenshots
./gradlew runRobustnessTest  # chunk unload, save and rejoin, blocks broken mid-job
./gradlew runShowcase        # builds a playable showcase world into run/showcase/saves
```

The development runs start without JEI. Add `-Pwareworks.jei` to run with the JEI the mod is compiled against, or
`-Pwareworks.jei=<version>` for another JEI for Minecraft 1.21.1.
In the same way, `-Pwareworks.cc[=<version>]` adds CC: Tweaked and `-Pwareworks.cee[=<version>]` Create: Electro
Energetics to the development runs.

On Windows use `gradlew.bat`. To play the showcase world, copy `run/showcase/saves/wareworks_showcase` into `run/saves`,
start `./gradlew runClient` and pick **"Wareworks Showcase"**.

## Documentation

* [Architecture](docs/architecture.md): layers, package tree, design decisions
* [Warehouse system](docs/warehouse-system.md): interface, controller, addressing, stock index, jobs, reservations, stock
  rules, config
* [Stacker crane](docs/stacker-crane.md): block, state machine, kinetics, rendering, sounds
* [Hand truck](docs/hand-truck.md): what it carries, the penalty, why a loaded truck stays with you, config
* [Computers](docs/computercraft.md): the CC: Tweaked peripheral on the warehouse terminal, its Lua API and examples
* [Dependencies](docs/dependencies.md): versions, Create APIs in use, known harmless log warnings
* [Roadmap](docs/roadmap.md): milestones and planned features
* [Manual test checklist](docs/manual-test-checklist.md): play-test checks

## AI disclosure

* **Images:** artwork such as the project logo was generated with AI. The screenshots in this README are in-game
  captures.
* **Code:** the code was written with AI assistance.
* **Human review:** every AI-generated part, whether image or code, was reviewed by a human before it was released.

## License

Copyright (C) 2026 Richie1710

Create: Wareworks is released under the [GNU General Public License v3.0](LICENSE) (GPL-3.0-only).

You may use, modify and redistribute it, but copies and modified versions must stay under the same license, keep the
copyright and license notices, and make their source code available.

Create, Ponder, Flywheel and Registrate belong to their respective authors; this addon depends on them and ships none of
their code.
