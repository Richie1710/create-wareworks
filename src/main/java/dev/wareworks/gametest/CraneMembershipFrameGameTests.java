package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CraneMembership;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * {@link CraneMembership#sameFrame}: which membership changes rename the frame a client crane's synced pose is measured
 * in (issue #76, fix C). The number and the crane count name no position, so a client crane keeps its own smooth pose
 * across them; any other change makes the client adopt the synced crane as it stands. A GameTest rather than a JUnit
 * test because the JUnit source set has no Minecraft ({@code BlockPos}, {@code Direction}) on its classpath; the test
 * needs no world.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneMembershipFrameGameTests {
    private static final BlockPos CONTROLLER = new BlockPos(10, 64, 10);
    private static final BlockPos ANCHOR = new BlockPos(0, 64, 0);

    private CraneMembershipFrameGameTests() {
    }

    private static CraneMembership member(BlockPos controller, BlockPos anchor, Direction facing, int branch, int x,
                                          int number, int count) {
        return new CraneMembership(controller, anchor, facing, branch, x, number, count);
    }

    private static void check(GameTestHelper helper, boolean expected, CraneMembership a, CraneMembership b,
                              String what) {
        if (CraneMembership.sameFrame(a, b) != expected)
            helper.fail("sameFrame should be " + expected + " for " + what + ": " + a + " / " + b);
    }

    @GameTest(template = EMPTY_7X5X7)
    public static void cranemembershipcountandnumberarenoframe(GameTestHelper helper) {
        CraneMembership m = member(CONTROLLER, ANCHOR, Direction.EAST, 1, 3, 2, 2);
        check(helper, true, m, m.withCraneCount(3), "the warehouse grew a crane");
        check(helper, true, m, member(CONTROLLER, ANCHOR, Direction.EAST, 1, 3, 3, 3), "renumbered, same frame");
        helper.succeed();
    }

    @GameTest(template = EMPTY_7X5X7)
    public static void cranemembershipanchorsiteandcontrollerareframe(GameTestHelper helper) {
        CraneMembership m = member(CONTROLLER, ANCHOR, Direction.EAST, 1, 3, 2, 2);
        check(helper, false, m, member(CONTROLLER, ANCHOR.east(), Direction.EAST, 1, 3, 2, 2), "anchor");
        check(helper, false, m, member(CONTROLLER, ANCHOR, Direction.WEST, 1, 3, 2, 2), "anchor facing");
        check(helper, false, m, member(CONTROLLER, ANCHOR, Direction.EAST, 2, 3, 2, 2), "site branch");
        check(helper, false, m, member(CONTROLLER, ANCHOR, Direction.EAST, 1, 4, 2, 2), "site x");
        check(helper, false, m, member(CONTROLLER.north(), ANCHOR, Direction.EAST, 1, 3, 2, 2), "controller");
        check(helper, true, null, null, "no membership on either side");
        check(helper, false, m, null, "membership lost");
        check(helper, false, null, m, "membership gained");
        check(helper, false, CraneMembership.primary(CONTROLLER, ANCHOR, Direction.EAST, 2),
                member(CONTROLLER, ANCHOR, Direction.EAST, 0, 0, 2, 2), "primary against a member at the same anchor");
        helper.succeed();
    }
}
