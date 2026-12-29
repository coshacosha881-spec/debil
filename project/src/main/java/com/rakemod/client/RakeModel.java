package com.rakemod.client;

import com.rakemod.RakeMod;
import com.rakemod.entity.RakeEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class RakeModel extends GeoModel<RakeEntity> {
    private static final ResourceLocation MODEL = new ResourceLocation(RakeMod.ID, "geo/rake.geo.json");
    private static final ResourceLocation NORMAL = new ResourceLocation(RakeMod.ID, "textures/entity/rake.png");
    private static final ResourceLocation BLOOD = new ResourceLocation(RakeMod.ID, "textures/entity/rake_blood.png");
    private static final ResourceLocation ANIMATIONS = new ResourceLocation(RakeMod.ID, "animations/rake.animation.json");

    @Override
    public ResourceLocation getModelResource(RakeEntity rake) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(RakeEntity rake) {
        return rake.isBlood() ? BLOOD : NORMAL;
    }

    @Override
    public ResourceLocation getAnimationResource(RakeEntity rake) {
        return ANIMATIONS;
    }
}
