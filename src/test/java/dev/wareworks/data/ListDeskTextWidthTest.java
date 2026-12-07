package dev.wareworks.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

import dev.wareworks.content.listdesk.ListDeskButton;
import dev.wareworks.content.listdesk.ListDeskMenuLayout;
import dev.wareworks.content.listdesk.ListDeskStatus;
import dev.wareworks.core.listdesk.ListDeskLimits;

/**
 * Keeps every text of the List Desk's window (issue #59) inside the room it is drawn in, in English, German and
 * Spanish, with the real advance of every glyph of Minecraft 1.21.1's default font ({@link ItemTooltipLengthTest}).
 * <p>
 * The texts live in four places: the <b>buttons</b> (label and the red confirm label, inside the button less its
 * border), the <b>status line</b> (each sentence on one line, with the widest numbers it can carry), the <b>detail
 * line</b> (the amount field's hint inside the field, the stacks after it) and the <b>tooltips</b> of the cells and the
 * clipboard slot, which the screen wraps at the window's inner width: every word has to fit that width and no tooltip
 * sentence may take more than {@value #MAX_TOOLTIP_LINES} lines. Every key under {@code gui.list_desk.} has to be
 * measured here ({@link #everyListDeskKeyIsMeasured}).
 */
class ListDeskTextWidthTest {
    private static final Path GENERATED_EN_US = Path.of("src/generated/resources/assets/wareworks/lang/en_us.json");
    private static final Path HAND_WRITTEN_DE_DE = Path.of("src/main/resources/assets/wareworks/lang/de_de.json");
    private static final Path HAND_WRITTEN_ES_ES = Path.of("src/main/resources/assets/wareworks/lang/es_es.json");
    private static final String PREFIX = "wareworks.";
    private static final String GUI = "gui.list_desk.";

    /** A button's label keeps two pixels from each side of the button. */
    private static final int BUTTON_PADDING = 4;
    /** Lines one tooltip sentence may take once the screen wraps it. */
    private static final int MAX_TOOLTIP_LINES = 2;

    private static final String WIDEST_ENTRIES = String.valueOf(ListDeskLimits.MAX_ENTRIES);
    private static final String WIDEST_PAGES = String.valueOf(ListDeskLimits.pages(ListDeskLimits.MAX_ENTRIES));
    private static final String WIDEST_LEFT_OUT = "999";
    /**
     * The widest "stacks + rest" pairs the screen draws, grouped like {@code LangNumberFormat} ("," and "." are equally
     * wide): the stack is the item's own stack size ({@code ListDeskClipboard#textStackSize}), so an unstackable item
     * at 1,000,000 reads "1,000,000 stacks + 0"; a stack of 64 at 999,999 reads "15,624 stacks + 63", of 16
     * "62,499 stacks + 15".
     */
    private static final List<String[]> WIDEST_STACK_PAIRS = List.of(new String[] { "1,000,000", "0" },
            new String[] { "15,624", "63" }, new String[] { "62,499", "15" });
    private static final String WIDEST_AMOUNT = "1,000,000";
    private static final String TITLE = "block.wareworks.list_desk";

    private static final String HINT = GUI + "hint";
    private static final String AMOUNT = GUI + "amount";
    private static final String STACKS = GUI + "stacks";
    private static final String CELL_AMOUNT = GUI + "cell_amount";
    private static final List<String> TOOLTIPS_PLAIN = List.of(GUI + "add_cell", GUI + "cell_exact",
            GUI + "cell_hint", GUI + "slot");
    /** Status sentences whose numbers are counts of lines, filled with the widest each can carry. */
    private static final List<String> COUNTERS = List.of(GUI + "message.skipped_done", GUI + "message.cut_off",
            GUI + "message.too_large");

