package com.ixce.gradientglass.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.block.entity.BeaconBlockEntityRenderer;
import net.minecraft.client.render.block.entity.state.BeaconBlockEntityRenderState;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.ColorHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

// 1.21.11 moved the beam out of the block entity: rendering now runs off a
// BeaconBlockEntityRenderState, and each beam layer is queued as a Custom command
// that runs after the render pass instead of drawing straight into a
// VertexConsumerProvider. The per-segment color survives into the state list, and
// the queued command has to be rebuilt here because its captured geometry is not
// reachable from the wrapper.
@Mixin(BeaconBlockEntityRenderer.class)
abstract class BeaconRendererMixin {
    @Unique
    private static final int gradientglass$BEAM_LIGHT = 0xf000f0;

    // Vanilla submits the solid core first, then the translucent shell.
    @Unique
    private static final int gradientglass$OUTER_ALPHA = 32;

    // Baseline color for the segment being drawn, and how many layers it has submitted.
    @Unique
    private static int gradientglass$previousColor = -1;
    @Unique
    private static int gradientglass$layerIndex;

    // render(state, matrices, queue, camera): slot 6 is the segment loop counter.
    @WrapOperation(method = "render(Lnet/minecraft/client/render/block/entity/state/BeaconBlockEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V",
        at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/block/entity/BeaconBlockEntityRenderer;renderBeam(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;FFIII)V"))
    private static void gradientglass$segment(MatrixStack matrices, OrderedRenderCommandQueue queue, float scale,
            float rotation, int y, int height, int color, Operation<Void> draw,
            @Local(argsOnly = true) BeaconBlockEntityRenderState state, @Local(index = 6) int index) {
        int previous = -1;
        if (index > 0) {
            List<BeaconBlockEntityRenderState.BeamSegment> segments = state.beamSegments;
            previous = segments.get(index - 1).color();
        }
        // Segment 0 is the default un-dyed white beam, so only fade between dyed segments.
        gradientglass$previousColor = (previous != color) ? previous : -1;
        gradientglass$layerIndex = 0;
        try {
            draw.call(matrices, queue, scale, rotation, y, height, color);
        } finally {
            gradientglass$previousColor = -1;
        }
    }

    // renderBeam submits twice. Slots: 5 = bottom, 7 = color, 10 = top,
    // 13..20 = the eight corner coordinates, 24/23 = the two texture V values.
    @WrapOperation(method = "renderBeam(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/util/Identifier;FFIIIFF)V",
        at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;submitCustom(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/RenderLayer;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue$Custom;)V"),
        require = 2)
    private static void gradientglass$layer(OrderedRenderCommandQueue queue, MatrixStack matrices, RenderLayer layer,
            OrderedRenderCommandQueue.Custom custom, Operation<Void> submit,
            @Local(index = 5) int bottom,
            @Local(index = 7) int color,
            @Local(index = 10) int top,
            @Local(index = 13) float x1, @Local(index = 14) float z1,
            @Local(index = 15) float x2, @Local(index = 16) float z2,
            @Local(index = 17) float x3, @Local(index = 18) float z3,
            @Local(index = 19) float x4, @Local(index = 20) float z4,
            @Local(index = 23) float vBase, @Local(index = 24) float vTop) {
        int previous = gradientglass$previousColor;
        boolean outer = (gradientglass$layerIndex++ & 1) == 1;
        // Only fade the visible shell, and only on a segment that starts a color change.
        if (!outer || previous == -1 || top <= bottom) {
            submit.call(queue, matrices, layer, custom);
            return;
        }
        int shade = ColorHelper.withAlpha(gradientglass$OUTER_ALPHA, color);
        int lower = ColorHelper.withAlpha(gradientglass$OUTER_ALPHA, previous);
        // The layer maps y = bottom to vBase and y = top to vTop, so one unit is this much V.
        float endV = vBase + (vTop - vBase) / (top - bottom);
        OrderedRenderCommandQueue.Custom fade = (MatrixStack.Entry matrix, VertexConsumer vertices) -> {
            gradientglass$face(matrix, vertices, x1, z1, x2, z2, bottom, bottom + 1, lower, shade, vBase, endV);
            gradientglass$face(matrix, vertices, x3, z3, x4, z4, bottom, bottom + 1, lower, shade, vBase, endV);
            gradientglass$face(matrix, vertices, x2, z2, x3, z3, bottom, bottom + 1, lower, shade, vBase, endV);
            gradientglass$face(matrix, vertices, x4, z4, x1, z1, bottom, bottom + 1, lower, shade, vBase, endV);
            // Everything above the faded slab renders exactly as vanilla would.
            if (bottom + 1 < top) {
                renderBeamLayer(matrix, vertices, shade, bottom + 1, top,
                        x1, z1, x2, z2, x3, z3, x4, z4, 0.0f, 1.0f, vBase, vTop);
            }
        };
        submit.call(queue, matrices, layer, fade);
    }

    @Unique
    private static void gradientglass$face(MatrixStack.Entry matrix, VertexConsumer vertices,
            float xLeft, float zLeft, float xRight, float zRight, int bottom, int top,
            int lower, int upper, float bottomV, float topV) {
        vertices.vertex(matrix, xLeft, (float) top, zLeft).color(upper)
                .texture(1.0f, topV).overlay(OverlayTexture.DEFAULT_UV)
                .light(gradientglass$BEAM_LIGHT).normal(matrix, 0.0f, 1.0f, 0.0f);
        vertices.vertex(matrix, xLeft, (float) bottom, zLeft).color(lower)
                .texture(1.0f, bottomV).overlay(OverlayTexture.DEFAULT_UV)
                .light(gradientglass$BEAM_LIGHT).normal(matrix, 0.0f, 1.0f, 0.0f);
        vertices.vertex(matrix, xRight, (float) bottom, zRight).color(lower)
                .texture(0.0f, bottomV).overlay(OverlayTexture.DEFAULT_UV)
                .light(gradientglass$BEAM_LIGHT).normal(matrix, 0.0f, 1.0f, 0.0f);
        vertices.vertex(matrix, xRight, (float) top, zRight).color(upper)
                .texture(0.0f, topV).overlay(OverlayTexture.DEFAULT_UV)
                .light(gradientglass$BEAM_LIGHT).normal(matrix, 0.0f, 1.0f, 0.0f);
    }

    @Shadow
    private static void renderBeamLayer(MatrixStack.Entry matrix, VertexConsumer vertices, int color, int bottom,
            int top, float x1, float z1, float x2, float z2, float x3, float z3, float x4, float z4,
            float u0, float u1, float v1, float v2) {
        throw new AssertionError();
    }
}
