package com.rakemod.mixin;

import com.rakemod.client.ClientState;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Весь мир подсвечивается красным. Цвет пикселя в формате ABGR. */
@Mixin(LightTexture.class)
public class LightTextureMixin {
    @ModifyArg(method = "updateLightTexture",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/NativeImage;setPixelRGBA(III)V"),
            index = 2, require = 0)
    private int rakemod$redWorld(int color) {
        float a = ClientState.intensity(1.0F);
        if (a <= 0) return color;
        int r = color & 255, g = color >> 8 & 255, b = color >> 16 & 255;
        r = Math.min(255, (int) (r + (255 - r) * 0.10F * a + 20 * a));
        g = (int) (g * (1.0F - 0.55F * a));
        b = (int) (b * (1.0F - 0.55F * a));
        return color & 0xFF000000 | b << 16 | g << 8 | r;
    }
}
