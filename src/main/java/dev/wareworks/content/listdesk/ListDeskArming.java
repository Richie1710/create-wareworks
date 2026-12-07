package dev.wareworks.content.listdesk;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BiPredicate;

import org.jetbrains.annotations.Nullable;

/**
 * The second-click confirmation of a List Desk's Load, Write and Clear buttons (issue #59, spec §5.5 to §5.7). Pure,
 * so JUnit can test it; the screen passes {@code ItemStack::matches} and its own client tick counter.
 * <p>
 * A first click <b>arms</b> one button for {@link ListDeskMenuLayout#ARM_TICKS} ticks, remembering the clipboard slot's
 * stack it was armed for; only a second click on the same button while that stack is still in the slot confirms.
 * Anything else drops the armed state for good: another click ({@link #disarm}), the time running out, or a slot stack
 * that no longer is the one armed for (Review Focus 2: a clipboard swapped between the two clicks is never written or
 * read without its own confirmation).
 *
 * @param <S> the slot stack type
 */
public final class ListDeskArming<S> {
    private final BiPredicate<S, S> same;
    @Nullable
    private ListDeskButton button;
    @Nullable
    private S stack;
    private long armedAt;

    /** @param same whether two slot stacks are the same clipboard ({@code ItemStack::matches} on the client) */
    public ListDeskArming(BiPredicate<S, S> same) {
        this.same = Objects.requireNonNull(same, "same");
    }

    /** Arms {@code button} at {@code tick} for the clipboard slot's {@code slotStack}; a former armed state is gone. */
    public void arm(ListDeskButton button, S slotStack, long tick) {
        this.button = Objects.requireNonNull(button, "button");
        this.stack = slotStack;
        this.armedAt = tick;
    }

    /** Drops the armed state. */
    public void disarm() {
        button = null;
        stack = null;
    }

    /**
     * Whether {@code button} is armed at {@code tick} for {@code slotStack}: the armed button, less than
     * {@link ListDeskMenuLayout#ARM_TICKS} ticks after arming, while the slot holds the stack it was armed for. A
     * stale state is dropped on the way, so it never comes back.
     */
    public boolean isArmed(ListDeskButton button, S slotStack, long tick) {
        return armed(slotStack, tick).filter(armed -> armed == button).isPresent();
    }

    /** The armed button at {@code tick} for {@code slotStack}, dropping a stale state; empty when none is armed. */
    public Optional<ListDeskButton> armed(S slotStack, long tick) {
        if (button == null)
            return Optional.empty();
        long age = tick - armedAt;
        if (age < 0 || age >= ListDeskMenuLayout.ARM_TICKS || !same.test(stack, slotStack)) {
            disarm();
            return Optional.empty();
        }
        return Optional.of(button);
    }
}
