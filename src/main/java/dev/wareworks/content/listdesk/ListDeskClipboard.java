package dev.wareworks.content.listdesk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.equipment.clipboard.ClipboardContent;
import com.simibubi.create.content.equipment.clipboard.ClipboardEntry;
import com.simibubi.create.content.equipment.clipboard.ClipboardOverrides.ClipboardType;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.DeskPages;
import net.minecraft.ChatFormatting;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;

/**
 * The List Desk's adapter to Create's clipboard (issue #59, spec §5.5, §5.8), verified against Create 6.0.10.
 * <p>
 * <b>Writing</b> builds the clipboard exactly as the Schematicannon's checklist does
 * ({@code MaterialChecklist#createWrittenClipboard}): 7 entries a page, then an unticked gray {@code ">>>"} line; each
 * entry a <b>new</b> {@link ClipboardEntry} whose icon is the ghost with count 1 and whose {@code itemAmount} is the
 * amount; type {@code WRITTEN}, read-only, opened on page 0. The text is the checklist's, rebuilt (Create's method is
 * private): the translated name with {@code HoverEvent.SHOW_ITEM}, {@code "\n x<n>"} and {@code " | <s>▤ +<r>"}. It
 * is never blank (Create's own screen deletes blank lines when it sends a clipboard back), it shows the amount (else two
 * lists with other amounts would look alike and stack, since {@code ClipboardEntry#equals} ignores {@code itemAmount}),
 * and it carries <b>no</b> {@code ClickEvent}. Everything else on the component stays as it was: the copied values (the
 * content is changed through its {@code set...} methods, never rebuilt) and the item's name.
 * <p>
 * <b>Only Create's Clipboard is written</b> ({@link #isWritable}), because only its screen and packet can edit it later;
 * any other item carrying the component is only read.
 */
public final class ListDeskClipboard {
    /**
     * Whether "stacks" in the clipboard text means the item's own max stack size (true; the owner's decision
     * 2026-12-01, so 16 ender pearls read {@code 1▤ +0} as on the desk) or Create's fixed 64 (false).
     */
    public static final boolean TEXT_STACK_OF_THE_ITEM = true;
    /** The stack the Schematicannon's checklist counts in. */
    private static final int CREATE_STACK = 64;
    /** The page separator, as the checklist writes it between its open lines. */
    private static final String SEPARATOR = ">>>";

    private ListDeskClipboard() {
    }

    /** Whether the desk writes onto {@code stack}: Create's own Clipboard only. */
    public static boolean isWritable(ItemStack stack) {
        return stack != null && !stack.isEmpty() && AllBlocks.CLIPBOARD.isIn(stack);
    }

    /**
     * Whether {@code stack} carries no writing: no clipboard content, no pages, or only entries with blank text and no
     * icon. The copied values (Create's copied settings) do not count as writing.
     */
    public static boolean isBlank(ItemStack stack) {
        if (stack == null || stack.isEmpty())
            return true;
        ClipboardContent content = stack.get(AllDataComponents.CLIPBOARD_CONTENT);
        if (content == null)
            return true;
        for (List<ClipboardEntry> page : content.pages()) {
            for (ClipboardEntry entry : page) {
                if (entry == null)
                    continue;
                if (!entry.icon.isEmpty() || (entry.text != null && !entry.text.getString().isBlank()))
                    return false;
            }
        }
        return true;
    }

    /**
     * A copy of {@code clipboard} carrying {@code lines} in the Schematicannon's format. The stack passed in is not
     * changed; its other components, the name and the copied values included, are kept.
     */
    public static ItemStack written(ItemStack clipboard, List<DeskLine<ItemKey>> lines) {
        Objects.requireNonNull(clipboard, "clipboard");
        Objects.requireNonNull(lines, "lines");
        List<List<ClipboardEntry>> pages = new ArrayList<>();
        for (List<Optional<DeskLine<ItemKey>>> page : DeskPages.layout(lines)) {
            List<ClipboardEntry> entries = new ArrayList<>(page.size());
            for (Optional<DeskLine<ItemKey>> slot : page)
                entries.add(slot.map(ListDeskClipboard::entry).orElseGet(ListDeskClipboard::separator));
            pages.add(entries);
        }
        ItemStack copy = clipboard.copy();
        ClipboardContent content = copy.getOrDefault(AllDataComponents.CLIPBOARD_CONTENT, ClipboardContent.EMPTY)
                .setPages(pages)
                .setType(ClipboardType.WRITTEN)
                .setReadOnly(true)
                .setPreviouslyOpenedPage(0);
        copy.set(AllDataComponents.CLIPBOARD_CONTENT, content);
        return copy;
    }

