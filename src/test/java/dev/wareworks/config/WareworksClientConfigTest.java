package dev.wareworks.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WareworksClientConfigTest {
    /**
     * JUnit has no NeoForge on its classpath, so {@code WareworksClientConfig#showCraneLights()} itself cannot be loaded
     * here. It returns this constant while the spec is not loaded; the constant is inlined and loads nothing.
     */
    @Test
    void showCraneLightsDefaultsToTrueWithoutALoadedSpec() {
        assertTrue(WareworksClientConfig.DEFAULT_SHOW_CRANE_LIGHTS);
    }
}
