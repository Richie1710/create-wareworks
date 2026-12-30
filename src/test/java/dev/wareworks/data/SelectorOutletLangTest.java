package dev.wareworks.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.wareworks.content.selector.RecipeSelectorStatus;
import dev.wareworks.content.selector.SelectorRole;
import dev.wareworks.core.production.SelectorWait;
import dev.wareworks.util.WareworksLang;

/**
 * Every selector wait and every Recipe Selector status has its text in English, German and Spanish, with the same
 * placeholders (issue #88, ADR-101, spec R8): a constant appended without its line would show a raw key in the terminal
 * or the goggles. Also pins that the output faults are appended, never inserted, since both enums travel by name and
 * are saved by name.
 */
class SelectorOutletLangTest {
    private static final Path EN_US = Path.of("src/generated/resources/assets/wareworks/lang/en_us.json");
    private static final Path DE_DE = Path.of("src/main/resources/assets/wareworks/lang/de_de.json");
    private static final Path ES_ES = Path.of("src/main/resources/assets/wareworks/lang/es_es.json");

    private static final List<String> OUTLET_KEYS = List.of(WareworksLang.SELECTOR_SNEAK_TO_PLACE_OUTLET,
            WareworksLang.SELECTOR_REFUSED_OUTLET_NOT_FILTERING, WareworksLang.SELECTOR_REFUSED_OUTLET_NO_MACHINE,
            WareworksLang.SELECTOR_REFUSED_OUTLET_LIMIT, WareworksLang.SELECTOR_REFUSED_ENDER_OUTLET,
            WareworksLang.SELECTOR_REFUSED_OUTLET_BLOCKS_SPOUT, WareworksLang.SELECTOR_REFUSED_OUTLET_FEEDS_MACHINE,
            WareworksLang.SELECTOR_PLACED_OUTLET, WareworksLang.SELECTOR_GOGGLES_OUTLET_ROLE,
            WareworksLang.SELECTOR_GOGGLES_OUTLET_CLOSED, WareworksLang.SELECTOR_GOGGLES_OUTLET_COUNT,
            WareworksLang.SELECTOR_REFUSED_OUTLET_TAKEN);

    @Test
    void everySelectorWaitHasATerminalOrderLine() throws IOException {
        for (SelectorWait wait : SelectorWait.values()) {
            if (wait == SelectorWait.NONE)
                continue;
            assertInAllThree("wareworks.gui.terminal.order.selector." + wait.name().toLowerCase(Locale.ROOT));
        }
    }

    @Test
    void everyRecipeSelectorStatusHasAGogglesLine() throws IOException {
        for (RecipeSelectorStatus status : RecipeSelectorStatus.values())
            assertInAllThree("wareworks." + status.langKey());
    }

    /**
     * An output selector faces a funnel or a pipe: its goggle line never uses a text that names "the machine", and
     * every key it uses has its text. A machine selector keeps every status' own key.
     */
    @Test
    void anOutputSelectorNeverSpeaksOfTheMachine() throws IOException {
        Map<String, String> english = LangConsistencyTest.readFlatJson(EN_US);
        assertEquals(SelectorRole.OUTLET_STATUS_NOT_LOADED,
                SelectorRole.OUTLET.statusKey(RecipeSelectorStatus.MACHINE_NOT_LOADED));
        assertEquals(SelectorRole.OUTLET_STATUS_FILTER_ITEM,
                SelectorRole.OUTLET.statusKey(RecipeSelectorStatus.FILTER_ITEM));
        assertEquals(SelectorRole.OUTLET_STATUS_CONTESTED,
                SelectorRole.OUTLET.statusKey(RecipeSelectorStatus.CONTESTED));
        // What an output selector can show: the shared link statuses and its own (RecipeSelectorBlockEntity).
        Set<RecipeSelectorStatus> shownByAnOutput = EnumSet.of(RecipeSelectorStatus.IDLE, RecipeSelectorStatus.SET,
                RecipeSelectorStatus.SET_BACK, RecipeSelectorStatus.NO_LINK, RecipeSelectorStatus.STATION_MISSING,
                RecipeSelectorStatus.STATION_NOT_LOADED, RecipeSelectorStatus.STATION_SWITCHED_OFF,
                RecipeSelectorStatus.MACHINE_NOT_LOADED, RecipeSelectorStatus.FILTER_ITEM,
                RecipeSelectorStatus.CONTESTED, RecipeSelectorStatus.WAITS_FOR_MACHINE_SELECTOR,
                RecipeSelectorStatus.NO_OUTLET, RecipeSelectorStatus.BLOCKS_SPOUT);
        for (RecipeSelectorStatus status : RecipeSelectorStatus.values()) {
            assertEquals(status.langKey(), SelectorRole.MACHINE.statusKey(status), status.name());
            String key = "wareworks." + SelectorRole.OUTLET.statusKey(status);
            assertInAllThree(key);
            if (shownByAnOutput.contains(status) && status != RecipeSelectorStatus.WAITS_FOR_MACHINE_SELECTOR)
                assertTrue(!english.get(key).toLowerCase(Locale.ROOT).contains("machine"),
                        "an output selector's " + status + " names a machine: " + english.get(key));
        }
        String taken = english.get(WareworksLang.key(WareworksLang.SELECTOR_REFUSED_OUTLET_TAKEN));
        assertTrue(!taken.toLowerCase(Locale.ROOT).contains("machine"), taken);
    }

    @Test
    void outletKeysExist() throws IOException {
        for (String key : OUTLET_KEYS)
            assertInAllThree(WareworksLang.key(key));
    }

    @Test
    void outletFaultsAreAppended() {
        SelectorWait[] all = SelectorWait.values();
        assertEquals(SelectorWait.FLUID_NO_BUCKET.ordinal() + 1, SelectorWait.OUTLET_NOT_LOADED.ordinal());
        assertEquals(SelectorWait.OUTLET_BLOCKS_SPOUT, all[all.length - 1]);
        Set<SelectorWait> outlet = EnumSet.of(SelectorWait.OUTLET_NOT_LOADED, SelectorWait.OUTLET_MISSING,
                SelectorWait.OUTLET_FILTER_ITEM, SelectorWait.OUTLET_CONTESTED, SelectorWait.OUTLET_BLOCKS_SPOUT);
        for (SelectorWait wait : all) {
            assertEquals(outlet.contains(wait), wait.isOutletFault(), wait.name());
            if (outlet.contains(wait))
                assertTrue(!wait.queues(), wait.name() + " must not queue");
        }
        RecipeSelectorStatus[] statuses = RecipeSelectorStatus.values();
        assertEquals(RecipeSelectorStatus.FAILED.ordinal() + 1,
                RecipeSelectorStatus.WAITS_FOR_MACHINE_SELECTOR.ordinal());
        assertEquals(RecipeSelectorStatus.BLOCKS_SPOUT, statuses[statuses.length - 1]);
    }

    private static void assertInAllThree(String key) throws IOException {
        Map<String, String> english = LangConsistencyTest.readFlatJson(EN_US);
        String en = english.get(key);
        assertNotNull(en, "en_us lacks " + key);
        for (Path path : List.of(DE_DE, ES_ES)) {
            String other = LangConsistencyTest.readFlatJson(path).get(key);
            assertNotNull(other, path.getFileName() + " lacks " + key);
            assertEquals(LangConsistencyTest.placeholders(en), LangConsistencyTest.placeholders(other),
                    path.getFileName() + " placeholders of " + key);
        }
    }
}
