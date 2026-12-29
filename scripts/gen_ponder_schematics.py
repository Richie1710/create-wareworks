"""Generates the Ponder scene schematics of Create: Wareworks.

Writes gzip-compressed NBT structure templates (Minecraft 1.21.1, DataVersion 3955) into
src/main/resources/assets/wareworks/ponder/<path>.nbt. Ponder loads them with
StructureTemplate.load(...) without a DataFixer, so block ids must already be 1.21.1 names.

Each file is only a stage:
  * layer y = 0 is a checkerboard base plate (white_concrete / snow_block), like Create's scenes;
  * every position above it carries an explicit "minecraft:air" entry.

The air entries are the point of this script. A PonderLevel's bounds are the bounding box of the
blocks the template actually places, NOT the "size" tag, and
ReplaceBlocksInstruction silently skips every position outside those bounds. Without air entries a
scene could not setBlock anything above the plate. Because the whole volume is in bounds, the scenes
build themselves with scene.world().setBlock(...) and no Wareworks block state ever ends up in a
.nbt file, so block state or block entity changes never require regenerating these templates.

Usage (from the repository root):
    py scripts/gen_ponder_schematics.py            # (re)generate all templates, then verify them
    py scripts/gen_ponder_schematics.py --verify   # only verify the existing files

Output is deterministic (gzip mtime 0), so regenerating unchanged templates produces identical files.
"""

import gzip
import io
import pathlib
import struct
import sys

DATA_VERSION = 3955  # SharedConstants.WORLD_VERSION of Minecraft 1.21.1
AIR = "minecraft:air"
# Create's ponder base plate, see any file under build/api-src/create/assets/create/ponder/.
PLATE_LIGHT = "minecraft:white_concrete"
PLATE_DARK = "minecraft:snow_block"

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT_DIR = REPO_ROOT / "src/main/resources/assets/wareworks/ponder"

