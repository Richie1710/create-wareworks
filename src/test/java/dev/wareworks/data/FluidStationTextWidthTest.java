package dev.wareworks.data;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Keeps the goggle rows of the fluid intake and the fluid output (issue #77, ADR-094) inside the room a goggle row has, in English, German
 * and Spanish, with the real advance of every glyph of Minecraft 1.21.1's default font ({@link ItemTooltipLengthTest}).
 * A goggle row is never wrapped, so a long one runs off the screen. Rows that name a fluid are measured with the
 * longest fluid name of Create and vanilla, and the "waiting" row with every reason the dispatch can give an intake.
 * Every key under the fluid station prefixes is measured ({@link #everyFluidStationKeyIsMeasured}).
 */
class FluidStationTextWidthTest {
    private static final Path GENERATED_EN_US = Path.of("src/generated/resources/assets/wareworks/lang/en_us.json");
    private static final Path HAND_WRITTEN_DE_DE = Path.of("src/main/resources/assets/wareworks/lang/de_de.json");
    private static final Path HAND_WRITTEN_ES_ES = Path.of("src/main/resources/assets/wareworks/lang/es_es.json");
    private static final String MOD = "wareworks.";
    /** The goggle keys of the fluid stations; a fluid bay's keys ({@code gui.goggles.fluid_bay*}) are not theirs. */
    private static final List<String> PREFIXES = List.of("gui.goggles.fluid_intake", "gui.goggles.fluid_buffer",
            "gui.goggles.fluid_station", "gui.goggles.fluid_output");
    /**
     * A goggle row's room: the scaled width of the 1600x900 window at GUI scale 3 less 24 px, less the 24 px of indent
     * a detail row spends ({@code LangConsistencyTest#GOGGLE_ROW_PIXELS}, {@code #GOGGLE_INDENT_PIXELS}).
     */
    private static final int GOGGLE_ROW = 510 - 24;
    /** The longest fluid name a row may carry: Create's chocolate, in each language. */
    private static final Map<String, String> LONG_FLUID = Map.of("en_us", "Liquid Chocolate", "de_de",
            "Flüssige Schokolade", "es_es", "Chocolate líquido");
    private static final String WIDEST_AMOUNT = "4,000";
    /** The reasons an intake waits for ({@code NoJobReason}): no bay, a keeper maximum, no tank crane. */
    private static final List<String> WAIT_REASONS = List.of("gui.goggles.no_job_reason.warehouse_full",
            "gui.goggles.no_job_reason.at_maximum", "gui.goggles.no_job_reason.no_tank_crane");

    private static final String HEADER = "gui.goggles.fluid_intake";
    private static final String BUFFER = "gui.goggles.fluid_buffer";
    private static final String BUFFER_EMPTY = "gui.goggles.fluid_buffer_empty";
    private static final String NO_BUCKET = "gui.goggles.fluid_intake_no_bucket";
    private static final String WAITING = "gui.goggles.fluid_station_waiting";
    /** An open order waits for the fluid the intake holds (issue #82). */
    private static final String AWAITED = "gui.goggles.fluid_intake_awaited";
    /**
     * The reasons an output waits for: nothing in stock, no tank crane, no room at the output, and (for a reclaim of old
     * fluid) no bay that takes it.
     */
    private static final List<String> OUTPUT_WAIT_REASONS = List.of("gui.goggles.no_job_reason.not_in_stock",
            "gui.goggles.no_job_reason.no_tank_crane", "gui.goggles.no_job_reason.output_full",
            "gui.goggles.no_job_reason.warehouse_full");
    /** The widest pending amount at the default cap: four open requests of a full tank. */
    private static final String WIDEST_PENDING = "16,000";
    private static final String OUTPUT_HEADER = "gui.goggles.fluid_output";
    private static final String OUTPUT_AMOUNT = "gui.goggles.fluid_output_amount";
    private static final String OUTPUT_PENDING = "gui.goggles.fluid_output_pending";
    private static final String OUTPUT_RELEASED = "gui.goggles.fluid_output_released";
    private static final String OUTPUT_NO_FILTER = "gui.goggles.fluid_output_no_filter";
    private static final String OUTPUT_NO_STOCK = "gui.goggles.fluid_output_no_stock";
    private static final String OUTPUT_STOCK = "gui.goggles.fluid_output_stock";
    private static final String OUTPUT_STOCK_EMPTY = "gui.goggles.fluid_output_stock_empty";
    private static final String OUTPUT_RECLAIMING = "gui.goggles.fluid_output_reclaiming";
    private static final String OUTPUT_RECLAIMING_UNFILTERED = "gui.goggles.fluid_output_reclaiming_unfiltered";
    /** The option "From stock, else make it" is on (issue #84, ADR-098). */
    private static final String OUTPUT_MAKES = "gui.goggles.fluid_output_makes";
    /** {@code "Being made: %1$s mB"}: what open orders still make for the output (issue #84). */
    private static final String OUTPUT_MAKING = "gui.goggles.fluid_output_making";
    /** {@code "Cannot be made: %1$s"}, with every reason the output's evaluation can give (issue #84). */
    private static final String OUTPUT_MAKE_REFUSED = "gui.goggles.fluid_output_make_refused";
    private static final List<String> MAKE_REASONS = List.of("package_mode", "paused", "orders_busy", "no_tank_crane",
            "no_fluid_bay", "no_fluid_intake", "no_pattern", "waiting_for_ingredients", "waiting_for_fluid",
            "station_too_small", "no_room", "no_fluid_return").stream().map(r -> "gui.goggles.fluid_output_make_reason." + r).toList();
    /** {@code "Missing: %1$s"}: the keeper's line, under a refusal that names what is missing (issue #84). */
    private static final String MISSING = "gui.keeper.missing_ingredient";

    @Test
    void intakeLinesFitTheGoggles() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        List<String> tooWide = new ArrayList<>();
        int measured = 0;
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            Map<String, String> lang = ItemTooltipLengthTest.strings(language.getValue());
            String fluid = LONG_FLUID.get(language.getKey());
            List<String> rows = new ArrayList<>();
            rows.add(text(lang, HEADER, tooWide, language.getKey()));
            rows.add(String.format(text(lang, BUFFER, tooWide, language.getKey()), fluid, WIDEST_AMOUNT,
                    WIDEST_AMOUNT));
            rows.add(text(lang, BUFFER_EMPTY, tooWide, language.getKey()));
            rows.add(String.format(text(lang, NO_BUCKET, tooWide, language.getKey()), fluid));
            rows.add(text(lang, AWAITED, tooWide, language.getKey()));
            for (String reason : WAIT_REASONS)
                rows.add(String.format(text(lang, WAITING, tooWide, language.getKey()),
                        text(lang, reason, tooWide, language.getKey())));
            for (String row : rows) {
                int width = ItemTooltipLengthTest.width(row, advances);
                measured++;
                if (width > GOGGLE_ROW)
                    tooWide.add(String.format("%s: '%s' is %d px, a goggle row has %d px", language.getKey(), row,
                            width, GOGGLE_ROW));
            }
        }
        assertTrue(measured >= 3 * 8 || !tooWide.isEmpty(), "too few texts were measured");
        if (!tooWide.isEmpty())
            fail("These fluid intake goggle rows do not fit; shorten them:\n  " + String.join("\n  ", tooWide));
    }

    @Test
    void outputLinesFitTheGoggles() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        List<String> tooWide = new ArrayList<>();
        int measured = 0;
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            String code = language.getKey();
            Map<String, String> lang = ItemTooltipLengthTest.strings(language.getValue());
            String fluid = LONG_FLUID.get(code);
            List<String> rows = new ArrayList<>();
            rows.add(text(lang, OUTPUT_HEADER, tooWide, code));
            rows.add(String.format(text(lang, OUTPUT_AMOUNT, tooWide, code), WIDEST_AMOUNT));
            rows.add(String.format(text(lang, OUTPUT_PENDING, tooWide, code), WIDEST_PENDING, WIDEST_PENDING));
            rows.add(String.format(text(lang, OUTPUT_RELEASED, tooWide, code), fluid, WIDEST_AMOUNT, WIDEST_AMOUNT));
            rows.add(text(lang, OUTPUT_NO_FILTER, tooWide, code));
            rows.add(text(lang, OUTPUT_NO_STOCK, tooWide, code));
            rows.add(String.format(text(lang, OUTPUT_STOCK, tooWide, code), fluid, WIDEST_AMOUNT, WIDEST_AMOUNT));
            rows.add(String.format(text(lang, OUTPUT_STOCK_EMPTY, tooWide, code), WIDEST_AMOUNT));
            rows.add(String.format(text(lang, OUTPUT_RECLAIMING, tooWide, code), fluid, fluid));
            rows.add(String.format(text(lang, OUTPUT_RECLAIMING_UNFILTERED, tooWide, code), fluid));
            for (String reason : OUTPUT_WAIT_REASONS)
                rows.add(String.format(text(lang, WAITING, tooWide, code), text(lang, reason, tooWide, code)));
            rows.add(text(lang, OUTPUT_MAKES, tooWide, code));
            rows.add(String.format(text(lang, OUTPUT_MAKING, tooWide, code), WIDEST_PENDING));
            for (String reason : MAKE_REASONS)
                rows.add(String.format(text(lang, OUTPUT_MAKE_REFUSED, tooWide, code),
                        text(lang, reason, tooWide, code)));
            rows.add(String.format(text(lang, MISSING, tooWide, code), fluid));
            for (String row : rows) {
                int width = ItemTooltipLengthTest.width(row, advances);
                measured++;
                if (width > GOGGLE_ROW)
                    tooWide.add(String.format("%s: '%s' is %d px, a goggle row has %d px", code, row, width,
                            GOGGLE_ROW));
            }
        }
        assertTrue(measured >= 3 * 28 || !tooWide.isEmpty(), "too few texts were measured");
        if (!tooWide.isEmpty())
            fail("These fluid output goggle rows do not fit; shorten them:\n  " + String.join("\n  ", tooWide));
    }

    @Test
    void everyFluidStationKeyIsMeasured() throws IOException {
        Set<String> present = new TreeSet<>();
        for (String key : ItemTooltipLengthTest.strings(GENERATED_EN_US).keySet()) {
            for (String prefix : PREFIXES)
                if (key.startsWith(MOD + prefix))
                    present.add(key.substring(MOD.length()));
        }
        Set<String> measured = new TreeSet<>(List.of(HEADER, BUFFER, BUFFER_EMPTY, NO_BUCKET, WAITING, AWAITED, OUTPUT_HEADER,
                OUTPUT_AMOUNT, OUTPUT_PENDING, OUTPUT_RELEASED, OUTPUT_NO_FILTER, OUTPUT_NO_STOCK, OUTPUT_STOCK,
                OUTPUT_STOCK_EMPTY, OUTPUT_RECLAIMING, OUTPUT_RECLAIMING_UNFILTERED, OUTPUT_MAKES, OUTPUT_MAKING,
                OUTPUT_MAKE_REFUSED));
        measured.addAll(MAKE_REASONS);
        assertTrue(!present.isEmpty(), "the generated lang has no fluid station goggle key; run ./gradlew runData");
        assertTrue(measured.containsAll(present), "fluid station goggle keys no width check covers: " + present);
    }

    private static String text(Map<String, String> lang, String key, List<String> problems, String language) {
        String text = lang.get(MOD + key);
        if (text == null) {
            problems.add(language + " " + key + ": missing; run ./gradlew runData");
            return "";
        }
        return text;
    }

    private static Map<String, Path> languages() {
        Map<String, Path> languages = new LinkedHashMap<>();
        languages.put("en_us", GENERATED_EN_US);
        languages.put("de_de", HAND_WRITTEN_DE_DE);
        languages.put("es_es", HAND_WRITTEN_ES_ES);
        return languages;
    }
}
