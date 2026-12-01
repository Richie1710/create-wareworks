package dev.wareworks.content.listdesk;

import java.util.Locale;
import java.util.Objects;

/**
 * What the last action of one List Desk screen came to (issue #59, spec §5.5 to §5.8): the status line of that screen.
 * The server keeps it on the acting player's menu only and sends it with that menu's pushes, so a player never sees
 * another player's message.
 *
 * @param kind        what happened
 * @param count       {@link Kind#WRITTEN}: entries written (the screen shows the pages); {@link Kind#LOADED} and
 *                    {@link Kind#LOADED_PARTLY}: lines taken; else 0
 * @param skippedDone a load: entries with an icon that asked for nothing
 * @param cutOff      a load: distinct items left out past 128 entries
 * @param tooLarge    a load: distinct items left out for their size
 */
public record ListDeskStatus(Kind kind, int count, int skippedDone, int cutOff, int tooLarge) {
    /** No message: the screen shows its hint. */
    public static final ListDeskStatus NONE = new ListDeskStatus(Kind.NONE, 0, 0, 0, 0);

    /** The kinds of message; the lang key is derived from the name ({@link #langKey()}). */
    public enum Kind {
        NONE,
        WRITTEN,
        LOADED,
        LOADED_PARTLY,
        NOTHING_TO_LOAD,
        CLEARED,
        NOT_BLANK,
        DESK_NOT_EMPTY,
        NO_CLIPBOARD,
        NOT_CREATE_CLIPBOARD,
        LIST_EMPTY,
        ALREADY_LISTED,
        FULL,
        GHOST_TOO_LARGE,
        LIST_TOO_LARGE;

        /** {@code "gui.list_desk.message.<name>"}, without the mod's prefix. */
        public String langKey() {
            return "gui.list_desk.message." + name().toLowerCase(Locale.ROOT);
        }
    }

    public ListDeskStatus {
        Objects.requireNonNull(kind, "kind");
        count = Math.max(0, count);
        skippedDone = Math.max(0, skippedDone);
        cutOff = Math.max(0, cutOff);
        tooLarge = Math.max(0, tooLarge);
    }

    /** A message without numbers. */
    public static ListDeskStatus of(Kind kind) {
        return kind == Kind.NONE ? NONE : new ListDeskStatus(kind, 0, 0, 0, 0);
    }

    /** The lang key of this status's kind. */
    public String langKey() {
        return kind.langKey();
    }
}