    @Test
    void buttonLabelsFitTheirButtons() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        ListDeskMenuLayout layout = new ListDeskMenuLayout();
        List<String> tooWide = new ArrayList<>();
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            Map<String, String> lang = ItemTooltipLengthTest.strings(language.getValue());
            for (ListDeskButton button : ListDeskButton.values()) {
                int room = layout.button(button).width() - BUTTON_PADDING;
                for (String key : buttonKeys(button))
                    check(tooWide, language.getKey(), key,
                            ItemTooltipLengthTest.width(text(lang, language.getKey(), key), advances), room);
            }
        }
        if (!tooWide.isEmpty())
            fail("These List Desk button labels do not fit their buttons:\n  " + String.join("\n  ", tooWide));
    }

    @Test
    void statusSentencesFitTheStatusLine() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        int room = new ListDeskMenuLayout().statusLine().width();
        assertTrue(room >= 200, "the status line lost its room: " + room);
        List<String> tooWide = new ArrayList<>();
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            String name = language.getKey();
            Map<String, String> lang = ItemTooltipLengthTest.strings(language.getValue());
            for (String key : statusKeys())
                check(tooWide, name, key, ItemTooltipLengthTest.width(widest(text(lang, name, key), key), advances),
                        room);
        }
        if (!tooWide.isEmpty())
            fail("These List Desk status sentences do not fit the status line; shorten them:\n  "
                    + String.join("\n  ", tooWide));
    }

    @Test
    void detailTextsFit() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        ListDeskMenuLayout layout = new ListDeskMenuLayout();
        int besideField = layout.detailLine().width() - layout.amountField().width();
        List<String> tooWide = new ArrayList<>();
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            String name = language.getKey();
            Map<String, String> lang = ItemTooltipLengthTest.strings(language.getValue());
            int amount = ItemTooltipLengthTest.width(text(lang, name, AMOUNT), advances);
            check(tooWide, name, AMOUNT, amount, besideField);
            // The word is the field's hint while the field is empty, drawn inside it.
            check(tooWide, name, AMOUNT, amount, layout.amountField().width() - BUTTON_PADDING);
            for (String[] pair : WIDEST_STACK_PAIRS) {
                int stacks = ItemTooltipLengthTest.width(text(lang, name, STACKS).replace("%1$s", pair[0])
                        .replace("%2$s", pair[1]), advances);
                check(tooWide, name, STACKS, stacks, besideField);
                check(tooWide, name, STACKS, stacks, layout.detailStacks().width());
            }
        }
        if (!tooWide.isEmpty())
            fail("These List Desk detail texts do not fit their line:\n  " + String.join("\n  ", tooWide));
    }

    @Test
    void tooltipLinesFitTheWindow() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        int room = ListDeskMenuLayout.TOOLTIP_WIDTH;
        assertEquals(ListDeskMenuLayout.WIDTH - 2 * ListDeskMenuLayout.MARGIN, room);
        List<String> tooWide = new ArrayList<>();
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            String name = language.getKey();
            Map<String, String> lang = ItemTooltipLengthTest.strings(language.getValue());
            List<String> keys = new ArrayList<>(TOOLTIPS_PLAIN);
            keys.add(CELL_AMOUNT);
            for (String key : keys) {
                String sentence = text(lang, name, key).replace("%1$s", WIDEST_AMOUNT).replace("%2$s", "1,000,000")
                        .replace("%3$s", "63");
                List<Integer> lines = wrappedWidths(sentence, room, advances);
                for (int width : lines)
                    check(tooWide, name, key, width, room);
                if (lines.size() > MAX_TOOLTIP_LINES)
                    tooWide.add(String.format("%s %s: %d lines, at most %d", name, key, lines.size(),
                            MAX_TOOLTIP_LINES));
            }
        }
        if (!tooWide.isEmpty())
            fail("These List Desk tooltip lines do not fit the window:\n  " + String.join("\n  ", tooWide));
    }

    /** The window's title is the block's name, drawn at the top of the side column; it is never renamed to fit. */
    @Test
    void theTitleFitsTheSideColumn() throws IOException {
        Map<Character, Integer> advances = ItemTooltipLengthTest.advances();
        int room = new ListDeskMenuLayout().title().width();
        List<String> tooWide = new ArrayList<>();
        for (Map.Entry<String, Path> language : languages().entrySet()) {
            Map<String, String> lang = ItemTooltipLengthTest.strings(language.getValue());
            String title = lang.get(TITLE);
            if (title == null)
                fail("no " + language.getKey() + " name for the List Desk; run ./gradlew runData");
            check(tooWide, language.getKey(), TITLE, ItemTooltipLengthTest.width(title, advances), room);
        }
        if (!tooWide.isEmpty())
            fail("The List Desk's title does not fit the side column:\n  " + String.join("\n  ", tooWide));
    }

    /** Every List Desk key of the generated lang is measured above: a new one has to be added here first. */
    @Test
    void everyListDeskKeyIsMeasured() throws IOException {
        Set<String> own = new TreeSet<>();
        for (String key : ItemTooltipLengthTest.strings(GENERATED_EN_US).keySet())
            if (key.startsWith(PREFIX + GUI))
                own.add(key.substring(PREFIX.length()));
        assertTrue(!own.isEmpty(), "no List Desk keys found; run ./gradlew runData");
        Set<String> measured = new TreeSet<>();
        for (ListDeskButton button : ListDeskButton.values())
            measured.addAll(buttonKeys(button));
        measured.addAll(statusKeys());
        measured.add(AMOUNT);
        measured.add(STACKS);
        measured.add(CELL_AMOUNT);
        measured.addAll(TOOLTIPS_PLAIN);
        assertEquals(own, measured, "every List Desk text must be measured by the tests above");
    }

    private static List<String> buttonKeys(ListDeskButton button) {
        String name = button.name().toLowerCase(java.util.Locale.ROOT);
        return List.of(GUI + name, GUI + name + "_confirm");
    }

    /** The hint and every status message (the three counter sentences are messages too). */
    private static List<String> statusKeys() {
        List<String> keys = new ArrayList<>();
        keys.add(HINT);
        for (ListDeskStatus.Kind kind : ListDeskStatus.Kind.values())
            if (kind != ListDeskStatus.Kind.NONE)
                keys.add(kind.langKey());
        keys.addAll(COUNTERS);
        return keys;
    }

    /** A status sentence with the widest numbers it can carry. */
    private static String widest(String sentence, String key) {
        if (COUNTERS.contains(key))
            return sentence.replace("%1$s", WIDEST_LEFT_OUT);
        return sentence.replace("%1$s", WIDEST_ENTRIES).replace("%2$s", WIDEST_PAGES);
    }

    /** The widths of the lines {@code sentence} wraps into at {@code room} pixels, breaking at spaces. */
    private static List<Integer> wrappedWidths(String sentence, int room, Map<Character, Integer> advances) {
        List<Integer> lines = new ArrayList<>();
        int space = ItemTooltipLengthTest.width(" ", advances);
        int line = -1;
        for (String word : sentence.split(" ")) {
            int width = ItemTooltipLengthTest.width(word, advances);
            if (line < 0) {
                line = width;
            } else if (line + space + width <= room) {
                line += space + width;
            } else {
                lines.add(line);
                line = width;
            }
        }
        if (line >= 0)
            lines.add(line);
        return lines;
    }

    private static void check(List<String> tooWide, String language, String key, int width, int room) {
        if (width > room)
            tooWide.add(String.format("%s %s: %d px, the room is %d px", language, key, width, room));
    }

    private static String text(Map<String, String> lang, String language, String key) {
        String text = lang.get(PREFIX + key);
        if (text == null)
            fail("no " + language + " text for " + key + "; run ./gradlew runData");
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
