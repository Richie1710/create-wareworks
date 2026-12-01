package dev.wareworks.client.gui;

import com.simibubi.create.foundation.gui.AllGuiTextures;
import com.simibubi.create.foundation.gui.menu.AbstractSimiContainerScreen;

import dev.wareworks.content.listdesk.ListDeskMenu;
import dev.wareworks.content.listdesk.ListDeskMenuLayout;
import net.createmod.catnip.gui.UIRenderHelper;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * The List Desk's screen (issue #59, spec §5.2). For now the window, its frame and its slots, so the menu type can name
 * it; the grid, the detail and status lines and the buttons follow.
 */
public class ListDeskScreen extends AbstractSimiContainerScreen<ListDeskMenu> {
    private static final int TITLE_Y = 4;
    private static final int COLOR_TEXT = 0xFFFBDC7D;

    private ListDeskMenuLayout layout;

    public ListDeskScreen(ListDeskMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    protected void init() {
        layout = menu.layout();
        setWindowSize(ListDeskMenuLayout.WIDTH, layout.height());
        super.init();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTicks, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int w = ListDeskMenuLayout.WIDTH;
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
        graphics.drawString(font, title, x + ListDeskMenuLayout.MARGIN, y + TITLE_Y, COLOR_TEXT, false);
        graphics.drawString(font, playerInventoryTitle, x + layout.playerSlotsX(), y + layout.playerLabelY(),
                COLOR_TEXT, false);
    }
}