# Scene path -> (size x, size y, size z). The path is what the scene passes to addStoryBoard, so it
# resolves to assets/wareworks/ponder/<path>.nbt. Keep in sync with dev.wareworks.client.ponder.
#
# The aisle scenes share one 9 x 7 x 9 stage (a square 9 base plate, configureBasePlate(0, 0, 9)):
#   aisle along +X at z = 4, controller x = 0, dock x = 1, six rails x = 2..7,
#   rack plane LEFT  z = 3 with its inventories at z = 2,
#   rack plane RIGHT z = 5 with its inventories at z = 6.
# The interface and terminal close-ups use a smaller 7 x 6 x 7 stage (square 7 base plate) with the aisle at z = 3.
# The corner scene (M21) uses the same square 9 plate with a second aisle at right angles: aisle A runs east at
#   z = 3 over x = 1..6 and aisle B south at x = 6 over z = 3..8, with one rack plane beside each
#   (dev.wareworks.client.ponder.scenes.PonderNetwork).
# The junction scene (M22) uses that plate as a comb: the main run east at z = 2 over x = 1..8, with two side aisles
#   south at x = 3 and x = 6 over z = 2..6, racks on the far side of each and the collecting port at x = 1, z = 3.
# The two cranes scene (issue #14) uses the junction scene's comb on the same plate: its last main-run block x = 8 is a
#   second Stacker Crane dock facing west instead of a rail, with its own creative motor in the plate below it
#   (dev.wareworks.client.ponder.scenes.TwoCraneScenes, PonderNetwork#twoCranes).
# The two aisle-free rack bay scenes (M28) have no aisle at all, because a bay works standalone: rack_bay is one bay in
#   the middle of a square 3 plate, and rack_wall is a 3 x 3 wall on the far row (z = 4) of a square 7 plate, so
#   nothing stands between the camera and the bays' fronts (dev.wareworks.client.ponder.scenes.RackBayScenes).
#   rack_bay's plate is deliberately the smallest of all of them, because that scene draws one block at twice the
#   usual scale (RackBayScenes.SINGLE_SCALE) and the plate is what has to fit around it.
# The fluid bay scene (M30) uses the shared square 9 plate: it needs the aisle, because the loop it teaches is the
#   crane's (dev.wareworks.client.ponder.scenes.FluidBayScenes), with the rack plane RIGHT carrying the input, a rack
#   bay, the fluid bay, a fluid pipe and a Create Fluid Tank from positions 2 to 6.
# The fluid request scene (M31) uses the shared square 9 plate too: the terminal on the rack plane RIGHT at position 2,
#   the rack bay of empty buckets and the fluid bay on the plane LEFT at positions 3 and 5, and the pipe and the Create
#   Fluid Tank behind the fluid bay at z = 2 and z = 1, on the side the camera draws
#   (dev.wareworks.client.ponder.scenes.FluidBayScenes#askingForFluid).
# The door ordering scene (M27) uses the shared square 9 plate too: the terminal and the door's port on the rack plane
#   LEFT at positions 1 and 4, the door's Packager in front of the port with its sign, Smart Observer and Stock Link
#   around it, and the racks the iron comes from on the plane RIGHT (dev.wareworks.client.ponder.scenes.PackageScenes).
# The Crafter Feeder scene (issue #34) uses the shared square 9 plate: the input and the production station on the rack
#   plane LEFT at positions 2 and 3, the Crafter and the feeder behind them at z = 2 (the feeder's creative motor set
#   into the plate under it), and the racks the coal and sticks come from on the plane RIGHT
#   (dev.wareworks.client.ponder.scenes.CrafterFeederScenes).
# The hand truck scene (issue #37) is an aisle-free square 5 plate: a chest at x = 1, z = 3, set down again at x = 3,
#   with the armour stand that pushes the truck on the row z = 1 in front of them
#   (dev.wareworks.client.ponder.scenes.HandTruckScenes).
# The Schematicannon Requester scene (issue #45) uses the shared square 9 plate: the terminal on the rack plane LEFT at
#   position 4, the player's belt sunk into the plate behind the rack wall (z = 2, x = 5..3, its motor at x = 5, z = 1),
#   the chest at the belt's end (x = 2, z = 2) with the Schematicannon west of it and the requester north of that, the
#   stone on the plane RIGHT and a 2 x 2 floor printed at x = 6..7, z = 0..1
#   (dev.wareworks.client.ponder.scenes.RequesterScenes).
# The Recipe Selector scene (ADR-085) uses the shared square 9 plate: the return input and the production station on the
#   rack plane LEFT at positions 3 and 4, the saw behind the station at z = 2 with the selector against its west side
#   (later a Basin there with a Mixer two above it, y = 3), and the cobbled deepslate on the plane RIGHT
#   (dev.wareworks.client.ponder.scenes.RecipeSelectorScenes#local).
# The Ender Recipe Selector scene (ADR-085) is aisle-free on the square 9 plate: the station, its Packager and its
#   return input at the back right (x = 5..6, z = 6..7), the factory's Packager, chest, saw and Ender selector at the
#   front left (x = 1..3, z = 2..3) (dev.wareworks.client.ponder.scenes.RecipeSelectorScenes#ender).
# The package mode scene (issue #40, ADR-086) uses the shared square 9 plate: the input with a funnel on it, the stock
#   keeper, the terminal and the signed door (port, Packager behind it, sign beside it) on the rack plane LEFT at
#   positions 1, 2, 3 and 5, and the rack the box goes into on the plane RIGHT at position 3
#   (dev.wareworks.client.ponder.scenes.PackageScenes#packageMode).
# The crane door scene (issue #64, ADR-090) is a 9 x 7 x 5 stage, nine long and five deep (configureBasePlate(0, -2, 9)
#   centres it): the aisle along +X at z = 2 (controller x = 0, dock x = 1, rails x = 2..8) and the wall across it at
#   x = 5 up to y = 4, with the sill and two door parts in it (dev.wareworks.client.ponder.scenes.CraneDoorScenes).
# The crane lights scene (issue #65) uses the small aisle (PonderAisle.SMALL, as warehouse/interface): a crane with the
#   Crane Beacon on its mast head and a storage location on each side (dev.wareworks.client.ponder.scenes.CraneLightScenes).
# The Crane Fluid Tank scene (issue #70) uses the wide aisle (PonderAisle.WIDE): a Fluid Bay on one side, a production
#   station with a pump, a pipe, a Basin and a Mixer behind it on the other
#   (dev.wareworks.client.ponder.scenes.CraneTankScenes).
# The two fluid station scenes (issue #77) use the wide aisle (PonderAisle.WIDE) as well: a Fluid Bay on one side, the
#   Fluid Intake with a tank, a pipe and a pump behind it, or the Fluid Output with a lever beside it and a pump, a pipe,
#   a Basin and a Mixer behind it, on the other (dev.wareworks.client.ponder.scenes.FluidStationScenes).
# The Fluid Filling Station scene (ADR-095) uses the wide aisle (PonderAisle.WIDE) too: a Fluid Bay on one side, the
#   station alone on the other (dev.wareworks.client.ponder.scenes.FluidStationScenes#filling).
TEMPLATES = {
    "stacker_crane/overview": (9, 7, 9),
    "warehouse/corner": (9, 7, 9),
    "warehouse/junction": (9, 7, 9),
    "warehouse/two_cranes": (9, 7, 9),
    "warehouse/interface": (7, 6, 7),
    "warehouse/filters": (9, 7, 9),
    "warehouse/storing": (9, 7, 9),
    "warehouse/retrieving": (9, 7, 9),
    "warehouse/terminal": (7, 6, 7),
    "warehouse/requesting": (9, 7, 9),
    "warehouse/production": (9, 7, 9),
    "warehouse/production_chain": (9, 7, 9),
    "warehouse/stock_rules": (9, 7, 9),
    "warehouse/restocking": (9, 7, 9),
    "warehouse/port_requesting": (9, 7, 9),
    "warehouse/port_accepting": (9, 7, 9),
    "warehouse/port_collecting": (9, 7, 9),
    "warehouse/packages_at_the_door": (9, 7, 9),
    "warehouse/rack_bay": (3, 6, 3),
    "hand_truck/carrying": (5, 4, 5),
    "warehouse/rack_wall": (7, 7, 7),
    "warehouse/bays_in_an_aisle": (9, 7, 9),
    "warehouse/fluid_bay": (9, 7, 9),
    "warehouse/fluid_request": (9, 7, 9),
    "warehouse/ordering_to_a_door": (9, 7, 9),
    "warehouse/crafter_feeder": (9, 7, 9),
    "requester/ordering": (9, 7, 9),
    "warehouse/recipe_selector": (9, 7, 9),
    "warehouse/ender_recipe_selector": (9, 7, 9),
    "warehouse/package_mode": (9, 7, 9),
    "warehouse/fluid_pattern": (9, 7, 9),
    "crane_door/overview": (9, 7, 5),
    "list_desk/overview": (7, 5, 7),
    "crane_beacon/lights": (7, 6, 7),
    "crane_fluid_tank/tank": (9, 7, 9),
    "fluid_intake/overview": (9, 6, 9),
    "fluid_output/overview": (9, 6, 9),
    "fluid_filling_station/overview": (9, 6, 9),
}

