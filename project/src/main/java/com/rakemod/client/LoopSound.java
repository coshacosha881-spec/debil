package com.rakemod.client;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/** Звук с плавной громкостью: фоновый или привязанный к существу. */
final class LoopSound extends AbstractTickableSoundInstance {
    private final Supplier<Float> wanted;
    @Nullable private final Entity follow;

    LoopSound(SoundEvent event, SoundSource source, Supplier<Float> wanted, @Nullable Entity follow, boolean loop) {
        super(event, source, SoundInstance.createUnseededRandom());
        this.wanted = wanted;
        this.follow = follow;
        this.looping = loop;
        this.delay = 0;
        this.volume = 0.05F;
        if (follow == null) {
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        } else {
            move();
        }
    }

    private void move() {
        this.x = follow.getX();
        this.y = follow.getY() + 1;
        this.z = follow.getZ();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (follow != null) {
            if (follow.isRemoved()) {
                stop();
                return;
            }
            move();
        }
        float target = wanted.get();
        volume = Mth.approach(volume, target, 0.04F);
        if (target <= 0 && volume <= 0.001F) stop();
    }
}
