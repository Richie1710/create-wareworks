package dev.wareworks.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.wareworks.util.WareworksLang;

/**
 * Review fix (issue #82, Task 6): an order that makes a fluid counts millibuckets, so the terminal's order rows, its
 * tooltip, the step panel and the station screen must not read a 1000 mB lava order as "Lava Bucket x1,000".
 */
class OrderAmountTextTest {
    private static final Path GENERATED_EN_US = Path.of("src/generated/resources/assets/wareworks/lang/en_us.json");
    /** One {@code "key": "value"} line of the generated file; the keys read here hold no escaped quotes. */
    private static final Pattern ENTRY = Pattern.compile("^\\s*\"([^\"]+)\":\\s*\"([^\"]*)\",?$", Pattern.MULTILINE);

    @Test
    void aFluidOrderReadsInBucketsOrMillibuckets() {
        assertEquals("1 B", OrderAmountText.amount(true, 1_000, amount -> "x" + amount));
        assertEquals("250 mB", OrderAmountText.amount(true, 250, amount -> "x" + amount));
        assertEquals("1,000", OrderAmountText.amount(false, 1_000, amount -> "1,000"),
                "an item order keeps the item count");
    }

    @Test
    void aFluidOrderHasKeysWithoutTheItemCountsX() throws IOException {
        Map<String, String> lang = new HashMap<>();
        Matcher entry = ENTRY.matcher(Files.readString(GENERATED_EN_US, StandardCharsets.UTF_8));
        while (entry.find())
            lang.put(entry.group(1), entry.group(2));
        assertEquals("%1$s %2$s", lang.get(WareworksLang.key(OrderAmountText.countKey(true))));
        assertEquals("%1$s x%2$s", lang.get(WareworksLang.key(OrderAmountText.countKey(false))));
        for (boolean lost : new boolean[] {false, true}) {
            String fluid = lang.get(WareworksLang.key(OrderAmountText.orderKey(true, lost)));
            assertFalse(fluid.contains("x%2$s"), fluid);
            assertEquals(lang.get(WareworksLang.key(OrderAmountText.orderKey(false, lost))),
                    fluid.replace("%1$s %2$s", "%1$s x%2$s"), "the same line apart from the x");
        }
        assertEquals("Chain for %1$s %2$s", lang.get(WareworksLang.key(OrderAmountText.planTitleKey(true))));
        assertEquals("Chain for %1$s x%2$s", lang.get(WareworksLang.key(OrderAmountText.planTitleKey(false))));
    }
}
