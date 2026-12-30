package dev.wareworks.data;

import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.wareworks.content.controller.RequestRejection;
import dev.wareworks.content.station.TerminalMenuLayout;

/**
 * Keeps the refusal a click on a fluid gets when its only station is a Recipe Selector station without a fluid return
 * (issue #91, {@link RequestRejection#NO_FLUID_RETURN}) inside the terminal's one status row, in English, German and
 * Spanish, with the real advance of every glyph of the default font ({@link ItemTooltipLengthTest}). The terminal
 * scenario's vocabulary check found the first German wording 5 px too wide.
 */
class SelectorFluidTextWidthTest {
    private static final String MOD = "wareworks.";
    private static final int ROW_WIDTH = TerminalMenuLayout.WIDTH - 2 * TerminalMenuLayout.MARGIN;

    @Test
    void theNoFluidReturnRefusalFitsTheStatusRow() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        List<String> tooWide = new ArrayList<>();
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            String key = RequestRejection.NO_FLUID_RETURN.langKey();
            String text = ItemTooltipLengthTest.strings(language.getValue()).get(MOD + key);
            if (text == null) {
                tooWide.add(language.getKey() + " " + key + ": missing; run ./gradlew runData");
                continue;
            }
            int width = ItemTooltipLengthTest.width(text, advances);
            if (width > ROW_WIDTH)
                tooWide.add(String.format("%s %s: '%s' is %d px, the row is %d px", language.getKey(), key, text,
                        width, ROW_WIDTH));
        }
        if (!tooWide.isEmpty())
            fail("The no fluid return refusal does not fit the terminal's status row; shorten it:\n  "
                    + String.join("\n  ", tooWide));
    }

    private static Map<String, Path> languages() {
        Map<String, Path> languages = new LinkedHashMap<>();
        languages.put("en_us", Path.of("src/generated/resources/assets/wareworks/lang/en_us.json"));
        languages.put("de_de", Path.of("src/main/resources/assets/wareworks/lang/de_de.json"));
        languages.put("es_es", Path.of("src/main/resources/assets/wareworks/lang/es_es.json"));
        return languages;
    }
}
