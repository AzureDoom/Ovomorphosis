package mod.azure.ovomorphosis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AcidEntity;
import mod.azure.ovomorphosis.util.AcidSplatter;

public class AcidEntityRender<T extends Entity> extends EntityRenderer<AcidEntity, AcidEntityRender.State> {

    public static class State extends EntityRenderState {

        private List<Quad> quads = List.of();
    }

    private record Quad(
        float[] corners,
        float normalX,
        float normalY,
        float normalZ,
        int shade
    ) {}

    private static final RenderType RENDER_TYPE = RenderTypes.entityCutout(
        CommonMod.modResource("textures/entity/acid_splatter.png")
    );

    private static final int MINIMUM_BLOCK_LIGHT = 7;

    public AcidEntityRender(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public @NonNull State createRenderState() {
        return new State();
    }

    @Override
    protected @NonNull AABB getBoundingBoxForCulling(@NonNull AcidEntity acid, float partialTicks) {
        return super.getBoundingBoxForCulling(acid, partialTicks).inflate(AcidEntity.SPLATTER_RANGE);
    }

    @Override
    public void extractRenderState(@NonNull AcidEntity acid, @NonNull State state, float partialTick) {
        super.extractRenderState(acid, state, partialTick);
        state.quads = collectQuads(acid, acid.getSplatter(), partialTick);
    }

    private static List<Quad> collectQuads(AcidEntity acid, @Nullable AcidSplatter splatter, float partialTick) {
        if (splatter == null) {
            return List.of();
        }

        var quads = new ArrayList<Quad>();
        splatter.emit(
            acid.getPosition(partialTick),
            partialTick,
            (corners, face, shade) -> quads.add(
                new Quad(corners.clone(), face.getStepX(), face.getStepY(), face.getStepZ(), shade)
            )
        );
        return quads;
    }

    @Override
    public void submit(
        @NonNull State state,
        @NonNull PoseStack poseStack,
        @NonNull SubmitNodeCollector collector,
        @NonNull CameraRenderState cameraState
    ) {
        if (!state.quads.isEmpty()) {
            var quads = state.quads;
            var light = brighten(state.lightCoords);
            collector.submitCustomGeometry(
                poseStack,
                RENDER_TYPE,
                (pose, consumer) -> quads.forEach(quad -> draw(pose, consumer, quad, light))
            );
        }

        super.submit(state, poseStack, collector, cameraState);
    }

    private static void draw(PoseStack.Pose pose, VertexConsumer consumer, Quad quad, int light) {
        var u = (quad.shade() + 0.5F) / AcidSplatter.SHADES;
        var corners = quad.corners();

        for (var i = 0; i < 4; i++) {
            consumer.addVertex(pose, corners[i * 3], corners[i * 3 + 1], corners[i * 3 + 2])
                .setColor(0xFFFFFFFF)
                .setUv(u, 0.5F)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, quad.normalX(), quad.normalY(), quad.normalZ());
        }
    }

    private static int brighten(int packedLight) {
        return packedLight & 0xFFFF0000 | Math.max(packedLight & 0xFFFF, MINIMUM_BLOCK_LIGHT << 4);
    }
}
