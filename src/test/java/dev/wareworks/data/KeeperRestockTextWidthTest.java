package dev.wareworks.data;

import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Keeps the Stock Keeper's restocking lines about fluid restock (issue #83: {@code RestockOutcome.WAITING_FOR_FLUID},
 * {@code NO_TANK_CRANE}, {@code STATION_TOO_SMALL}, {@code NO_FLUID_BAY}, {@code NO_FLUID_INTAKE}) each on
 * one tooltip line at the 320 x 240 floor of the GUI, in English, German and Spanish, with the real advance of every
 * glyph of Minecraft 1.21.1's default font ({@link ItemTooltipLengthTest}).
 */
class KeeperRestockTextWidthTest {
    private static final List<Path> LANGUAGES = List.of(
            Path.of("src/generated/resources/assets/wareworks/lang/en_us.json"),
            Path.of("src/main/resources/assets/wareworks/lang/de_de.json"),
            Path.of("src/main/resources/assets/wareworks/lang/es_es.json"));
    private static final List<String> KEYS = List.of(
            "wareworks.gui.keeper.restock.waiting_for_fluid",
            "wareworks.gui.keeper.restock.no_tank_crane",
            "wareworks.gui.keeper.restock.station_too_small",
            "wareworks.gui.keeper.restock.no_fluid_bay",
            "wareworks.gui.keeper.restock.no_fluid_intake");
    /** What a tooltip line may take at the floor. */
    private static final int TOOLTIP_ROOM = 300;

    @Test
    void everyFluidRestockLineFitsATooltipLine() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        List<String> wrong = new ArrayList<>();
        for (Path language : LANGUAGES) {
            Map<String, String> strings = ItemTooltipLengthTest.strings(language);
            for (String key : KEYS) {
                String text = strings.get(key);
                if (text == null) {
                    wrong.add(language.getFileName() + ": no text for " + key);
                    continue;
                }
                int width = ItemTooltipLengthTest.width(text, advances);
                if (width > TOOLTIP_ROOM)
                    wrong.add(String.format("%s: '%s' is %d px, the room is %d px", language.getFileName(), text,
                            width, TOOLTIP_ROOM));
            }
        }
        if (!wrong.isEmpty())
            fail(String.join("\n", wrong));
    }

    /**
     * The fluid minimum's tooltip line must not say that nothing makes fluid: since issue #82 a pattern can make a
     * fluid on order, and the minimum is only shown because the keeper does not restock a fluid (issue #83).
     */
    @Test
    void theFluidMinimumLineDoesNotSayNothingMakesFluid() throws IOException {
        String key = "wareworks.gui.keeper.fluid_minimum_shown";
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        List<String> stale = List.of("nothing makes", "nichts stellt", "nada fabrica");
        List<String> wrong = new ArrayList<>();
        for (Path language : LANGUAGES) {
            String text = ItemTooltipLengthTest.strings(language).get(key);
            if (text == null) {
                wrong.add(language.getFileName() + ": no text for " + key);
                continue;
            }
            for (String claim : stale)
                if (text.contains(claim))
                    wrong.add(language.getFileName() + ": '" + text + "' still says '" + claim + "'");
            int width = ItemTooltipLengthTest.width(text, advances);
            if (width > TOOLTIP_ROOM)
                wrong.add(String.format("%s: '%s' is %d px, the room is %d px", language.getFileName(), text, width,
                        TOOLTIP_ROOM));
        }
        if (!wrong.isEmpty())
            fail(String.join("\n", wrong));
    }
}
