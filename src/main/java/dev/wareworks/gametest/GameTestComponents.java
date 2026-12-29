package dev.wareworks.gametest;

import java.util.function.Supplier;

import dev.wareworks.Wareworks;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.fluids.capability.templates.FluidHandlerItemStack;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The data component types the GameTests need and no release has (ADR-064, issue #27): a component that hashes the
 * way Quark's seed pouch does, and one that holds NeoForge's {@link SimpleFluidContent}, the stock component a mod's
 * tank item stores its fluid in.
 * <p>
 * <b>Dev runs only.</b> {@code Wareworks} calls {@link #register} from a method of its own, and only while
 * {@code FMLLoader#isProduction} is false and this class is present, so it is resolved in this project's dev runs
 * alone (the pattern of ADR-014); the release jar does not contain it at all ({@code build.gradle} leaves out
 * {@code dev/wareworks/gametest}), and another project's dev run that loads the release jar finds no class. Every dev
 * run registers both types — client, server, GameTest server, data and the visual runs — so {@code /test run} works in
 * {@code runClient} and {@code runServer} as well. The types are synced: a dev client joins a release server, but a
 * release client cannot join a dev server.
 * <p>
 * <b>The test tank item</b> (ADR-095 D5 amendment): no item in vanilla, Create or this mod is a tank that takes partial
 * amounts and holds more than one crane tank, like the jetpacks and portable tanks of other mods. So in the same dev
 * runs, and only there, the vanilla {@link Items#NAUTILUS_SHELL} (used by no other test or scenario) answers
 * {@code Capabilities.FluidHandler.ITEM} with NeoForge's {@link FluidHandlerItemStack} over {@link #FLUID_CONTENT}:
 * {@value #TEST_TANK_MB} mB of any one fluid, any partial amount, filled and drained only as a single item. The
 * fluid filling station's GameTests fill it over several trips ({@link #testTank()}).
 * <p>
 * <b>Two crooked test tanks</b> stand for modded handlers that answer a fill but do not store exactly what they answer
 * (rounding, converting): the {@link Items#HEART_OF_THE_SEA} ({@link #roundingTank()}) stores only whole buckets of a
 * fill, and the {@link Items#ECHO_SHARD} ({@link #lossyTank()}) stores one millibucket less of any fill that does not
 * fill it to the brim. Both answer the full amount, have {@value #TEST_TANK_MB} mB and are used by no other test or
 * scenario. The filling station must never owe anything a pour into them could not take exactly.
 */
public final class GameTestComponents {
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Wareworks.ID);

    /** A value with Quark 4.1's {@code equals} and identity {@code hashCode} ({@link IdentityHashedStack}). */
    public static final Supplier<DataComponentType<IdentityHashedStack>> IDENTITY_HASHED_STACK =
            COMPONENTS.registerComponentType("identity_hashed_stack", builder -> builder
                    .persistent(IdentityHashedStack.CODEC).networkSynchronized(IdentityHashedStack.STREAM_CODEC));

    /**
     * A fluid held by an item, as a modded tank's item holds it: NeoForge's {@link SimpleFluidContent}, whose own
     * {@code hashCode} hashes its stack with {@code FluidStack#hashFluidAndComponents}.
     */
    public static final Supplier<DataComponentType<SimpleFluidContent>> FLUID_CONTENT =
            COMPONENTS.registerComponentType("fluid_content", builder -> builder
                    .persistent(SimpleFluidContent.CODEC).networkSynchronized(SimpleFluidContent.STREAM_CODEC));

    /** Millibuckets the test tank item holds. */
    public static final int TEST_TANK_MB = 16000;

    private GameTestComponents() {
    }

    /**
     * Adds the register and the test tank's capability to the mod bus. Called once, by {@code Wareworks}, outside
     * production only.
     */
    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        modEventBus.addListener(GameTestComponents::registerCapabilities);
    }

    /** One empty test tank item: a nautilus shell holding up to {@value #TEST_TANK_MB} mB in dev runs. */
    public static ItemStack testTank() {
        return new ItemStack(Items.NAUTILUS_SHELL);
    }

    /** One empty rounding test tank: a heart of the sea that stores only whole buckets of every fill. */
    public static ItemStack roundingTank() {
        return new ItemStack(Items.HEART_OF_THE_SEA);
    }

    /** One empty lossy test tank: an echo shard that loses 1 mB of every fill short of full. */
    public static ItemStack lossyTank() {
        return new ItemStack(Items.ECHO_SHARD);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.FluidHandler.ITEM,
                (stack, context) -> new FluidHandlerItemStack(FLUID_CONTENT, stack, TEST_TANK_MB),
                Items.NAUTILUS_SHELL);
        event.registerItem(Capabilities.FluidHandler.ITEM,
                (stack, context) -> new CrookedTank(stack, false), Items.HEART_OF_THE_SEA);
        event.registerItem(Capabilities.FluidHandler.ITEM,
                (stack, context) -> new CrookedTank(stack, true), Items.ECHO_SHARD);
    }

    /**
     * A test tank that answers every fill in full but stores something else: whole buckets only ({@code lossy}
     * false), or 1 mB less unless the fill reaches the brim ({@code lossy} true).
     */
    private static final class CrookedTank extends FluidHandlerItemStack {
        private final boolean lossy;

        CrookedTank(ItemStack container, boolean lossy) {
            super(FLUID_CONTENT, container, TEST_TANK_MB);
            this.lossy = lossy;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            int answered = super.fill(resource, FluidAction.SIMULATE);
            if (answered <= 0 || action.simulate())
                return answered;
            int room = TEST_TANK_MB - getFluid().getAmount();
            int stored = lossy ? (answered >= room ? answered : answered - 1) : answered / 1000 * 1000;
            if (stored > 0)
                super.fill(resource.copyWithAmount(stored), FluidAction.EXECUTE);
            return answered;
        }
    }
}
