package dev.wareworks.content.listdesk;

import dev.wareworks.core.listdesk.ListDeskLimits;

/**
 * What the amount field of a List Desk's detail line takes and sends (issue #59, spec §5.4, Review Focus 5). Pure, so
 * JUnit can test it. The field takes digits only, at most {@link ListDeskMenuLayout#AMOUNT_DIGITS}; what it sends is
 * clamped to 1 to 1,000,000 like the server does, and an empty or broken text restores the amount shown.
 */
public final class ListDeskAmountInput {
    private ListDeskAmountInput() {
    }

    /**
     * Whether the field takes {@code typed}: a digit, and the text it makes ({@code typed} in place of the whole text
     * when {@code allSelected}, else appended) has at most {@link ListDeskMenuLayout#AMOUNT_DIGITS} characters.
     */
    public static boolean accepts(String current, char typed, boolean allSelected) {
        return accepts(current, typed, allSelected && current != null ? current.length() : 0);
    }

    /**
     * Whether the field takes {@code typed} while {@code selectedLength} characters of {@code current} are selected: a
     * digit, and the text it makes ({@code typed} in place of the selection) has at most
     * {@link ListDeskMenuLayout#AMOUNT_DIGITS} characters.
     */
    public static boolean accepts(String current, char typed, int selectedLength) {
        if (typed < '0' || typed > '9')
            return false;
        int length = current == null ? 0 : current.length();
        int replaced = Math.max(0, Math.min(selectedLength, length));
        return length - replaced + 1 <= ListDeskMenuLayout.AMOUNT_DIGITS;
    }

    /** Whether {@code text} is a whole value the field may hold: digits only, at most the field's length. */
    public static boolean isValid(String text) {
        return text != null && text.length() <= ListDeskMenuLayout.AMOUNT_DIGITS && allDigits(text);
    }

    /**
     * The amount the field sends for {@code text}: {@code shown} for an empty text or one that is not all digits,
     * else the number clamped to {@link ListDeskLimits#MIN_AMOUNT} to {@link ListDeskLimits#MAX_AMOUNT}.
     */
    public static int submit(String text, int shown) {
        if (text == null || text.isEmpty() || !allDigits(text))
            return shown;
        long value;
        try {
            value = Long.parseLong(text);
        } catch (NumberFormatException tooLong) {
            value = Long.MAX_VALUE;
        }
        return ListDeskLimits.clampAmount(value);
    }

    private static boolean allDigits(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9')
                return false;
        }
        return true;
    }
}
