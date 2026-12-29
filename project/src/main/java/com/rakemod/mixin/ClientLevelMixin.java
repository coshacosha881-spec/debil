package com.rakemod.mixin;

import com.rakemod.client.ClientState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Кровавое небо и облака. */
@Mixin(ClientLevel.class)
public class ClientLevelMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true, require = 0)
    private void rakemod$sky(Vec3 position, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        float a = ClientState.intensity(partialTick);
        if (a > 0) cir.setReturnValue(cir.getReturnValue().lerp(new Vec3(0.42, 0.015, 0.015), a));
    }

    @Inject(method = "getCloudColor", at = @At("RETURN"), cancellable = true, require = 0)
    private void rakemod$clouds(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        float a = ClientState.intensity(partialTick);
        if (a > 0) cir.setReturnValue(cir.getReturnValue().lerp(new Vec3(0.65, 0.03, 0.02), a));
    }
}
