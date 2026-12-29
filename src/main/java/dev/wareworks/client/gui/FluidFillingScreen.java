package dev.wareworks.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.foundation.gui.AllGuiTextures;
import com.simibubi.create.foundation.gui.menu.AbstractSimiContainerScreen;

import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.station.FluidFillingLayout;
import dev.wareworks.content.station.FluidFillingLayout.Box;
import dev.wareworks.content.station.FluidFillingMenu;
import dev.wareworks.content.station.FluidFillingScreenState;
import dev.wareworks.content.station.FluidFillingScreenState.Row;
import dev.wareworks.content.station.FluidFillingStationBlockEntity;
import dev.wareworks.core.terminal.BucketFormat;
import dev.wareworks.core.terminal.TerminalSearch;
import dev.wareworks.network.FluidFillingSelectPayload;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.gui.UIRenderHelper;
import net.createmod.catnip.lang.LangNumberFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The fluid filling station's screen (ADR-095, the owner's mockup).
 * <p>
 * <b>Left</b>: a search field and the grid of every fluid in the warehouse's stock that a crane can carry, each cell
 * the fluid's still texture with what the bays hold ({@link BucketFormat#cellLabel}: millibuckets below one bucket,
 * buckets from one on). A left click selects the fluid for the station, a right click on the selected cell clears the
 * selection; the selected cell is framed gold. A cell none of whose fluid the station may take now (other orders have
 * promised it all) is drawn dim, with a red tooltip line.
 * Nothing here moves fluid or items: a click only asks the server ({@link FluidFillingSelectPayload}).
 * <p>
 * <b>Right</b>: the selected fluid, the input slot for empty containers, the nozzle with the next container under it
 * and the output slot for filled ones. <b>Below</b>: the status line, red while the player has something to fix (no
 * tank crane, not enough fluid in one bay, a full output), and the player inventory.
 * <p>
 * The public readers and hit tests ({@link #cellAt}, {@link #cellArea}, {@link #searchBox()}, {@link #shownFluids()},
 * {@link #statusLine()}) are for the dev harness's {@code ScreenInput}, so it needs no reflection.
 */
public class FluidFillingScreen extends AbstractSimiContainerScreen<FluidFillingMenu> {
    private static final int SEARCH_MAX_LENGTH = 50;
    private static final int ITEM_INSET = 1;
    private static final float COUNT_SCALE = 0.75F;
    private static final int COUNT_SHIFT_Z = 200;

    private static final int COLOR_TITLE = 0xFFFBDC7D;
    private static final int COLOR_TEXT = 0xFFEEEEEE;
    private static final int COLOR_DIM = 0xFFA0A0A0;
    private static final int COLOR_ERROR = 0xFFFF5555;
    private static final int COLOR_INFO = 0xFFFFC94D;
    private static final int COLOR_CELL_HOVER = 0x60FFFFFF;
    private static final int COLOR_CELL_EMPTY = 0x30000000;
    private static final int COLOR_CELL_DIM = 0xA0202020;
    private static final int COLOR_SELECTED = 0xFFFBDC7D;
    private static final int COLOR_FIELD = 0xFF202020;
    private static final int COLOR_FIELD_EDGE = 0xFF8B8B8B;
    private static final int COLOR_SCROLL_TRACK = 0x40000000;
    private static final int COLOR_SCROLL_THUMB = 0xFFA0A0A0;
    private static final int COLOR_NOZZLE_BACK = 0x50000000;
    private static final int COLOR_NOZZLE = 0xFFB08850;
    private static final int COLOR_NOZZLE_EDGE = 0xFF5A4326;

    private FluidFillingLayout layout;
    private EditBox searchBox;
    private int scroll;

    public FluidFillingScreen(FluidFillingMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    protected void init() {
        layout = menu.layout();
        setWindowSize(FluidFillingLayout.WIDTH, layout.height());
        super.init();
        Box field = onScreen(layout.searchField());
        searchBox = new EditBox(font, field.x() + 2, field.y() + 2, field.width() - 4, field.height() - 2,
                WareworksLang.translateDirect(WareworksLang.FLUID_FILLING_SEARCH));
        searchBox.setBordered(false);
        searchBox.setMaxLength(SEARCH_MAX_LENGTH);
        searchBox.setTextColor(COLOR_TEXT);
        searchBox.setHint(WareworksLang.translateDirect(WareworksLang.FLUID_FILLING_SEARCH).copy()
                .withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setResponder(text -> scroll = 0);
        addRenderableWidget(searchBox);
        scroll = 0;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        scroll = FluidFillingLayout.clampScroll(scroll, shownFluids().size());
    }

    // --- readers (dev harness) ------------------------------------------------------------------------------------

    /** The rows the server last sent. */
    public FluidFillingScreenState shownState() {
        return menu.shownState();
    }

    /** The rows the search lets through, in grid order. */
    public List<Row> shownFluids() {
        String query = searchBox == null ? "" : searchBox.getValue();
        List<Row> rows = shownState().rows();
        if (query.isBlank())
            return rows;
        List<Row> matching = new ArrayList<>();
        for (Row row : rows) {
            if (TerminalSearch.matches(fluidName(row.fluid()).getString(), modId(row.fluid()), query))
                matching.add(row);
        }
        return matching;
    }

    /** The station's selected fluid as the client knows it. */
    public Optional<FluidKey> selectedFluid() {
        FluidFillingStationBlockEntity station = menu.station();
        return station == null ? Optional.empty() : station.selectedFluid();
    }

    /** The search field. */
    public EditBox searchBox() {
        return searchBox;
    }

    /** The first grid row shown. */
    public int scroll() {
        return scroll;
    }

    /** What the status line says. */
    public Component statusLine() {
        FluidFillingScreenState state = shownState();
        return WareworksLang.translateDirect(WareworksLang.fluidFillingStatusKey(state.status()),
                selectedFluid().map(FluidKey::hoverName).orElse(Component.empty()),
                LangNumberFormat.format(state.inFlightMb()));
    }

    /** Whether the status line is drawn red. */
    public boolean statusIsProblem() {
        return shownState().status().problem();
    }

    // --- areas (screen space) -------------------------------------------------------------------------------------

    /** The index into {@link #shownFluids()} of the cell at the point, or {@link FluidFillingLayout#NO_CELL}. */
    public int cellAt(double mouseX, double mouseY) {
        return layout.cellAt(mouseX - leftPos, mouseY - topPos, scroll, shownFluids().size());
    }

    /** The screen area of the cell of {@link #shownFluids()} entry {@code index}, if it is shown. */
    public Optional<Rect2i> cellArea(int index) {
        Box box = layout.cellOf(index, scroll, shownFluids().size());
        if (box == null)
            return Optional.empty();
        return Optional.of(new Rect2i(leftPos + box.x(), topPos + box.y(), box.width(), box.height()));
    }

    /** Whether the point lies over the grid or its scroll bar, where the wheel scrolls. */
    public boolean isOverScrollZone(double mouseX, double mouseY) {
        return onScreen(layout.grid()).contains(mouseX, mouseY) || onScreen(layout.scrollBar()).contains(mouseX,
                mouseY);
    }

    // --- input ----------------------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (searchBox != null && searchBox.isMouseOver(mouseX, mouseY) && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            searchBox.setValue("");
            setFocused(searchBox);
            searchBox.setFocused(true);
            return true;
        }
        int cell = cellAt(mouseX, mouseY);
        if (cell != FluidFillingLayout.NO_CELL && menu.getCarried().isEmpty()) {
            FluidKey fluid = shownFluids().get(cell).fluid();
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                send(new FluidFillingSelectPayload(menu.containerId, Optional.of(fluid)));
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && selectedFluid().filter(fluid::equals).isPresent()) {
                send(new FluidFillingSelectPayload(menu.containerId, Optional.empty()));
                return true;
            }
            return true;
        }
        if (searchBox != null && !searchBox.isMouseOver(mouseX, mouseY) && searchBox.isFocused()) {
            searchBox.setFocused(false);
            if (getFocused() == searchBox)
                setFocused(null);
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isOverScrollZone(mouseX, mouseY) && scrollY != 0) {
            scroll = FluidFillingLayout.clampScroll(scroll - (int) Math.signum(scrollY), shownFluids().size());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused() && keyCode != InputConstants.KEY_ESCAPE) {
            // Every other key belongs to the field, so the inventory key does not close the window.
            searchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void send(FluidFillingSelectPayload payload) {
        PacketDistributor.sendToServer(payload);
        playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.6F, 1.2F);
    }

    // --- rendering ------------------------------------------------------------------------------------------------

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTicks, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int w = FluidFillingLayout.WIDTH;
        int h = layout.height();
        UIRenderHelper.drawStretched(graphics, x + 3, y + 3, w - 6, h - 6, 0, AllGuiTextures.VALUE_SETTINGS_OUTER_BG);
        AllGuiTextures.BRASS_FRAME_TL.render(graphics, x, y);
        AllGuiTextures.BRASS_FRAME_TR.render(graphics, x + w - 4, y);
        AllGuiTextures.BRASS_FRAME_BL.render(graphics, x, y + h - 4);
        AllGuiTextures.BRASS_FRAME_BR.render(graphics, x + w - 4, y + h - 4);
        UIRenderHelper.drawStretched(graphics, x, y + 4, 3, h - 8, 0, AllGuiTextures.BRASS_FRAME_LEFT);
        UIRenderHelper.drawStretched(graphics, x + w - 3, y + 4, 3, h - 8, 0, AllGuiTextures.BRASS_FRAME_RIGHT);
        UIRenderHelper.drawCropped(graphics, x + 4, y, w - 8, 3, 0, AllGuiTextures.BRASS_FRAME_TOP);
        UIRenderHelper.drawCropped(graphics, x + 4, y + h - 3, w - 8, 3, 0, AllGuiTextures.BRASS_FRAME_BOTTOM);
        for (Slot slot : menu.slots)
            AllGuiTextures.STOCK_KEEPER_REQUEST_SLOT.render(graphics, x + slot.x - 1, y + slot.y - 1);
        Box titleBox = onScreen(layout.title());
        graphics.drawString(font, fitTo(title, titleBox.width()), titleBox.x(), titleBox.y(), COLOR_TITLE, false);
        Box field = onScreen(layout.searchField());
        graphics.fill(field.x(), field.y(), field.x() + field.width(), field.y() + field.height(), COLOR_FIELD_EDGE);
        graphics.fill(field.x() + 1, field.y() + 1, field.x() + field.width() - 1, field.y() + field.height() - 1,
                COLOR_FIELD);
        renderGrid(graphics, mouseX, mouseY);
        renderScrollBar(graphics);
        renderPanel(graphics);
        renderStatus(graphics);
        graphics.drawString(font, playerInventoryTitle, x + layout.playerSlotsX() - 1, y + layout.playerLabelY(),
                COLOR_DIM, false);
    }

    private void renderGrid(GuiGraphics graphics, int mouseX, int mouseY) {
        List<Row> rows = shownFluids();
        int hovered = cellAt(mouseX, mouseY);
        Optional<FluidKey> selected = selectedFluid();
        for (int row = 0; row < FluidFillingLayout.VISIBLE_ROWS; row++) {
            for (int column = 0; column < FluidFillingLayout.COLUMNS; column++) {
                Box cell = onScreen(layout.cell(row, column));
                int index = (scroll + row) * FluidFillingLayout.COLUMNS + column;
                if (index >= rows.size()) {
                    graphics.fill(cell.x() + 1, cell.y() + 1, cell.x() + cell.width() - 1,
                            cell.y() + cell.height() - 1, COLOR_CELL_EMPTY);
                    continue;
                }
                AllGuiTextures.STOCK_KEEPER_REQUEST_SLOT.render(graphics, cell.x(), cell.y());
                Row fluid = rows.get(index);
                renderFluid(graphics, fluid.fluid(), cell.x() + ITEM_INSET, cell.y() + ITEM_INSET, 16, 16);
                renderCount(graphics, BucketFormat.cellLabel(fluid.storedMb()), cell.x(), cell.y(),
                        fluid.availableMb() > 0 ? COLOR_TEXT : COLOR_DIM);
                if (fluid.availableMb() <= 0)
                    overlay(graphics, cell, COLOR_CELL_DIM);
                if (hovered == index)
                    overlay(graphics, cell, COLOR_CELL_HOVER);
                if (selected.filter(fluid.fluid()::equals).isPresent())
                    outline(graphics, cell, COLOR_SELECTED);
            }
        }
        if (shownState().rows().isEmpty()) {
            Box grid = onScreen(layout.grid());
            List<FormattedCharSequence> lines = font.split(
                    WareworksLang.translateDirect(WareworksLang.FLUID_FILLING_EMPTY_STOCK), grid.width() - 4);
            int top = grid.y() + (grid.height() - lines.size() * font.lineHeight) / 2;
            for (FormattedCharSequence line : lines) {
                graphics.drawString(font, line, grid.x() + (grid.width() - font.width(line)) / 2, top, COLOR_DIM,
                        false);
                top += font.lineHeight;
            }
        }
    }

    private void renderScrollBar(GuiGraphics graphics) {
        Box bar = onScreen(layout.scrollBar());
        graphics.fill(bar.x() + 1, bar.y(), bar.x() + bar.width() - 1, bar.y() + bar.height(), COLOR_SCROLL_TRACK);
        int entries = shownFluids().size();
        int maxScroll = FluidFillingLayout.maxScroll(entries);
        if (maxScroll <= 0)
            return;
        int thumb = Math.max(6, bar.height() * FluidFillingLayout.VISIBLE_ROWS / FluidFillingLayout.gridRows(entries));
        int top = bar.y() + (bar.height() - thumb) * scroll / maxScroll;
        graphics.fill(bar.x() + 1, top, bar.x() + bar.width() - 1, top + thumb, COLOR_SCROLL_THUMB);
    }

    /** The selected fluid's name, and the nozzle with the next container standing under it. */
    private void renderPanel(GuiGraphics graphics) {
        Box line = onScreen(layout.selectedLine());
        Optional<FluidKey> selected = selectedFluid();
        Component text = selected.isPresent()
                ? WareworksLang.translateDirect(WareworksLang.FLUID_FILLING_SELECTED, selected.get().hoverName())
                : WareworksLang.translateDirect(WareworksLang.FLUID_FILLING_NO_SELECTION);
        graphics.drawString(font, fitTo(text, line.width()), line.x(), line.y(),
                selected.isPresent() ? COLOR_TEXT : COLOR_DIM, false);
        Box nozzle = onScreen(layout.nozzle());
        graphics.fill(nozzle.x(), nozzle.y(), nozzle.x() + nozzle.width(), nozzle.y() + nozzle.height(),
                COLOR_NOZZLE_BACK);
        int centre = nozzle.x() + nozzle.width() / 2;
        // The spout: a brass block with a narrow tip.
        graphics.fill(centre - 6, nozzle.y(), centre + 6, nozzle.y() + 6, COLOR_NOZZLE_EDGE);
        graphics.fill(centre - 5, nozzle.y() + 1, centre + 5, nozzle.y() + 5, COLOR_NOZZLE);
        graphics.fill(centre - 2, nozzle.y() + 6, centre + 2, nozzle.y() + 9, COLOR_NOZZLE_EDGE);
        ItemStack next = menu.getSlot(FluidFillingMenu.INPUT_SLOT).getItem();
        int itemTop = nozzle.y() + nozzle.height() - 17;
        if (selected.isPresent() && !next.isEmpty())
            renderFluid(graphics, selected.get(), centre - 1, nozzle.y() + 9, 2, itemTop - nozzle.y() - 7);
        if (!next.isEmpty())
            graphics.renderItem(next.copyWithCount(1), centre - 8, itemTop);
    }

    private void renderStatus(GuiGraphics graphics) {
        Box box = onScreen(layout.reasonLine());
        FluidFillingScreenState.Status status = shownState().status();
        int color = status.problem() ? COLOR_ERROR
                : status == FluidFillingScreenState.Status.ON_ITS_WAY ? COLOR_INFO : COLOR_DIM;
        List<FormattedCharSequence> lines = font.split(statusLine(), box.width());
        int top = box.y();
        for (int i = 0; i < lines.size() && i < 2; i++) {
            graphics.drawString(font, lines.get(i), box.x(), top, color, false);
            top += font.lineHeight;
        }
    }

    /** A fluid's still texture in its tint, as Create draws fluids in its own screens. */
    private void renderFluid(GuiGraphics graphics, FluidKey key, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0 || minecraft == null)
            return;
        FluidStack stack = key.toStack(BucketFormat.BUCKET);
        IClientFluidTypeExtensions fluid = IClientFluidTypeExtensions.of(stack.getFluid());
        ResourceLocation still = fluid.getStillTexture(stack);
        if (still == null)
            return;
        TextureAtlasSprite sprite = minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(still);
        int tint = fluid.getTintColor(stack);
        float alpha = (tint >>> 24 & 0xFF) / 255.0F;
        graphics.blit(x, y, 0, width, height, sprite, (tint >> 16 & 0xFF) / 255.0F, (tint >> 8 & 0xFF) / 255.0F,
                (tint & 0xFF) / 255.0F, alpha <= 0.0F ? 1.0F : alpha);
    }

    /** The amount, small in the cell's lower right corner (as in the terminal's grid). */
    private void renderCount(GuiGraphics graphics, String text, int x, int y, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, COUNT_SHIFT_Z + 1);
        pose.scale(COUNT_SCALE, COUNT_SCALE, 1.0F);
        int right = Math.round((x + FluidFillingLayout.SLOT - 2) / COUNT_SCALE) - font.width(text);
        int bottom = Math.round((y + FluidFillingLayout.SLOT - 2) / COUNT_SCALE) - font.lineHeight;
        graphics.drawString(font, text, right, bottom, color, true);
        pose.popPose();
    }

    private void overlay(GuiGraphics graphics, Box box, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, COUNT_SHIFT_Z + 2);
        graphics.fill(box.x() + 1, box.y() + 1, box.x() + box.width() - 1, box.y() + box.height() - 1, color);
        pose.popPose();
    }

    private void outline(GuiGraphics graphics, Box box, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, COUNT_SHIFT_Z + 2);
        int x0 = box.x();
        int y0 = box.y();
        int x1 = box.x() + box.width();
        int y1 = box.y() + box.height();
        graphics.fill(x0, y0, x1, y0 + 1, color);
        graphics.fill(x0, y1 - 1, x1, y1, color);
        graphics.fill(x0, y0, x0 + 1, y1, color);
        graphics.fill(x1 - 1, y0, x1, y1, color);
        pose.popPose();
    }

    @Override
    protected void renderForeground(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        super.renderForeground(graphics, mouseX, mouseY, partialTicks);
        List<Component> tooltip = tooltipAt(mouseX, mouseY);
        if (tooltip.isEmpty())
            return;
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (Component line : tooltip)
            lines.addAll(font.split(line, FluidFillingLayout.WIDTH - 2 * FluidFillingLayout.MARGIN));
        graphics.renderTooltip(font, lines, mouseX, mouseY);
    }

    /** The tooltip of the fluid cell at the point: name, stored, free for this station, and what a click does. */
    public List<Component> tooltipAt(double mouseX, double mouseY) {
        int cell = cellAt(mouseX, mouseY);
        if (cell == FluidFillingLayout.NO_CELL)
            return List.of();
        Row row = shownFluids().get(cell);
        List<Component> tooltip = new ArrayList<>();
        tooltip.add(fluidName(row.fluid()));
        tooltip.add(WareworksLang.translateDirect(WareworksLang.TERMINAL_FLUID_STORED,
                WarehouseTerminalScreen.fluidAmountText(row.storedMb())).copy().withStyle(ChatFormatting.GRAY));
        tooltip.add(WareworksLang.translateDirect(WareworksLang.TERMINAL_FLUID_AVAILABLE,
                WarehouseTerminalScreen.fluidAmountText(row.availableMb())).copy().withStyle(ChatFormatting.GOLD));
        if (row.availableMb() <= 0)
            tooltip.add(WareworksLang.translateDirect(WareworksLang.FLUID_FILLING_CELL_NONE_FREE).copy()
                    .withStyle(ChatFormatting.RED));
        boolean isSelected = selectedFluid().filter(row.fluid()::equals).isPresent();
        tooltip.add(WareworksLang.translateDirect(isSelected ? WareworksLang.FLUID_FILLING_CELL_SELECTED
                : WareworksLang.FLUID_FILLING_CELL_SELECT).copy()
                .withStyle(ChatFormatting.ITALIC, ChatFormatting.DARK_GRAY));
        return tooltip;
    }

    // --- helpers --------------------------------------------------------------------------------------------------

    private static Component fluidName(FluidKey fluid) {
        return fluid.toStack(BucketFormat.BUCKET).getHoverName();
    }

    private static String modId(FluidKey fluid) {
        ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid.getFluid());
        return id == null ? "" : id.getNamespace();
    }

    private Component fitTo(Component text, int width) {
        if (font.width(text) <= width)
            return text;
        String plain = text.getString();
        String ellipsis = "...";
        return Component.literal(font.plainSubstrByWidth(plain, Math.max(0, width - font.width(ellipsis))) + ellipsis);
    }

    private Box onScreen(Box box) {
        return box.offset(leftPos, topPos);
    }
}
