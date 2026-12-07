package dev.wareworks.core.listdesk;

/**
 * The List Desk's fixed numbers (issue #59, spec §5.3 to §5.8). They are deliberately independent of the server
 * config: the desk writes clipboards in the Schematicannon's format, and that format's page size is Create's.
 */
public final class ListDeskLimits {
    /** At most this many entries on one desk (19 clipboard pages), independent of {@code maxTerminalListEntries}. */
    public static final int MAX_ENTRIES = 128;
    /** Entries per clipboard page before the {@code ">>>"} line, as {@code MaterialChecklist} writes them. */
    public static final int ENTRIES_PER_PAGE = 7;
    /** The smallest amount an entry asks for. */
    public static final int MIN_AMOUNT = 1;
    /** The largest amount an entry asks for; the server always clamps to it. */
    public static final int MAX_AMOUNT = 1_000_000;
    /**
     * The largest cost of one ghost (owner's decision 2026-12-07, first 8 KiB), counted as a client's NBT read charges
     * it ({@code ListDeskClipboard#ghostNbtBytes}): a byte per ASCII character, up to three per other character, and
     * far more than its size for data made of many tiny tags. Refuses only items with unusual amounts of data.
     */
    public static final int MAX_GHOST_BYTES = 2 * 1024;
    /**
     * The largest cost of all ghosts of the list together (lowered 2026-12-07, first 256 KiB), counted the same way:
     * 1 KiB per entry on average, so 128 enchanted books (about 620 bytes each) still fit. With the entries' fixed
     * text (Create's format) the heaviest written clipboard stays below a quarter of the 2 MiB quota at which
     * Minecraft drops a connection reading it as one tag (ADR-091 D9, asserted by
     * {@code ListDeskGameTests#listDeskRefusesOversizedGhosts}).
     */
    public static final int MAX_LIST_BYTES = 128 * 1024;
    /** At most this many actions per open menu and tick. */
    public static final int MAX_ACTIONS_PER_TICK = 8;
    /**
     * Game ticks one open menu waits after a load, write or clear before it answers the next one: each of them can
     * change the whole list or the clipboard, and with it what every open screen is sent.
     */
    public static final int HEAVY_ACTION_COOLDOWN_TICKS = 10;
    /** Entries per sync packet to an open window. */
    public static final int SYNC_CHUNK = 32;

    private ListDeskLimits() {
    }

    /** {@code amount} clamped to {@link #MIN_AMOUNT} to {@link #MAX_AMOUNT}. */
    public static int clampAmount(long amount) {
        return (int) Math.max(MIN_AMOUNT, Math.min(MAX_AMOUNT, amount));
    }

    /** How many clipboard pages {@code entries} entries take: 0 for none, else one per started 7. */
    public static int pages(int entries) {
        return entries <= 0 ? 0 : (entries + ENTRIES_PER_PAGE - 1) / ENTRIES_PER_PAGE;
    }
}