    /**
     * The text of one entry, as {@code MaterialChecklist#entry(item, amount, true, false)} builds it: the translated
     * name with the item on hover, {@code "\n x<amount>"} in black and {@code " | <stacks>▤ +<rest>"} in gray, where a
     * stack is {@link #textStackSize}. No click event anywhere.
     * <p>
     * The hover shows the <b>bare item</b> (count 1, no components), unlike the checklist: the exact ghost is already
     * the entry's icon, and a second copy of its components in the text would double what a client-chosen ghost may
     * put onto the clipboard.
     */
    public static MutableComponent entryText(ItemKey key, int amount) {
        Objects.requireNonNull(key, "key");
        ItemStack ghost = key.toStack();
        int stack = textStackSize(key);
        int stacks = amount / stack;
        int remainder = amount % stack;
        MutableComponent text = Component.empty();
        text.append(Component.translatable(ghost.getDescriptionId()).setStyle(Style.EMPTY.withHoverEvent(
                new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(
                        new ItemStack(ghost.getItem()))))));
        return text.append(Component.literal("\n x" + amount).withStyle(ChatFormatting.BLACK))
                .append(Component.literal(" | " + stacks + "▤ +" + remainder).withStyle(ChatFormatting.GRAY));
    }

    /**
     * What a "stack" is in the clipboard text: the item's own max stack size if {@link #TEXT_STACK_OF_THE_ITEM}, else
     * Create's 64. At least 1.
     */
    public static int textStackSize(ItemKey key) {
        Objects.requireNonNull(key, "key");
        return TEXT_STACK_OF_THE_ITEM ? Math.max(1, key.getMaxStackSize()) : CREATE_STACK;
    }

    /**
     * What the ghost {@code key} costs a client that reads it: the entry's icon as {@code ClipboardEntry.CODEC} writes
     * it ({@code ItemStack.OPTIONAL_CODEC}), charged as {@link #nbtReadBytes} charges it. The one measure of the
     * desk's byte budget (ADR-091 D9); -1 if it cannot be encoded. Never throws.
     */
    public static int ghostNbtBytes(ItemKey key, RegistryAccess registries) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(registries, "registries");
        try {
            return ItemStack.OPTIONAL_CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE),
                    key.toStack()).result().map(ListDeskClipboard::nbtReadBytes).map(Math::toIntExact).orElse(-1);
        } catch (RuntimeException e) {
            Wareworks.LOGGER.warn("Could not measure a ghost for a list desk", e);
            return -1;
        }
    }

    /**
     * What reading {@code tag} charges against an {@code NbtAccounter}'s quota, the 2 MiB of one
     * {@code FriendlyByteBuf#readNbt}: the tag written as binary NBT and read back with an unlimited accounter. Under
     * NeoForge a string costs 38 bytes and its UTF-8 length (one byte per ASCII character, up to three per character
     * beyond), a compound 50 bytes and per entry 44, its key's UTF-8 length and its value, so data made of many tiny
     * tags costs many times its size on the network. Throws if the tag cannot be written or read.
     */
    public static long nbtReadBytes(Tag tag) {
        Objects.requireNonNull(tag, "tag");
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            NbtIo.writeAnyTag(tag, new DataOutputStream(bytes));
            NbtAccounter accounter = NbtAccounter.unlimitedHeap();
            NbtIo.readAnyTag(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), accounter);
            return accounter.getUsage();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A new entry for {@code line}: its text, the ghost with count 1 as the icon, the amount as the entry's own. */
    private static ClipboardEntry entry(DeskLine<ItemKey> line) {
        return new ClipboardEntry(false, entryText(line.key(), line.amount()))
                .displayItem(line.key().toStack(), line.amount());
    }

    private static ClipboardEntry separator() {
        return new ClipboardEntry(false, Component.literal(SEPARATOR).withStyle(ChatFormatting.DARK_GRAY));
    }
}
