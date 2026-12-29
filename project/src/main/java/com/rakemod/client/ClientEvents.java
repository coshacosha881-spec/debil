package com.rakemod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.rakemod.RakeMod;
import com.rakemod.entity.RakeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

@Mod.EventBusSubscriber(modid = RakeMod.ID, value = Dist.CLIENT)
public final class ClientEvents {
    private static final ResourceLocation MOON = new ResourceLocation(RakeMod.ID, "textures/environment/blood_moon.png");

    private static LoopSound chase, ambience, warning;
    private static final Map<Integer, LoopSound> SCREAMS = new HashMap<>();
    private static float chaseVolume, ambienceVolume, warningVolume;
    private static boolean warned;
    private static boolean translated;

    // ===== Звуки =====
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            ClientState.reset();
            chase = ambience = warning = null;
            chaseVolume = ambienceVolume = warningVolume = 0;
            warned = false;
            SCREAMS.clear();
            return;
        }
        if (mc.isPaused()) return;
        ClientState.tick(mc.level);

        boolean chased = false;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof RakeEntity rake) || !rake.isAlive() || !rake.isHunting()) continue;
            if (rake.getPreyId() == mc.player.getId()) chased = true;
            if (rake.isBlood()) {
                LoopSound current = SCREAMS.get(rake.getId());
                if (current == null || current.isStopped()) {
                    LoopSound scream = new LoopSound(RakeMod.SCREAM.get(), SoundSource.HOSTILE,
                            () -> rake.isAlive() && rake.isHunting() && rake.isBlood() ? 1.0F : 0.0F, rake, true);
                    SCREAMS.put(rake.getId(), scream);
                    mc.getSoundManager().play(scream);
                }
            }
        }
        SCREAMS.values().removeIf(LoopSound::isStopped);

        float power = ClientState.intensity(1.0F);
        int prep = ClientState.prep();
        chaseVolume = chased ? 0.9F : 0.0F;
        ambienceVolume = prep > 0 ? 0.0F : power * (chased ? 0.45F : 0.8F);
        warningVolume = ClientState.isActive() && power > 0 ? 1.0F : 0.0F;

        chase = keepPlaying(mc, chase, RakeMod.CHASE.get(), SoundSource.HOSTILE, () -> chaseVolume);
        ambience = keepPlaying(mc, ambience, RakeMod.AMBIENCE.get(), SoundSource.AMBIENT, () -> ambienceVolume);

        if (prep == 0) warned = false;
        else if (!warned && warningVolume > 0) {
            warned = true;
            warning = new LoopSound(RakeMod.WARNING.get(), SoundSource.AMBIENT, () -> warningVolume, null, false);
            mc.getSoundManager().play(warning);
        }
    }

    private static LoopSound keepPlaying(Minecraft mc, LoopSound current, SoundEvent event, SoundSource source, Supplier<Float> volume) {
        if (volume.get() <= 0) return current;
        if (current != null && !current.isStopped()
                && (mc.player.tickCount % 20 != 0 || mc.getSoundManager().isActive(current))) return current;
        LoopSound sound = new LoopSound(event, source, volume, null, true);
        mc.getSoundManager().play(sound);
        return sound;
    }

    @SubscribeEvent
    public static void onVanillaMusic(PlaySoundEvent e) {
        if (e.getSound() != null && e.getSound().getSource() == SoundSource.MUSIC
                && (ClientState.isActive() || chaseVolume > 0)) {
            e.setSound(null);
        }
    }

    // ===== Красный туман =====
    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor e) {
        float a = ClientState.intensity((float) e.getPartialTick());
        if (a <= 0) return;
        e.setRed(Mth.lerp(a, e.getRed(), 0.36F));
        e.setGreen(Mth.lerp(a, e.getGreen(), 0.015F));
        e.setBlue(Mth.lerp(a, e.getBlue(), 0.015F));
    }

    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog e) {
        float a = ClientState.intensity((float) e.getPartialTick());
        if (a <= 0 || e.getType() != FogType.NONE || e.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return;
        float far = e.getFarPlaneDistance();
        e.setNearPlaneDistance(Mth.lerp(a, e.getNearPlaneDistance(), 4.0F));
        e.setFarPlaneDistance(Mth.lerp(a, far, Math.min(far, 80.0F)));
        e.setCanceled(true);
    }

    // ===== Большая красная луна =====
    @SubscribeEvent
    public static void onSky(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        float a = ClientState.intensity(e.getPartialTick());
        ClientLevel level = Minecraft.getInstance().level;
        if (a <= 0 || level == null) return;

        PoseStack pose = e.getPoseStack();
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-90.0F));
        pose.mulPose(Axis.XP.rotationDegrees(level.getTimeOfDay(e.getPartialTick()) * 360.0F));
        Matrix4f m = pose.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, MOON);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, a);
        float size = 20.0F + 34.0F * a; // обычная луна = 20
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.vertex(m, -size, -100.0F, size).uv(0, 0).endVertex();
        b.vertex(m, size, -100.0F, size).uv(1, 0).endVertex();
        b.vertex(m, size, -100.0F, -size).uv(1, 1).endVertex();
        b.vertex(m, -size, -100.0F, -size).uv(0, 1).endVertex();
        BufferUploader.drawWithShader(b.end());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        pose.popPose();
    }

    // ===== Анимация убийства глазами жертвы =====
    private static ClientState.Execution myExecution() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : ClientState.execution(mc.player.getId());
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles e) {
        ClientState.Execution ex = myExecution();
        Minecraft mc = Minecraft.getInstance();
        if (ex == null || mc.level == null || !mc.options.getCameraType().isFirstPerson()) return;
        if (!(mc.level.getEntity(ex.rakeId) instanceof LivingEntity rake)) return;
        float partial = (float) e.getPartialTick();
        Vec3 face = rake.getPosition(partial)
                .add(Vec3.directionFromRotation(0, rake.yBodyRot).scale(0.5))
                .add(0, 0.6, 0);
        Vec3 d = face.subtract(e.getCamera().getPosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0F;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        float t = Mth.clamp((ex.age + partial) / 8.0F, 0.0F, 1.0F);
        e.setYaw(Mth.rotLerp(t, e.getYaw(), yaw));
        e.setPitch(Mth.lerp(t, e.getPitch(), pitch));
        if (ex.age >= 15 && ex.age <= 49) e.setRoll(Mth.sin((ex.age + partial) * 2.1F) * 7.0F);
    }

    @SubscribeEvent
    public static void onHand(RenderHandEvent e) {
        if (myExecution() != null) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onOverlay(RenderGuiEvent.Post e) {
        ClientState.Execution ex = myExecution();
        if (ex == null) return;
        boolean bite = ex.age >= 15 && ex.age <= 49 && (ex.age - 15) % 6 < 2;
        int alpha = bite ? 110 : 30;
        if (ex.age > 48) alpha = Math.min(255, 30 + (ex.age - 48) * 19); // темнеет в глазах
        e.getGuiGraphics().fill(0, 0, e.getWindow().getGuiScaledWidth(), e.getWindow().getGuiScaledHeight(),
                alpha << 24 | 0x2A0000);
    }

    @SubscribeEvent
    public static void onMovement(MovementInputUpdateEvent e) {
        if (ClientState.execution(e.getEntity().getId()) == null) return;
        Input in = e.getInput();
        in.forwardImpulse = 0;
        in.leftImpulse = 0;
        in.up = in.down = in.left = in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        if (myExecution() != null) {
            e.setSwingHand(false);
            e.setCanceled(true);
        }
    }

    /** Разворачиваем лежащую жертву головой к рейку. */
    @SubscribeEvent
    public static void onRenderPre(RenderLivingEvent.Pre<?, ?> e) {
        LivingEntity victim = e.getEntity();
        ClientState.Execution ex = ClientState.execution(victim.getId());
        if (ex == null || !victim.hasPose(Pose.SLEEPING)) return;
        Entity rake = victim.level().getEntity(ex.rakeId);
        if (rake == null) return;
        float toRake = (float) (Mth.atan2(rake.getZ() - victim.getZ(), rake.getX() - victim.getX()) * Mth.RAD_TO_DEG) - 90.0F;
        float body = 90.0F - toRake;
        victim.yBodyRot = victim.yBodyRotO = victim.yHeadRot = victim.yHeadRotO = body;
        victim.setXRot(0);
        victim.xRotO = 0;
        Vec3 head = Vec3.directionFromRotation(0, toRake);
        e.getPoseStack().pushPose();
        e.getPoseStack().translate(-head.x * 1.6, 0.12, -head.z * 1.6);
        translated = true;
    }

    @SubscribeEvent
    public static void onRenderPost(RenderLivingEvent.Post<?, ?> e) {
        if (translated) {
            e.getPoseStack().popPose();
            translated = false;
        }
    }
}
