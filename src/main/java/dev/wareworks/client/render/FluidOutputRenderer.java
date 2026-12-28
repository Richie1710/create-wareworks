package dev.wareworks.client.render;

import java.util.Optional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.foundation.blockEntity.renderer.SmartBlockEntityRenderer;
import com.simibubi.create.infrastructure.config.AllConfigs;

import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.station.FluidAmountValueBox;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Draws a fluid output's value boxes (Create's {@link SmartBlockEntityRenderer}: the filter bucket) and, under them, the
 * <b>name of the filter fluid</b> on every face that has the boxes (the follow-up to issue #77, ADR-094 amendment).
 * <p>
 * The owner could not tell a chocolate bucket from the dark top panel. The name is the game's own fluid name
 * ({@link FluidKey#hoverName()}, the fluid type's description), so every language the game has reads it in its own
 * words without a key of ours. It is drawn light with a dark 8x outline at full brightness, the way a glowing sign draws
 * its text, so it reads on the copper casing, on the dark panel and in the dark. Where it goes and how large it is comes
 * from {@link FluidOutputLabelLayout}: the band under the bucket, since the bucket sits right under the number and
 * leaves no readable room between them. Nothing is drawn without a filter.
 * <p>
 * Like {@link WarehouseInterfaceRenderer} the view distance is Create's {@code filterItemRenderDistance}, the distance
 * the bucket itself is cut off at, and the label checks the exact distance before it looks anything up.
 */
public class FluidOutputRenderer extends SmartBlockEntityRenderer<FluidOutputBlockEntity> {
    /** Never cull closer than this, whatever a client configured. */
    private static final int MIN_VIEW_DISTANCE = 1;
    /** Light andesite white, the colour Create draws its own value box numbers in. */
    private static final int TEXT_COLOR = 0xFFEDEDED;
    /** Near black outline. */
    private static final int OUTLINE_COLOR = 0xFF141414;
    private static final String ELLIPSIS = "...";

    /** The filter slot's placement, kept for this renderer alone so the block entity's own box is never turned. */
    private final FluidAmountValueBox slot = FluidAmountValueBox.filter();
    /** The last name laid out; a frame of the same fluid in the same language reuses it. Render thread only. */
    private Label cached;

    private record Label(FluidKey fluid, String language, String text, FormattedCharSequence sequence, int width,
                         float scale) {
    }

    public FluidOutputRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    /** The distance {@code FilteringBehaviour#getRenderDistance()} itself enforces, rounded up to whole blocks. */
    @Override
    public int getViewDistance() {
        return Math.max(MIN_VIEW_DISTANCE, Mth.ceil(AllConfigs.client().filterItemRenderDistance.getF()));
    }

    @Override
    protected void renderSafe(FluidOutputBlockEntity be, float partialTicks, PoseStack ms, MultiBufferSource buffer,
                              int light, int overlay) {
        super.renderSafe(be, partialTicks, ms, buffer, light, overlay);
        renderLabel(be, ms, buffer);
    }

    private void renderLabel(FluidOutputBlockEntity be, PoseStack ms, MultiBufferSource buffer) {
        Level level = be.getLevel();
        if (level == null || beyondFilterItemDistance(be, level))
            return;
        Optional<FluidKey> fluid = be.filterFluid();
        if (fluid.isEmpty())
            return;
        Font font = Minecraft.getInstance().font;
        Label label = label(fluid.get(), font);
        BlockPos pos = be.getBlockPos();
        BlockState state = be.getBlockState();
        float fontScale = -slot.getFontScale();
        float units = FluidOutputLabelLayout.UNITS_PER_PIXEL;
        for (Direction face : Direction.values()) {
            if (!FluidAmountValueBox.isPlayerFace(state, face))
                continue;
            slot.fromSide(face);
            if (!slot.shouldRender(level, pos, state))
                continue;
            ms.pushPose();
            slot.transform(level, pos, state, ms);
            // Create's convention (see WarehouseInterfaceRenderer): the negative font scale turns the box frame into
            // the font's frame (x right, y down, z towards the viewer).
            ms.scale(fontScale, fontScale, fontScale);
            ms.translate(0.0F,
                    -(FluidOutputLabelLayout.centerYPx() - FluidAmountValueBox.FILTER_Y_PIXELS) * units,
                    FluidOutputLabelLayout.DEPTH_PX * units);
            ms.scale(label.scale(), label.scale(), label.scale());
            ms.translate(-label.width() / 2.0F, -FluidOutputLabelLayout.GLYPH_HEIGHT_UNITS / 2.0F, 0.0F);
            font.drawInBatch8xOutline(label.sequence(), 0.0F, 0.0F, TEXT_COLOR, OUTLINE_COLOR, ms.last().pose(), buffer,
                    LightTexture.FULL_BRIGHT);
            ms.popPose();
            be.recordDrawnLabel(face, label.text());
        }
    }

    /** The laid-out name of {@code fluid} in the current language, rebuilt only when either changes. */
    private Label label(FluidKey fluid, Font font) {
        String language = Minecraft.getInstance().getLanguageManager().getSelected();
        Label last = cached;
        if (last != null && last.fluid().equals(fluid) && last.language().equals(language))
            return last;
        String text = fluid.hoverName().getString();
        int width = font.width(text);
        if (FluidOutputLabelLayout.needsCut(width)) {
            int room = FluidOutputLabelLayout.maxTextUnits() - font.width(ELLIPSIS);
            text = font.plainSubstrByWidth(text, Math.max(0, room)).stripTrailing() + ELLIPSIS;
            width = font.width(text);
        }
        FormattedCharSequence sequence = FormattedCharSequence.forward(text, Style.EMPTY);
        Label label = new Label(fluid, language, text, sequence, width, FluidOutputLabelLayout.scale(width));
        cached = label;
        return label;
    }

    /** Whether the camera is farther than Create's filter item distance; Ponder's virtual block entities are kept. */
    private static boolean beyondFilterItemDistance(FluidOutputBlockEntity be, Level level) {
        if (be.isVirtual())
            return false;
        Entity camera = Minecraft.getInstance().cameraEntity;
        float max = AllConfigs.client().filterItemRenderDistance.getF();
        BlockPos pos = be.getBlockPos();
        return camera != null && level == camera.level()
                && camera.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > max * max;
    }
}
