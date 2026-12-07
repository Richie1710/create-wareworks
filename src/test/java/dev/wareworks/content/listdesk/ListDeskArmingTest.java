package dev.wareworks.content.listdesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/** The second-click confirmation of Load, Write and Clear (issue #59, spec §5.5 to §5.7, Review Focus 2). */
class ListDeskArmingTest {
    private final ListDeskArming<String> arming = new ListDeskArming<>(String::equals);

    @Test
    void anArmedButtonStaysArmedForItsTicksOnly() {
        arming.arm(ListDeskButton.WRITE, "clipboard", 0);
        assertTrue(arming.isArmed(ListDeskButton.WRITE, "clipboard", 0));
        assertTrue(arming.isArmed(ListDeskButton.WRITE, "clipboard", 59));
        assertFalse(arming.isArmed(ListDeskButton.WRITE, "clipboard", 60));
        assertEquals(60, ListDeskMenuLayout.ARM_TICKS);
    }

    @Test
    void anotherButtonIsNeverArmed() {
        arming.arm(ListDeskButton.WRITE, "clipboard", 0);
        assertFalse(arming.isArmed(ListDeskButton.LOAD, "clipboard", 1));
        assertFalse(arming.isArmed(ListDeskButton.CLEAR, "clipboard", 1));
        assertEquals(Optional.of(ListDeskButton.WRITE), arming.armed("clipboard", 1));
    }

    @Test
    void aSwappedClipboardDisarmsForGood() {
        arming.arm(ListDeskButton.WRITE, "clipboard A", 0);
        assertFalse(arming.isArmed(ListDeskButton.WRITE, "clipboard B", 1));
        assertFalse(arming.isArmed(ListDeskButton.WRITE, "clipboard A", 2), "the swap dropped the armed state");
        assertEquals(Optional.empty(), arming.armed("clipboard A", 3));
    }

    @Test
    void disarmDropsIt() {
        arming.arm(ListDeskButton.CLEAR, "", 0);
        arming.disarm();
        assertFalse(arming.isArmed(ListDeskButton.CLEAR, "", 1));
        assertEquals(Optional.empty(), arming.armed("", 1));
    }

    @Test
    void armedDropsAStaleState() {
        arming.arm(ListDeskButton.LOAD, "clipboard", 10);
        assertEquals(Optional.empty(), arming.armed("clipboard", 70));
        assertFalse(arming.isArmed(ListDeskButton.LOAD, "clipboard", 11), "a stale state does not come back");
    }
}
