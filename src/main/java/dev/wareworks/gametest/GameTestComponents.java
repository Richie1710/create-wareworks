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

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.FluidHandler.ITEM,
                (stack, context) -> new FluidHandlerItemStack(FLUID_CONTENT, stack, TEST_TANK_MB),
                Items.NAUTILUS_SHELL);
    }
}