TAG_END, TAG_INT, TAG_STRING, TAG_LIST, TAG_COMPOUND = 0, 3, 8, 9, 10


# --- writer ---------------------------------------------------------------------------------------------------------

def _string(value):
    data = value.encode("utf-8")
    return struct.pack(">H", len(data)) + data


def _named(tag_type, name, payload):
    return bytes([tag_type]) + _string(name) + payload


def _int(value):
    return struct.pack(">i", value)


def _int_list(values):
    return bytes([TAG_INT]) + _int(len(values)) + b"".join(_int(v) for v in values)


def _compound_list(compounds):
    # Each element is a compound payload terminated by TAG_End.
    return bytes([TAG_COMPOUND]) + _int(len(compounds)) + b"".join(c + bytes([TAG_END]) for c in compounds)


def plate_and_air(size):
    """(palette, blocks): checkerboard plate at y = 0, explicit air everywhere above it.

    Returns the palette as a list of block ids and the blocks as a list of ((x, y, z), palette index).
    """
    sx, sy, sz = size
    palette = [PLATE_LIGHT, PLATE_DARK, AIR]
    blocks = []
    for x in range(sx):
        for z in range(sz):
            blocks.append(((x, 0, z), 0 if (x + z) % 2 == 0 else 1))
            for y in range(1, sy):
                blocks.append(((x, y, z), 2))
    return palette, blocks


