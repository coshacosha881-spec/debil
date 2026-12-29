package com.rakemod.world;

import com.rakemod.net.Net;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** Кровавая ночь: хранится в мире, живёт только в Верхнем мире. */
public class BloodMoon extends SavedData {
    public static final float CHANCE = 0.15F;     // шанс перед каждой ночью
    private static final float FADE_IN = 1.0F / 600;  // 30 с
    private static final float FADE_OUT = 1.0F / 200; // 10 с

    private boolean active;
    private float intensity;
    private int prep;
    private long lastRollDay = -1;

    public static BloodMoon get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BloodMoon::load, BloodMoon::new, "rakemod_bloodmoon");
    }

    public static boolean isActive(ServerLevel level) {
        return level.dimension() == Level.OVERWORLD && get(level).active;
    }

    public boolean isActive() {
        return active;
    }

    /** Команда /bloodmoon start: если сейчас день, переводит время на ночь. */
    public void forceStart(ServerLevel level) {
        long day = level.getDayTime() / 24000L;
        long time = level.getDayTime() % 24000L;
        if (time < 12000L || time >= 23000L) level.setDayTime(day * 24000L + 13000L);
        lastRollDay = day;
        active = true;
        setDirty();
    }

    /** Луну вызвал израненный рейк. */
    public void startFromRake(int prepTicks) {
        active = true;
        prep = prepTicks;
        setDirty();
    }

    public void stop() {
        active = false;
        prep = 0;
        setDirty();
    }

    public void tick(ServerLevel level) {
        long day = level.getDayTime() / 24000L;
        long time = level.getDayTime() % 24000L;

        if (!active && time >= 12000L && time < 14000L && lastRollDay != day) {
            lastRollDay = day;
            if (level.random.nextFloat() < CHANCE) active = true;
            setDirty();
        }
        if (active && (time >= 23000L || time < 11000L)) stop();

        intensity = Mth.approach(intensity, active ? 1.0F : 0.0F, active ? FADE_IN : FADE_OUT);
        if (prep > 0) prep--;
        if (active || prep > 0) setDirty();

        if (level.getGameTime() % 10 == 0) Net.toDimension(level, new Net.Moon(active, intensity, prep));
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("Active", active);
        tag.putFloat("Intensity", intensity);
        tag.putInt("Prep", prep);
        tag.putLong("LastRollDay", lastRollDay);
        return tag;
    }

    public static BloodMoon load(CompoundTag tag) {
        BloodMoon moon = new BloodMoon();
        moon.active = tag.getBoolean("Active");
        moon.intensity = tag.getFloat("Intensity");
        moon.prep = tag.getInt("Prep");
        moon.lastRollDay = tag.getLong("LastRollDay");
        return moon;
    }
}
