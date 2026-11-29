package dev.wareworks.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.foundation.blockEntity.renderer.SafeBlockEntityRenderer;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.wareworks.content.crane.CraneDoorBlockEntity;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Draws a crane door stack's two curtains (issue #64, design §5.2, §5.3): one on each face crossing the travel axis,
 * rolled up together by {@link CraneDoorBlockEntity#openness(float)} and nothing else. Only the stack's lead draws, for
 * the whole stack; the static block model draws nothing, or the door could never look open.
 * <p>
 * The curtain sheet of a stack of {@code n} cells is one strip of {@code n} blocks that moves up by
 * {@code d = openness * (n - OPEN_LIP_PX / 16)}. Every whole block of it below the stack top is one
 * {@link WareworksPartialModels#CRANE_DOOR_CURTAIN}; the one block that crosses the top is drawn slat by slat, the
 * crossing slat cut to the part below the top; nothing is drawn above the stack. A fully open door leaves only the
 * {@link WareworksPartialModels#CRANE_DOOR_LIP} (1 px) at the top. Every piece is lit with the light of the cell it is
 * in. A plain {@link SafeBlockEntityRenderer} without a Flywheel visual, like the crane's, so it draws the same with
 * and without Flywheel and in Ponder.
 */
public class CraneDoorRenderer extends SafeBlockEntityRenderer<CraneDoorBlockEntity> {
    private static final double SLAT = CraneDoorLayout.SLAT_HEIGHT_PX / CraneModelLayout.PIXELS_PER_BLOCK;
    private static final double LIP = CraneDoorLayout.OPEN_LIP_PX / CraneModelLayout.PIXELS_PER_BLOCK;
    private static final int SLATS_PER_BLOCK = Math.round(CraneModelLayout.PIXELS_PER_BLOCK
            / CraneDoorLayout.SLAT_HEIGHT_PX);
    /** Pieces lower than this (blocks) are not drawn. */
    private static final double MIN_PIECE = 1.0E-3;
    /** Rounding tolerance of the whole-block test. */
    private static final double EPSILON = 1.0E-9;
    private static final float QUARTER_TURN = (float) (Math.PI / 2.0);
    private static final float HALF_TURN = (float) Math.PI;

    public CraneDoorRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    protected void renderSafe(CraneDoorBlockEntity door, float partialTicks, PoseStack ms, MultiBufferSource buffer,
            int light, int overlay) {
        Level level = door.getLevel();
        if (level == null || !door.isLead())
            return;
        int height = door.stackHeight();
        if (height < 1)
            return;
        CraneDoorBlockEntity.Frame frame = door.frame(partialTicks);
        door.recordDrawn(frame.displayed(), frame.required(), partialTicks);
        double openness = Math.max(0.0, Math.min(1.0, frame.displayed()));
        Sheet sheet = new Sheet(level, door.getBlockPos(), door.getBlockState(), height,
                buffer.getBuffer(RenderType.cutoutMipped()), ms);
        // Authored crossing the Z axis on the north face: a half turn gives the south face, a quarter turn an X door.
        float yaw = door.doorAxis() == Direction.Axis.X ? QUARTER_TURN : 0.0F;
        sheet.draw(openness, yaw);
        sheet.draw(openness, yaw + HALF_TURN);
    }

    /** One stack's curtain sheet on one face. */
    private record Sheet(Level level, BlockPos lead, BlockState state, int height, VertexConsumer geometry,
                         PoseStack ms) {
        void draw(double openness, float yaw) {
            if (openness >= 1.0 - EPSILON) {
                piece(WareworksPartialModels.CRANE_DOOR_LIP, height - LIP, 1.0, LIP, yaw);
                return;
            }
            double rise = openness * (height - LIP);
            for (int block = 0; block < height; block++) {
                double bottom = block + rise;
                if (bottom >= height)
                    break;
                if (bottom + 1.0 <= height + EPSILON) {
                    piece(WareworksPartialModels.CRANE_DOOR_CURTAIN, bottom, 1.0, 1.0, yaw);
                    continue;
                }
                for (int slat = 0; slat < SLATS_PER_BLOCK; slat++) {
                    double slatBottom = bottom + slat * SLAT;
                    double visible = Math.min(SLAT, height - slatBottom);
                    if (visible < MIN_PIECE)
                        break;
                    piece(WareworksPartialModels.CRANE_DOOR_SLAT, slatBottom, visible / SLAT, visible, yaw);
                }
            }
        }

        /** One partial at {@code bottom} blocks above the lead, scaled to {@code scaleY}, {@code size} blocks tall. */
        private void piece(PartialModel model, double bottom, double scaleY, double size, float yaw) {
            BlockPos cell = lead.above((int) Math.floor(bottom + size / 2.0));
            CachedBuffers.partial(model, state).translate(0.0F, (float) bottom, 0.0F).rotateYCentered(yaw)
                    .scale(1.0F, (float) scaleY, 1.0F).light(LevelRenderer.getLightColor(level, cell))
                    .renderInto(ms, geometry);
        }
    }

    /** The stack can be far taller than its lead and the crane moves far from its dock: never culled by section. */
    @Override
    public boolean shouldRenderOffScreen(CraneDoorBlockEntity door) {
        return true;
    }

    /** At least as far as a crane is drawn (design §5.3), or a crane would be seen without its door from afar. */
    @Override
    public int getViewDistance() {
        return StackerCraneRenderer.craneViewDistance();
    }
}
