package dev.wareworks.client.render;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.foundation.blockEntity.renderer.SmartBlockEntityRenderer;

import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.station.FluidFillingStationBlockEntity;
import dev.wareworks.content.station.FluidFillingStationBlockEntity.FillRecord;
import net.createmod.catnip.platform.NeoForgeCatnipServices;
import net.minecraft.Util;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Draws the fluid filling station's container on its grate and the fluid stream into it (ADR-095 R8).
 * <p>
 * The station has no ticker and no tank. Each real pour sends one {@link FillRecord}; {@link FillAnimation} turns it
 * into a frame from the client's game time alone: for each filled container a cycle with the empty one under a stream
 * from the nozzle, then the filled one, and afterwards the input slot's next container (or nothing). The stream is a
 * column of the fluid's still texture from the nozzle tip's lower face down into the container, swelling to one pixel
 * and back like a Spout's ({@code SpoutRenderer}).
 * <p>
 * Everything is placed in the north frame the block model is authored in (aisle at z 0, player at z 16) and turned onto
 * the station's facing as the generated blockstate turns the model. The container stands in the open chamber behind
 * the body the crane's arm stops in, facing the player like an item in a frame, at the size the crane draws what it
 * carries; it is lit by the brighter of the station and the block in front of the chamber. The anchors below are held
 * against the model by {@code FillAnimationTest#theContainerAndTheStreamStayInsideTheChamber}.
 * <p>
 * One instance per renderer, used on the render thread only.
 */
public class FluidFillingStationRenderer extends SmartBlockEntityRenderer<FluidFillingStationBlockEntity> {
    /** The lower face of the model's {@code nozzle_tip}, where the stream starts. */
    public static final float NOZZLE_TIP_Y_PX = 10.0F;
    /** The top of the model's {@code grate}, where the container stands. */
    public static final float GRATE_TOP_Y_PX = 2.0F;
    /** Across the chamber: under the nozzle, the block's centre. */
    public static final float STREAM_X_PX = CraneModelLayout.BLOCK_CENTER_PX;
    /** Depth of the container's and the stream's centre: under the nozzle tip. */
    public static final float CONTAINER_Z_PX = 12.5F;
    /** How far the stream reaches below the container's top, so it pours into the container rather than onto it. */
    public static final float STREAM_DIP_PX = 1.0F;

    /** A stream narrower than this is not drawn at all: the first and last instants of a cycle. */
    private static final float MIN_STREAM_WIDTH_PX = 0.02F;
    /** Display stacks kept before the cache starts over, as {@code FluidBayRenderer} caps its own. */
    private static final int MAX_DISPLAY_STACKS = 64;
    /** Seed for the item model lookup, so the container does not flicker between model variants. */
    private static final int ITEM_SEED = 0;
    private static final float HALF_TURN_DEGREES = 180.0F;
    /** Both ends of a stream are drawn: its foot is seen from above, through the open chamber. */
    private static final boolean RENDER_BOTTOM = true;
    /** A stream falls from the nozzle whatever the fluid; a gas is not turned upside down. */
    private static final boolean INVERT_GASSES = false;

    private final ItemRenderer itemRenderer;
    /** Reads the light of the open chamber's front; shared with the bays. */
    private final BayItemRenderer bayItem;
    /** One-millibucket stacks per fluid, built once, so a frame allocates no fluid stack. */
    private final Map<FluidKey, FluidStack> displayStacks = new HashMap<>();

    public FluidFillingStationRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
        itemRenderer = context.getItemRenderer();
        bayItem = new BayItemRenderer(itemRenderer);
    }

    @Override
    protected void renderSafe(FluidFillingStationBlockEntity station, float partialTicks, PoseStack ms,
                              MultiBufferSource buffer, int light, int overlay) {
        super.renderSafe(station, partialTicks, ms, buffer, light, overlay);
        Level level = station.getLevel();
        if (level == null)
            return;
        FillRecord fill = station.lastFill();
        FillAnimation.Frame<ItemStack> frame = FillAnimation.frame(fill.startGameTime(), fill.count(),
                fill.emptyItem(), fill.filledItem(), station.shownInput(), level.getGameTime(), partialTicks);
        ItemStack shown = frame.shown() == null ? ItemStack.EMPTY : frame.shown();
        boolean streamed = false;
        if (!shown.isEmpty()) {
            Direction facing = station.facing();
            int frontLight = bayItem.openFrontLight(level, station.getBlockPos(), facing, light);
            float topPx = drawContainer(shown, level, facing, ms, buffer, frontLight);
            if (frame.streaming())
                streamed = drawStream(fill.fluid(), frame.streamProgress(), topPx, facing, ms, buffer, frontLight);
        }
        // Recorded for the visual harness, which checks that the stream was really drawn.
        station.recordDrawn(shown, streamed, Util.getNanos());
    }

    /**
     * Draws {@code shown} standing on the grate under the nozzle, facing the player.
     *
     * @return the container's top in model pixels, where the stream ends
     */
    private float drawContainer(ItemStack shown, Level level, Direction facing, PoseStack ms,
                                MultiBufferSource buffer, int frontLight) {
        BakedModel model = itemRenderer.getModel(shown, level, null, ITEM_SEED);
        boolean blockModel = model.isGui3d();
        // Half of what the item model covers in its fixed display transform (see BayItemRenderer#draw).
        float halfHeight = (blockModel ? CraneModelLayout.BLOCK_ITEM_SIZE_PX : CraneModelLayout.PIXELS_PER_BLOCK)
                * CraneModelLayout.ITEM_SCALE / 2.0F;

        ms.pushPose();
        BayItemRenderer.turnOnto(ms, facing);
        ms.translate(pixels(STREAM_X_PX) - 0.5F, pixels(GRATE_TOP_Y_PX + halfHeight), pixels(CONTAINER_Z_PX) - 0.5F);
        // The half turn of an item frame on a south face: the chamber opens to +z, where the player stands.
        ms.mulPose(Axis.YP.rotationDegrees(HALF_TURN_DEGREES));
        ms.scale(CraneModelLayout.ITEM_SCALE, CraneModelLayout.ITEM_SCALE, CraneModelLayout.ITEM_SCALE);
        itemRenderer.render(shown, ItemDisplayContext.FIXED, false, ms, buffer, frontLight, OverlayTexture.NO_OVERLAY,
                model);
        ms.popPose();
        return GRATE_TOP_Y_PX + 2.0F * halfHeight;
    }

    /**
     * Draws the stream from the nozzle tip down into a container whose top is at {@code containerTopPx}.
     *
     * @return whether a stream was drawn
     */
    private boolean drawStream(Optional<FluidKey> fluid, float progress, float containerTopPx, Direction facing,
                               PoseStack ms, MultiBufferSource buffer, int frontLight) {
        if (fluid.isEmpty())
            return false;
        float width = FillAnimation.streamWidthPx(progress);
        if (width < MIN_STREAM_WIDTH_PX)
            return false;
        FluidStack display = displayStack(fluid.get());
        if (display.isEmpty())
            return false;
        float half = width / 2.0F;
        float bottom = Math.max(GRATE_TOP_Y_PX, containerTopPx - STREAM_DIP_PX);

        ms.pushPose();
        BayItemRenderer.turnOnto(ms, facing);
        ms.translate(-0.5F, 0.0F, -0.5F);
        NeoForgeCatnipServices.FLUID_RENDERER.renderFluidBox(display,
                pixels(STREAM_X_PX - half), pixels(bottom), pixels(CONTAINER_Z_PX - half),
                pixels(STREAM_X_PX + half), pixels(NOZZLE_TIP_Y_PX), pixels(CONTAINER_Z_PX + half),
                buffer, ms, frontLight, RENDER_BOTTOM, INVERT_GASSES);
        ms.popPose();
        return true;
    }

    /** The cached one-millibucket stack of {@code key}. */
    private FluidStack displayStack(FluidKey key) {
        FluidStack display = displayStacks.get(key);
        if (display != null)
            return display;
        if (displayStacks.size() >= MAX_DISPLAY_STACKS)
            displayStacks.clear();
        display = key.toStack();
        displayStacks.put(key, display);
        return display;
    }

    private static float pixels(float modelPixels) {
        return modelPixels / CraneModelLayout.PIXELS_PER_BLOCK;
    }
}