def build_template(size):
    palette, blocks = plate_and_air(size)
    palette_tags = [_named(TAG_STRING, "Name", _string(name)) for name in palette]
    block_tags = [
        _named(TAG_LIST, "pos", _int_list(list(pos))) + _named(TAG_INT, "state", _int(state))
        for pos, state in blocks
    ]
    body = (
        _named(TAG_INT, "DataVersion", _int(DATA_VERSION))
        + _named(TAG_LIST, "size", _int_list(list(size)))
        + _named(TAG_LIST, "palette", _compound_list(palette_tags))
        + _named(TAG_LIST, "blocks", _compound_list(block_tags))
        + _named(TAG_LIST, "entities", _compound_list([]))
    )
    return _named(TAG_COMPOUND, "", body + bytes([TAG_END]))


def write_template(path, size):
    for axis in size:
        if axis < 1:
            raise SystemExit(f"{path.name}: every axis must be at least 1, got {size}")
    raw = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as gz:
        gz.write(build_template(size))
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(raw.getvalue())


# --- reader (verification) ------------------------------------------------------------------------------------------

class _Reader:
    def __init__(self, data):
        self.data = data
        self.pos = 0

    def take(self, fmt):
        size = struct.calcsize(fmt)
        (value,) = struct.unpack_from(fmt, self.data, self.pos)
        self.pos += size
        return value

    def string(self):
        length = self.take(">H")
        value = self.data[self.pos:self.pos + length].decode("utf-8")
        self.pos += length
        return value

    def payload(self, tag_type):
        simple = {1: ">b", 2: ">h", TAG_INT: ">i", 4: ">q", 5: ">f", 6: ">d"}
        if tag_type in simple:
            return self.take(simple[tag_type])
        if tag_type == TAG_STRING:
            return self.string()
        if tag_type == TAG_LIST:
            element = self.take(">b")
            return [self.payload(element) for _ in range(self.take(">i"))]
        if tag_type == TAG_COMPOUND:
            result = {}
            while True:
                child = self.take(">b")
                if child == TAG_END:
                    return result
                name = self.string()  # read the name first: in "d[k] = v" Python evaluates v before k
                result[name] = self.payload(child)
        if tag_type in (7, 11, 12):
            fmt = {7: ">b", 11: ">i", 12: ">q"}[tag_type]
            return [self.take(fmt) for _ in range(self.take(">i"))]
        raise ValueError(f"unsupported tag type {tag_type}")


def verify_template(path, size):
    if not path.is_file():
        raise SystemExit(f"{path.name}: missing, run py scripts/gen_ponder_schematics.py")
    root_reader = _Reader(gzip.decompress(path.read_bytes()))
    if root_reader.take(">b") != TAG_COMPOUND or root_reader.string() != "":
        raise SystemExit(f"{path.name}: root must be an unnamed compound")
    root = root_reader.payload(TAG_COMPOUND)
    problems = []
    if root.get("DataVersion") != DATA_VERSION:
        problems.append(f"DataVersion {root.get('DataVersion')} != {DATA_VERSION}")
    if root.get("size") != list(size):
        problems.append(f"size {root.get('size')} != {list(size)}")
    palette = [entry.get("Name") for entry in root.get("palette", [])]
    if palette != [PLATE_LIGHT, PLATE_DARK, AIR]:
        problems.append(f"unexpected palette {palette}")

    sx, sy, sz = size
    seen = {}
    for block in root.get("blocks", []):
        seen[tuple(block["pos"])] = block["state"]
    expected = {}
    for x in range(sx):
        for z in range(sz):
            expected[(x, 0, z)] = 0 if (x + z) % 2 == 0 else 1
            for y in range(1, sy):
                expected[(x, y, z)] = 2
    if seen != expected:
        missing = sorted(set(expected) - set(seen))
        wrong = sorted(p for p in set(expected) & set(seen) if expected[p] != seen[p])
        # The air entries are what puts the whole volume into the PonderLevel bounds.
        problems.append(f"blocks do not cover the volume exactly ({len(missing)} missing, {len(wrong)} wrong state)")
    if root.get("entities") != []:
        problems.append("entities must be empty (Ponder drops schematic entities)")
    if problems:
        raise SystemExit(f"{path.name}: " + "; ".join(problems))
    print(f"ok  {path.relative_to(REPO_ROOT).as_posix()}  size={size}  blocks={len(expected)}")


def main(argv):
    verify_only = "--verify" in argv
    for name, size in TEMPLATES.items():
        path = OUT_DIR / f"{name}.nbt"
        if not verify_only:
            write_template(path, size)
        verify_template(path, size)


if __name__ == "__main__":
    main(sys.argv[1:])
