package com.rakemod.client;

import com.rakemod.net.Net;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public final class ClientState {
    private static boolean active;
    private static float intensity, previous;
    private static int prep;
    private static final Map<Integer, Execution> EXECUTIONS = new HashMap<>();

    static final class Execution {
        final int rakeId, duration;
        int age;

        Execution(int rakeId, int duration) {
            this.rakeId = rakeId;
            this.duration = duration;
        }
    }

    public static void onMoon(Net.Moon m) {
        if (m.active() && !active) Minecraft.getInstance().getMusicManager().stopPlaying();
        active = m.active();
        prep = m.prep();
        if (Math.abs(m.intensity() - intensity) > 0.03F) intensity = previous = m.intensity();
    }

    public static void onExec(Net.Exec m) {
        if (m.ticks() > 0) {
            EXECUTIONS.put(m.victimId(), new Execution(m.rakeId(), m.ticks()));
        } else {
            EXECUTIONS.remove(m.victimId());
            standUp(m.victimId());
        }
    }

    private static void standUp(int id) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(id) instanceof Player p) p.setForcedPose(null);
    }

    static void tick(ClientLevel level) {
        previous = intensity;
        intensity = Mth.approach(intensity, active ? 1.0F : 0.0F, active ? 1.0F / 600 : 1.0F / 200);
        if (prep > 0) prep--;
        Iterator<Map.Entry<Integer, Execution>> it = EXECUTIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Execution> entry = it.next();
            Execution ex = entry.getValue();
            ex.age++;
            Entity victim = level.getEntity(entry.getKey());
            if (victim instanceof Player p && ex.age >= 7) p.setForcedPose(Pose.SLEEPING);
            if (ex.age > ex.duration + 20) {
                standUp(entry.getKey());
                it.remove();
            }
        }
    }

    static void reset() {
        active = false;
        intensity = previous = 0;
        prep = 0;
        EXECUTIONS.clear();
    }

    static Execution execution(int victimId) {
        return EXECUTIONS.get(victimId);
    }

    static boolean isActive() {
        return active;
    }

    static int prep() {
        return prep;
    }

    /** Сила кровавой ночи 0..1 (вне Верхнего мира всегда 0). */
    public static float intensity(float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level.dimension() != Level.OVERWORLD) return 0;
        return Mth.lerp(partialTick, previous, intensity);
    }
}
