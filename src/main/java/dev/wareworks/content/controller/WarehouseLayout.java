package dev.wareworks.content.controller;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.crane.CraneGoggleInfo;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.BranchGeometry;
import dev.wareworks.core.address.NetworkGeometry;
import dev.wareworks.core.address.RackCandidate;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.address.StorageAddress;
import dev.wareworks.core.crane.CraneNetwork;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.warehouse.CraneRoute;
import dev.wareworks.core.warehouse.RouteTable;
import dev.wareworks.util.Headings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * World mapping of a whole warehouse: its dock, its {@link NetworkGeometry} and one {@link BranchLayout} per straight
 * branch ({@code docs/warehouse-system.md} §1, §4, ADR-033).
 * <p>
 * A warehouse of one aisle is a network of one branch, so everything here answers exactly what the single
 * {@code BranchLayout} answered before M21 — the same rack positions, the same addresses, the same containment.
 * <p>
 * <b>The ownership rule lives here.</b> A block laterally beside a corner is beside a <i>straight</i> rail of two
 * perpendicular branches at once, so {@link #candidates(BlockPos)} answers with up to four positions, one per
 * horizontal neighbour that is an aisle block. Which of them owns the block is decided by the member standing there:
 * a storage interface faces away from its branch, a station faces towards it, and because each candidate has a
 * distinct aisle block beside it, each requires a <b>distinct facing</b>. Exactly zero or one can therefore be
 * satisfied — the rule is total, and there are no dead corners.
 * <p>
 * <b>It owns its route table.</b> A layout is a value — it is compared by value and replaced only when the warehouse
 * really differs — so it has exactly the lifetime of the shape it maps, which makes it the right owner of everything
 * derived from that shape: {@link #routes()} derives the {@link RouteTable} on first use and keeps it for the life of
 * the layout (M22 review fix, ADR-035). That is why this is a class rather than a record: nothing about the warehouse
 * is cached globally any more.
 */
public final class WarehouseLayout {
    private final BlockPos dock;
    private final Direction dockFacing;
    private final NetworkGeometry network;
    private final List<BranchLayout> branches;

    /** Derived on first use and kept for the life of this layout, i.e. for the life of this shape ({@link #routes}). */
    private volatile RouteTable routes;

    public WarehouseLayout(BlockPos dock, Direction dockFacing, NetworkGeometry network,
            List<BranchLayout> branches) {
        this(dock, dockFacing, network, branches, null);
    }

    /**
     * The same warehouse with a {@link RouteTable} it may adopt instead of deriving one: a layout that differs only in
     * its aisle letters describes the very same rails, and reusing the table keeps a re-lettering from throwing away
     * route costs that cannot have changed.
     *
     * @param derived a table of exactly {@code network}, or {@code null} to derive one on first use
     */
    private WarehouseLayout(BlockPos dock, Direction dockFacing, NetworkGeometry network,
            List<BranchLayout> branches, RouteTable derived) {
        this.dock = Objects.requireNonNull(dock, "dock").immutable();
        this.dockFacing = Objects.requireNonNull(dockFacing, "dockFacing");
        this.network = Objects.requireNonNull(network, "network");
        this.branches = List.copyOf(Objects.requireNonNull(branches, "branches"));
        if (this.branches.size() != network.branchCount())
            throw new IllegalArgumentException("one layout per branch: " + this.branches.size() + " for "
                    + network.branchCount());
        for (int i = 0; i < this.branches.size(); i++) {
            if (this.branches.get(i).branch() != i)
                throw new IllegalArgumentException("branch " + i + " carries index "
                        + this.branches.get(i).branch());
        }
        if (!this.branches.getFirst().dock().equals(this.dock))
            throw new IllegalArgumentException("the first branch starts at the dock: "
                    + this.branches.getFirst().dock());
        this.routes = derived != null && derived.network().equals(network) ? derived : null;
    }

    /** The dock block of this warehouse: position 0 of the aisle at it. */
    public BlockPos dock() {
        return dock;
    }

    /** The dock's facing, i.e. the heading of the branch at the dock. */
    public Direction dockFacing() {
        return dockFacing;
    }

    /** The size and shape of this warehouse's rails, in dock-relative offsets. */
    public NetworkGeometry network() {
        return network;
    }

    /** The world mapping of every branch, in branch order. */
    public List<BranchLayout> branches() {
        return branches;
    }

    /** The warehouse a single aisle is: one branch, at the dock, running along the dock's facing. */
    public static WarehouseLayout single(BranchLayout aisle) {
        Objects.requireNonNull(aisle, "aisle");
        if (aisle.branch() != RackPosition.FIRST_BRANCH)
            throw new IllegalArgumentException("a single-aisle warehouse is its first branch: " + aisle.branch());
        NetworkGeometry geometry = NetworkGeometry.of(aisle.geometry(), Headings.of(aisle.facing()));
        return new WarehouseLayout(aisle.dock(), aisle.facing(), geometry, List.of(aisle));
    }

    /**
     * The warehouse a discovered {@link NetworkGeometry} describes around {@code dock}, with the aisle letter of the
     * first branch taken from {@code letter}. Every branch origin is the dock plus the branch's own offset.
     */
    public static WarehouseLayout of(BlockPos dock, Direction dockFacing, NetworkGeometry network,
                                     Optional<Character> letter) {
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(letter, "letter");
        List<BranchLayout> branches = new ArrayList<>(network.branchCount());
        for (BranchGeometry branch : network.branches()) {
            BlockPos origin = dock.offset(branch.originDx(), 0, branch.originDz());
            AisleGeometry geometry = new AisleGeometry(branch.length(), network.height());
            branches.add(new BranchLayout(origin, Headings.direction(branch.heading()), geometry,
                    branch.index() == RackPosition.FIRST_BRANCH ? letter : Optional.empty(), branch.index()));
        }
        return new WarehouseLayout(dock, dockFacing, network, branches);
    }

    public int branchCount() {
        return branches.size();
    }

    /** The dock's facing, i.e. the heading of the first branch. Named as {@link BranchLayout#facing()} is. */
    public Direction facing() {
        return dockFacing;
    }

    /** The mast height every branch shares. */
    public int height() {
        return network.height();
    }

    /**
     * The size of the branch at the dock — the whole warehouse of every build that never bends, and the number the
     * controller's status and goggle lines have always shown.
     */
    public AisleGeometry geometry() {
        return firstBranch().geometry();
    }

    /** The aisle letter of the branch at the dock, if it has one. */
    public Optional<Character> letter() {
        return firstBranch().letter();
    }

    /** The mapping of one branch, by index. */
    public BranchLayout branch(int index) {
        return branches.get(Objects.checkIndex(index, branches.size()));
    }

    /** The same warehouse with another aisle letter on the branch at the dock; the other branches keep theirs. */
    public WarehouseLayout withLetter(char aisleLetter) {
        if (firstBranch().letter().equals(Optional.of(aisleLetter)))
            return this;
        List<BranchLayout> relettered = new ArrayList<>(branches);
        relettered.set(RackPosition.FIRST_BRANCH, firstBranch().withLetter(aisleLetter));
        return new WarehouseLayout(dock, dockFacing, network, relettered, routes);
    }

    /** The same warehouse with the letters of the branches beyond the first one replaced, in branch order. */
    public WarehouseLayout withBranchLetters(List<Optional<Character>> letters) {
        Objects.requireNonNull(letters, "letters");
        List<BranchLayout> lettered = new ArrayList<>(branches.size());
        for (int i = 0; i < branches.size(); i++) {
            BranchLayout branch = branches.get(i);
            Optional<Character> letter = i < letters.size() ? letters.get(i) : Optional.empty();
            lettered.add(i == RackPosition.FIRST_BRANCH || letter.isEmpty() ? branch : branch.withLetter(letter.get()));
        }
        return new WarehouseLayout(dock, dockFacing, network, lettered, routes);
    }

    /**
     * The aisle letters of this warehouse as one character per branch, in branch order, for the goggle data of a crane
     * that drives all of them ({@link dev.wareworks.content.crane.CraneGoggleInfo}): a branch without a letter is
     * {@value dev.wareworks.content.crane.CraneGoggleInfo#NO_LETTER}, so the letters behind it still name their own
     * branch.
     */
    public String branchLetters() {
        StringBuilder letters = new StringBuilder(branches.size());
        for (BranchLayout branch : branches)
            letters.append(branch.letter().orElse(CraneGoggleInfo.NO_LETTER));
        return letters.toString();
    }

    /** The branch at the dock — the whole warehouse of every build that never bends. */
    public BranchLayout firstBranch() {
        return branches.get(RackPosition.FIRST_BRANCH);
    }

    /** The branch a rack position belongs to, or empty if the warehouse has no such branch. */
    public Optional<BranchLayout> branchOf(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        return branchAt(rack.branch());
    }

    /** The branch with this index, or empty if the warehouse has no such branch (a label of an aisle that is gone). */
    public Optional<BranchLayout> branchAt(int index) {
        return index >= 0 && index < branches.size() ? Optional.of(branches.get(index)) : Optional.empty();
    }

    /**
     * World direction of a rack side on one branch. A branch this warehouse does not have answers the side on the
     * branch at the dock, which is where a crane whose aisle vanished is put back anyway.
     */
    public Direction sideDirection(int branch, Side side) {
        return branchAt(branch).orElseGet(this::firstBranch).sideDirection(side);
    }

    /**
     * World position of a rack position of this warehouse, or empty when the warehouse has no such branch at all — a
     * record saved while the network still had that aisle, a crane job planned then, or a stock rule kept across a
     * rebuild. Such a label stands for <b>no block</b>, and a caller that acts on the world has to know that.
     */
    public Optional<BlockPos> worldPosOf(RackPosition rack) {
        return branchOf(rack).map(branch -> branch.rackPos(rack));
    }

    /**
     * World position of a rack position, for the callers that only ask the world a question about it.
     * <p>
     * A position naming a branch this warehouse does not have answers the <b>dock</b> block. That block is an aisle
     * block and therefore never a rack position of any warehouse, so every question asked about it gets the harmless
     * answer: no member stands there, no request is addressed to it, no keeper and no production station is at it.
     * It deliberately does <b>not</b> answer the first branch's block at the same position any more: that is a real
     * rack of another aisle, holding another player's chest, and reading a vanished aisle's label as that block
     * cancelled the requests of a perfectly good output station (M21 review fix). A caller that must tell "no block"
     * apart from a block asks {@link #worldPosOf}.
     */
    public BlockPos rackPos(RackPosition rack) {
        return worldPosOf(rack).orElse(dock);
    }

    /** Position {@code x} on the aisle line of {@code branch}. */
    public BlockPos aislePos(int branch, int x) {
        return branch(branch).aislePos(x);
    }

    /** Whether {@code rack} is a rack position of this warehouse. */
    public boolean contains(RackPosition rack) {
        return network.contains(rack);
    }

    /**
     * Every rack position of this warehouse the block at {@code pos} could occupy — one per horizontal neighbour that
     * is an aisle block of a perpendicular branch, so at most four, in ascending branch order. Empty for an aisle block
     * itself and for anything further than one block from every branch.
     * <p>
     * Which candidate owns the block is decided by the member there ({@link WarehouseMember#isAlignedWith} against
     * {@link #branch(int)} of the candidate), never here.
     */
    public List<RackPosition> candidates(BlockPos pos) {
        Objects.requireNonNull(pos, "pos");
        int dy = pos.getY() - dock.getY();
        if (dy < 0 || dy >= network.height())
            return List.of();
        List<RackCandidate> candidates = network.candidates(pos.getX() - dock.getX(), pos.getZ() - dock.getZ());
        if (candidates.isEmpty())
            return List.of();
        List<RackPosition> positions = new ArrayList<>(candidates.size());
        for (RackCandidate candidate : candidates)
            positions.add(candidate.at(dy));
        return positions;
    }

    /** Whether {@code pos} is a rack position of this warehouse on at least one of its branches. */
    public boolean isRackPosition(BlockPos pos) {
        return !candidates(pos).isEmpty();
    }

    /**
     * The one rack position of {@code pos}, when the warehouse leaves no choice: a block laterally beside exactly one
     * branch. A block beside a corner has two candidates and is only decided by the member standing there
     * ({@link #candidates}), so this answers empty for it rather than guessing.
     * <p>
     * Every warehouse of one aisle — every warehouse up to 0.5.0 — has at most one candidate per block, so this is
     * literally what {@link BranchLayout#worldToLocal} answered there.
     */
    public Optional<RackPosition> worldToLocal(BlockPos pos) {
        List<RackPosition> candidates = candidates(pos);
        return candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty();
    }

    /**
     * World direction of a rack side on the branch the position belongs to. A position whose branch this warehouse
     * does not have answers the dock's facing, which is along an aisle and therefore never the direction of a rack
     * side — the same "this label names nothing" answer {@link #rackPos} gives, for the same reason.
     */
    public Direction sideDirection(RackPosition rack) {
        return branchOf(rack).map(branch -> branch.sideDirection(rack.side())).orElse(dockFacing);
    }

    /** The address of an unambiguous world position, if its branch has a letter ({@link #worldToLocal}). */
    public Optional<StorageAddress> addressOf(BlockPos pos) {
        return worldToLocal(pos).flatMap(this::address);
    }

    /**
     * Whether the rails join two aisles at all ({@link RouteTable#reachable}). Since the crane turns corners (M21,
     * ADR-033), every aisle of one connected warehouse answers true; a branch the warehouse no longer has answers
     * false.
     * <p>
     * This is the <b>weaker</b> of the two questions and is about branches only. Whether a crane can really get
     * somewhere depends on where it stands, not on which branch it is named on — a branch that a broken rail made
     * shorter than the crane's own position still exists and still meets its neighbours — so everything that decides
     * whether a job may be planned or kept asks {@link #canDriveTo} instead (M21 review fix).
     */
    public boolean reachable(int fromBranch, int toBranch) {
        return routes().reachable(fromBranch, toBranch);
    }

    /**
     * The route a crane at {@code (fromBranch, fromX)} drives to {@code (toBranch, toX)}, or empty when the rails do
     * not join them. Derived from the live network on every call and never stored, so a crane cannot hold a route to
     * rails a player has taken away ({@link RouteTable}, {@link dev.wareworks.core.warehouse.RouteCosts}).
     */
    public Optional<CraneRoute> route(int fromBranch, double fromX, int toBranch, double toX) {
        return route(fromBranch, fromX, toBranch, toX, WareworksConfig.turnPenaltyBlocks());
    }

    /**
     * The same route at an explicit turn price. Where the rails split there is more than one way and which one is
     * cheapest depends on what a quarter turn is worth, so the warehouse asks at the <b>server's own</b>
     * {@code crane.turnPenaltyBlocks} ({@link #route}) and can never mean a different way there than the crane drives
     * (M22, ADR-035). On a warehouse that does not split there is exactly one route, so the price cannot change it.
     */
    public Optional<CraneRoute> route(int fromBranch, double fromX, int toBranch, double toX,
            double turnPenaltyBlocks) {
        return routes().route(fromBranch, fromX, toBranch, toX, turnPenaltyBlocks);
    }

    /**
     * Whether a crane standing at {@code (fromBranch, fromX)} can really drive to {@code rack} — the question the
     * machine itself answers, asked from the crane's own <b>point</b> and not from its branch alone
     * ({@link RouteTable#canDrive}).
     */
    public boolean canDriveTo(int fromBranch, double fromX, RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        return routes().canDrive(fromBranch, fromX, rack.branch(), rack.x());
    }

    /**
     * The world blocks a crane drives over along {@code route}, leg by leg in driving order: every whole position a
     * leg touches, the partly driven ones at either end included (issue #76). A junction block appears at the end of
     * one leg and the start of the next.
     */
    public List<BlockPos> blocksAlong(CraneRoute route) {
        Objects.requireNonNull(route, "route");
        List<BlockPos> blocks = new ArrayList<>();
        for (CraneRoute.Leg leg : route.legs()) {
            double low = Math.min(leg.fromX(), leg.toX());
            double high = Math.max(leg.fromX(), leg.toX());
            int first = (int) Math.floor(low + 1.0e-6);
            int last = (int) Math.ceil(high - 1.0e-6);
            boolean forward = leg.isForward();
            for (int i = 0; i <= last - first; i++) {
                int x = forward ? first + i : last - i;
                Vec3 offset = railOffset(leg.branch(), x);
                blocks.add(dock.offset((int) Math.round(offset.x), (int) Math.round(offset.y),
                        (int) Math.round(offset.z)));
            }
        }
        return blocks;
    }

    /**
     * This warehouse's rails with their junction blocks and route costs derived ({@link RouteTable}), <b>held for the
     * life of this layout</b>.
     * <p>
     * A layout is replaced only when the warehouse really differs, so this is derived once per shape and read for every
     * route question after that: a planning pass that ranks a whole warehouse of candidates, the crane's own tick, a
     * home point's lamp and a member's goggles all read one table and one set of single-source passes. Every route
     * method here goes through it, so nothing about these rails is derived per question (M22 review fix).
     * <p>
     * Derived lazily rather than in the constructor: every periodic re-link check builds a layout to compare with the
     * one in hand, and a warehouse that has not changed must not pay for its links to find that out.
     */
    public RouteTable routes() {
        RouteTable known = routes;
        if (known == null)
            // Two threads may derive it at once; a table is a pure function of an immutable shape, so both are the
            // same answer and the loser's copy is simply dropped.
            routes = known = RouteTable.of(network);
        return known;
    }

    /**
     * The rails this warehouse's crane drives on, with {@code turnPenaltyBlocks} as the price of a quarter turn, built
     * on <b>this</b> layout's table: the machine and the controller that planned its job read the same derived rows.
     */
    public CraneNetwork craneNetwork(double turnPenaltyBlocks) {
        return CraneNetwork.of(routes(), turnPenaltyBlocks);
    }

    /**
     * The machine put back onto the aisle at the dock, at the nearest position that aisle has and facing the way it
     * runs: where a crane goes whose own aisle this warehouse no longer has (M21 review fix, ADR-033).
     * <p>
     * It is not a jump. {@link #railOffset} has been drawing the machine on the aisle at the dock ever since its own
     * aisle left the network — a label of a branch that is gone names no line of blocks at all — so this only makes
     * the crane's state say what a player has been looking at, and it is what gives the machine a route again:
     * without it the crane stands on rails the warehouse does not contain, every route from it is empty, and the
     * warehouse plans and aborts the same job for ever.
     */
    public CranePose parkedAtDock(CranePose pose) {
        Objects.requireNonNull(pose, "pose");
        BranchLayout first = firstBranch();
        double x = Math.min(Math.max(pose.x(), 0.0), first.geometry().length());
        double y = Math.min(Math.max(pose.y(), 0.0), height() - 1.0);
        return pose.handedOver(RackPosition.FIRST_BRANCH, x).withXY(x, y)
                .withYaw(CranePose.yawOf(Headings.of(first.heading())));
    }

    /**
     * The same machine, named the way <b>this</b> warehouse names it, after the warehouse it stood in was rebuilt into
     * this one: the world block the pose stood for is looked up on these branches, and the pose is renamed onto the
     * branch that runs through it (M21 review fix, ADR-033).
     * <p>
     * A rebuild can renumber a branch — the same index counted from the other end, or a different line of blocks under
     * the same index — and a machine that kept its old number would be drawn somewhere it never was and would drive
     * its route from a starting point it is not at. Nothing about the machine moves here: only its name changes, which
     * is the same rename a hand-over at a corner is ({@link CranePose#handedOver}).
     * <p>
     * The <b>yaw is kept</b>: a rebuild does not turn the machine. A branch that was rebuilt from its other end now
     * runs the other way, so an idle crane is squared up with it by the dock's own resting alignment, and a crane with
     * a job turns towards the leg it drives, as it does at every corner.
     * <p>
     * Empty when the block is no longer on any aisle of this warehouse, or when the two warehouses do not share a dock
     * — then the pose stands for nothing here and the caller decides ({@link #parkedAtDock}).
     */
    public Optional<CranePose> renamedFrom(WarehouseLayout previous, CranePose pose) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(pose, "pose");
        if (!previous.dock.equals(dock))
            return Optional.empty();
        return relabelledFrom(previous, pose);
    }

    /**
     * The same machine named the way <b>this</b> warehouse names it, coming from a warehouse with <b>another dock</b>
     * (issue #14, ADR-075): a member crane joining a warehouse from the frame of its own dock, or leaving it again. The
     * world block the pose stood for is looked up on these branches exactly as {@link #renamedFrom} does for a rebuild
     * at the same dock; nothing moves. Empty when that block is no aisle block of this warehouse.
     */
    public Optional<CranePose> relabelledFrom(WarehouseLayout previous, CranePose pose) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(pose, "pose");
        Vec3 offset = previous.railOffset(pose.branch(), pose.x());
        double worldX = previous.dock.getX() + offset.x;
        double worldZ = previous.dock.getZ() + offset.z;
        Direction.Axis was = previous.branchAt(pose.branch()).map(branch -> branch.heading().getAxis()).orElse(null);
        Optional<CranePose> anywhere = Optional.empty();
        for (BranchLayout branch : branches) {
            Direction heading = branch.heading();
            double dx = worldX - branch.origin().getX();
            double dz = worldZ - branch.origin().getZ();
            double along;
            if (heading.getAxis() == Direction.Axis.X) {
                if (dz != 0.0)
                    continue; // another line of blocks entirely
                along = dx * heading.getStepX();
            } else {
                if (dx != 0.0)
                    continue;
                along = dz * heading.getStepZ();
            }
            if (along < 0.0 || along > branch.geometry().length())
                continue;
            CranePose renamed = pose.handedOver(branch.branch(), along);
            // A corner block lies on two branches at once. The machine keeps the line it was driving on, so the
            // branch of the same axis wins and the other one is only the fallback.
            if (heading.getAxis() == was)
                return Optional.of(renamed);
            if (anywhere.isEmpty())
                anywhere = Optional.of(renamed);
        }
        return anywhere;
    }

    /**
     * The rack position of this warehouse that names the same block <b>from the same aisle block</b> as {@code rack}
     * does in {@code previous}, whose dock may be another one (issue #14, ADR-075): what a member crane's job locations
     * are relabelled through when it joins or leaves. A rack position is an aisle block plus a side, and of the one or
     * two branches through an aisle block exactly one runs across the side's direction, so the answer is unique. Empty
     * when that aisle block is not part of this warehouse, or no level of this warehouse is that high.
     */
    public Optional<RackPosition> rackFrom(WarehouseLayout previous, RackPosition rack) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(rack, "rack");
        Optional<BranchLayout> from = previous.branchOf(rack);
        if (from.isEmpty() || rack.y() >= height())
            return Optional.empty();
        BlockPos aisleBlock = from.get().aislePos(rack.x());
        Direction away = from.get().sideDirection(rack.side());
        for (BranchLayout branch : branches) {
            if (branch.heading().getAxis() == away.getAxis())
                continue;
            Optional<Integer> x = positionOn(branch, aisleBlock);
            if (x.isEmpty())
                continue;
            for (Side side : Side.values()) {
                if (branch.sideDirection(side) == away)
                    return Optional.of(new RackPosition(branch.branch(), x.get(), rack.y(), side));
            }
        }
        return Optional.empty();
    }

    /**
     * The branch and position of the aisle block at {@code pos} — on the branch that runs along {@code axis} when a
     * link block lies on two — or empty when it is no aisle block of this warehouse. Used to name a member dock in the
     * controller's own numbering (issue #14).
     */
    public Optional<int[]> aislePositionOf(BlockPos pos, Direction.Axis axis) {
        Objects.requireNonNull(pos, "pos");
        if (pos.getY() != dock.getY())
            return Optional.empty();
        Optional<int[]> anywhere = Optional.empty();
        for (BranchLayout branch : branches) {
            Optional<Integer> x = positionOn(branch, pos);
            if (x.isEmpty())
                continue;
            int[] found = {branch.branch(), x.get()};
            if (branch.heading().getAxis() == axis)
                return Optional.of(found);
            if (anywhere.isEmpty())
                anywhere = Optional.of(found);
        }
        return anywhere;
    }

    /** Where the aisle block at {@code pos} lies along {@code branch}; empty when it is not on that branch's line. */
    private static Optional<Integer> positionOn(BranchLayout branch, BlockPos pos) {
        Direction heading = branch.heading();
        int dx = pos.getX() - branch.origin().getX();
        int dz = pos.getZ() - branch.origin().getZ();
        int along;
        if (heading.getAxis() == Direction.Axis.X) {
            if (dz != 0)
                return Optional.empty();
            along = dx * heading.getStepX();
        } else {
            if (dx != 0)
                return Optional.empty();
            along = dz * heading.getStepZ();
        }
        return along >= 0 && along <= branch.geometry().length() ? Optional.of(along) : Optional.empty();
    }

    /**
     * Where the crane really stands when it is at position {@code x} of {@code branch}: the offset from the dock block
     * in world axes, as a continuous vector, so the renderer and the sounds follow the machine round a corner instead
     * of along the dock's own aisle.
     * <p>
     * A branch this warehouse does not have answers the dock's own aisle, which is where a crane with no network at
     * all stands — the pre-M21 answer, and the one every warehouse of one aisle gives anyway.
     */
    public Vec3 railOffset(int branch, double x) {
        BranchLayout line = branchAt(branch).orElseGet(this::firstBranch);
        Direction heading = line.heading();
        BlockPos origin = line.origin();
        return new Vec3(origin.getX() - dock.getX() + heading.getStepX() * x, origin.getY() - dock.getY(),
                origin.getZ() - dock.getZ() + heading.getStepZ() * x);
    }

    /**
     * Where the machine stands {@code partialTicks} of the way from the pose it had last tick to the one it has now:
     * the two offsets interpolated in world space (M21, ADR-033).
     * <p>
     * This is the only frame in which the tick of a <b>hand-over</b> can be interpolated at all. At a corner the crane
     * is renamed onto the next aisle on the block the two share, so {@code x} counts along one line before the rename
     * and along another after it; the two numbers say nothing about each other, and {@link CranePose#lerp} therefore
     * leaves them alone. Their world offsets do line up — the rename moves the machine by nothing — so this walks the
     * rails it really drove: up to the corner in the tick it hands over, away from it in the next.
     */
    public Vec3 railOffset(CranePose previous, CranePose current, double partialTicks) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");
        Vec3 to = railOffset(current.branch(), current.x());
        // NaN and every value at or beyond the tick end: the pose the tick arrived at.
        if (!(partialTicks < 1.0))
            return to;
        double t = Math.max(0.0, partialTicks);
        Vec3 from = railOffset(previous.branch(), previous.x());
        return new Vec3(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t, from.z + (to.z - from.z) * t);
    }

    /**
     * Whether {@code other} names every branch this warehouse and it have in common at the same world blocks — the
     * question the controller asks before it decides whether saved records still mean what they meant.
     * <p>
     * A branch whose origin or heading moved <b>renumbers</b> every position on it, so its records refer to other
     * blocks than they did and have to be remapped. A branch that only became longer or shorter renumbers nothing,
     * because a branch is numbered from its origin outwards, and a branch that disappeared takes its positions out of
     * the rack space, where the membership list removes them normally.
     */
    public boolean namesTheSameBlocks(WarehouseLayout other) {
        Objects.requireNonNull(other, "other");
        if (!dock.equals(other.dock) || dockFacing != other.dockFacing)
            return false;
        int shared = Math.min(branches.size(), other.branches.size());
        for (int i = 0; i < shared; i++) {
            BranchLayout mine = branches.get(i);
            BranchLayout theirs = other.branches.get(i);
            if (!mine.origin().equals(theirs.origin()) || mine.heading() != theirs.heading())
                return false;
        }
        return true;
    }

    /** The address of a rack position, if its branch has a letter. */
    public Optional<StorageAddress> address(RackPosition rack) {
        return branchOf(rack).flatMap(branch -> branch.address(rack));
    }

    /**
     * Full-block bounds of every rack position of the warehouse: the union of its branches' bounds, which for one
     * branch is literally what that branch answers.
     */
    public AABB bounds() {
        AABB bounds = firstBranch().bounds();
        for (int i = 1; i < branches.size(); i++)
            bounds = bounds.minmax(branches.get(i).bounds());
        return bounds;
    }

    /**
     * By value, over the dock, its facing, the shape and the branch mappings — exactly what this answered as a record.
     * The derived {@link #routes() route table} is deliberately not part of it: it is a function of the shape, so two
     * warehouses that describe the same rails are the same warehouse whether or not either has costed them yet.
     * <p>
     * The controller leans on this: every periodic re-link check builds a layout and changes nothing when it equals
     * the one in hand, which is also what keeps the derived table alive.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        return o instanceof WarehouseLayout other && dock.equals(other.dock) && dockFacing == other.dockFacing
                && network.equals(other.network) && branches.equals(other.branches);
    }

    @Override
    public int hashCode() {
        return Objects.hash(dock, dockFacing, network, branches);
    }

    @Override
    public String toString() {
        return "WarehouseLayout[dock=" + dock + ", dockFacing=" + dockFacing + ", network=" + network
                + ", branches=" + branches + "]";
    }
}
