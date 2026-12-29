package dev.wareworks.core.production;

import java.util.List;
import java.util.Objects;

/**
 * What a recipe viewer's recipe makes, as a production pattern can say it (issue #82, ADR-096): one item, one fluid, or
 * nothing a pattern can hold. The recipe viewer's side turns its slot views into plain {@link Output}s and asks here, so
 * every rule is pure and tested without a game.
 * <p>
 * <b>The rules.</b> A recipe without a fluid output makes an item, chosen as before by the caller. A recipe with exactly
 * one fluid output and no item output makes that fluid: refused {@link PatternLay.Refusal#FLUID_RESULT} when the fluid
 * has no bucket (no Fluid Intake takes it back, ADR-094 D9) and {@link PatternLay.Refusal#FLUID_RESULT_TOO_MUCH} above
 * {@value FluidCell#MAX_MB} mB per run. An item output beside a fluid output, or a second fluid output, is
 * {@link PatternLay.Refusal#MIXED_RESULT}: a pattern makes one thing. An item output that comes only by chance counts as
 * an item output, since the pattern could not account for it. An output with no amount is no output.
 */
public final class RecipeOutputs {
    /**
     * One output of a recipe.
     *
     * @param fluid      whether it is a fluid; else an item
     * @param id         its registry id; never blank
     * @param amount     items, or millibuckets for a fluid; 0 or less is no output
     * @param hasBucket  for a fluid: whether it has a bucket that holds exactly it, so a Fluid Intake takes it; ignored
     *                   for an item
     * @param chanceOnly whether the output comes only by chance (a by-product)
     */
    public record Output(boolean fluid, String id, long amount, boolean hasBucket, boolean chanceOnly) {
        public Output {
            Objects.requireNonNull(id, "id");
            if (id.isBlank())
                throw new IllegalArgumentException("an output needs an id");
        }

        /** An item output. */
        public static Output item(String id, long count, boolean chanceOnly) {
            return new Output(false, id, count, false, chanceOnly);
        }

        /** A fluid output, which is always certain. */
        public static Output fluid(String id, long millibuckets, boolean hasBucket) {
            return new Output(true, id, millibuckets, hasBucket, false);
        }
    }

    /** What a pattern for a recipe makes, or why there is none. */
    public sealed interface Classified permits ItemResult, FluidResult, Refused {
    }

    /** The recipe makes items only: the caller picks the item as before. */
    public record ItemResult() implements Classified {
    }

    /**
     * The recipe makes one fluid and nothing else.
     *
     * @param result the fluid and the millibuckets one run makes
     */
    public record FluidResult(FluidCell result) implements Classified {
        public FluidResult {
            Objects.requireNonNull(result, "result");
        }
    }

    /**
     * The recipe makes something no pattern can say.
     *
     * @param refusal why
     */
    public record Refused(PatternLay.Refusal refusal) implements Classified {
        public Refused {
            Objects.requireNonNull(refusal, "refusal");
        }
    }

    private RecipeOutputs() {
    }

    /** Classifies a recipe by its outputs; see the class description. */
    public static Classified classify(List<Output> outputs) {
        Objects.requireNonNull(outputs, "outputs");
        Output fluid = null;
        int fluids = 0;
        int items = 0;
        for (Output output : outputs) {
            if (output.amount() <= 0)
                continue;
            if (output.fluid()) {
                fluids++;
                fluid = output;
            } else {
                items++;
            }
        }
        if (fluids == 0)
            return new ItemResult();
        if (fluids > 1 || items > 0)
            return new Refused(PatternLay.Refusal.MIXED_RESULT);
        if (!fluid.hasBucket() || fluid.id().length() > FluidCell.MAX_ID_LENGTH)
            return new Refused(PatternLay.Refusal.FLUID_RESULT);
        if (fluid.amount() > FluidCell.MAX_MB)
            return new Refused(PatternLay.Refusal.FLUID_RESULT_TOO_MUCH);
        return new FluidResult(new FluidCell(fluid.id(), (int) fluid.amount()));
    }
}
