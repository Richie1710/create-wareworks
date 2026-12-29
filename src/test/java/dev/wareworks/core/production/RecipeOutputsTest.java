package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

class RecipeOutputsTest {
    private static RecipeOutputs.Output fluid(String id, long mb, boolean bucket) {
        return RecipeOutputs.Output.fluid(id, mb, bucket);
    }

    private static RecipeOutputs.Output item(String id, long count) {
        return RecipeOutputs.Output.item(id, count, false);
    }

    private static PatternLay.Refusal refusal(RecipeOutputs.Classified classified) {
        return assertInstanceOf(RecipeOutputs.Refused.class, classified).refusal();
    }

    @Test
    void oneFluidOutputIsAFluidResult() {
        RecipeOutputs.Classified classified = RecipeOutputs.classify(List.of(fluid("create:chocolate", 250, true)));
        assertEquals(new FluidCell("create:chocolate", 250),
                assertInstanceOf(RecipeOutputs.FluidResult.class, classified).result());
    }

    @Test
    void bucketlessFluidIsRefused() {
        assertEquals(PatternLay.Refusal.FLUID_RESULT,
                refusal(RecipeOutputs.classify(List.of(fluid("create:tea", 250, false)))));
    }

    @Test
    void itemAndFluidIsMixed() {
        assertEquals(PatternLay.Refusal.MIXED_RESULT, refusal(RecipeOutputs.classify(
                List.of(item("minecraft:sugar", 1), fluid("create:chocolate", 250, true)))));
    }

    @Test
    void chanceOnlyItemWithFluidIsMixed() {
        assertEquals(PatternLay.Refusal.MIXED_RESULT, refusal(RecipeOutputs.classify(List.of(
                fluid("create:chocolate", 250, true), RecipeOutputs.Output.item("minecraft:sugar", 1, true)))));
    }

    @Test
    void twoFluidsAreMixed() {
        assertEquals(PatternLay.Refusal.MIXED_RESULT, refusal(RecipeOutputs.classify(
                List.of(fluid("create:chocolate", 250, true), fluid("minecraft:water", 250, true)))));
    }

    @Test
    void mixedWinsOverAMissingBucket() {
        assertEquals(PatternLay.Refusal.MIXED_RESULT, refusal(RecipeOutputs.classify(
                List.of(fluid("create:tea", 250, false), item("minecraft:sugar", 1)))));
    }

    @Test
    void overThousandIsTooMuch() {
        assertEquals(PatternLay.Refusal.FLUID_RESULT_TOO_MUCH,
                refusal(RecipeOutputs.classify(List.of(fluid("create:chocolate", 1001, true)))));
    }

    @Test
    void exactlyThousandIsAllowed() {
        assertEquals(new FluidCell("minecraft:lava", 1000), assertInstanceOf(RecipeOutputs.FluidResult.class,
                RecipeOutputs.classify(List.of(fluid("minecraft:lava", 1000, true)))).result());
    }

    @Test
    void itemOnlyIsAnItemResult() {
        assertInstanceOf(RecipeOutputs.ItemResult.class,
                RecipeOutputs.classify(List.of(item("minecraft:iron_ingot", 1))));
        assertInstanceOf(RecipeOutputs.ItemResult.class, RecipeOutputs.classify(List.of(
                item("minecraft:gravel", 1), RecipeOutputs.Output.item("minecraft:flint", 1, true))));
        assertInstanceOf(RecipeOutputs.ItemResult.class, RecipeOutputs.classify(List.of()));
    }

    @Test
    void emptyOutputsAreIgnored() {
        assertInstanceOf(RecipeOutputs.FluidResult.class, RecipeOutputs.classify(
                List.of(item("minecraft:air", 0), fluid("create:chocolate", 250, true), fluid("minecraft:water", 0,
                        true))));
    }

    @Test
    void anOutputNeedsAnId() {
        assertThrows(IllegalArgumentException.class, () -> fluid(" ", 250, true));
        assertThrows(NullPointerException.class, () -> item(null, 1));
    }
}
