package dev.wareworks.config;

import org.apache.commons.lang3.tuple.Pair;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client configuration of Create: Wareworks: {@code <instance>/config/wareworks-client.toml}. Holds settings that only
 * change what this client draws. Read through the typed getters: they fall back to the default while the config is not
 * loaded and never throw.
 */
public final class WareworksClientConfig {
    /** Default of {@code rendering.showCraneLights}; also the answer while the config is not loaded. */
    public static final boolean DEFAULT_SHOW_CRANE_LIGHTS = true;

    public static final Client CLIENT;
    public static final ModConfigSpec CLIENT_SPEC;

    static {
        Pair<Client, ModConfigSpec> pair = new ModConfigSpec.Builder().configure(Client::new);
        CLIENT = pair.getLeft();
        CLIENT_SPEC = pair.getRight();
    }

    private WareworksClientConfig() {
    }

    /** Registers the client config. Call once from the {@code WareworksClient} constructor. */
    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, CLIENT_SPEC);
    }

    /** Whether the drawn status lamp and beacon glow of stacker cranes are shown. True while the config is not loaded. */
    public static boolean showCraneLights() {
        if (CLIENT_SPEC.isLoaded()) {
            try {
                return CLIENT.showCraneLights.get();
            } catch (IllegalStateException e) {
                // unloaded between the check and the read: fall through to the default
            }
        }
        return DEFAULT_SHOW_CRANE_LIGHTS;
    }

    public static final class Client {
        public final ModConfigSpec.BooleanValue showCraneLights;

        Client(ModConfigSpec.Builder builder) {
            builder.push("rendering");
            showCraneLights = builder
                    .comment("Draw the status lamp and the beacon glow of stacker cranes. Turning this off hides them on "
                            + "this client only; it changes no light level and nothing on the server.")
                    .define("showCraneLights", DEFAULT_SHOW_CRANE_LIGHTS);
            builder.pop();
        }
    }
}
