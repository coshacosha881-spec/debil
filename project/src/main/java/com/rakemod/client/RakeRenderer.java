package com.rakemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.rakemod.RakeMod;
import com.rakemod.entity.RakeEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

public class RakeRenderer extends GeoEntityRenderer<RakeEntity> {
    public RakeRenderer(EntityRendererProvider.Context context) {
        super(context, new RakeModel());
        this.shadowRadius = 0.6F;
        withScale(0.85F);
        addRenderLayer(new Eyes(this));
    }

    /** Светящиеся красные глаза в кровавую ночь. */
    private static class Eyes extends GeoRenderLayer<RakeEntity> {
        private static final ResourceLocation TEXTURE = new ResourceLocation(RakeMod.ID, "textures/entity/rake_eyes.png");

        Eyes(GeoRenderer<RakeEntity> renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack pose, RakeEntity rake, BakedGeoModel model, RenderType renderType,
                           MultiBufferSource buffers, VertexConsumer buffer, float partialTick, int light, int overlay) {
            if (!rake.isBlood()) return;
            RenderType eyes = RenderType.eyes(TEXTURE);
            getRenderer().reRender(model, pose, buffers, rake, eyes, buffers.getBuffer(eyes), partialTick,
                    15728640, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
        }
    }
}
