package com.rakemod.entity;

import com.rakemod.RakeMod;
import com.rakemod.net.Net;
import com.rakemod.world.BloodMoon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.ForgeEventFactory;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class RakeEntity extends Monster implements GeoEntity {
    public enum State { WANDER, NOTICE, CHASE, ATTACK, STUN, ENRAGE, KILL, PREPARE }

    // ===== Настройки (время в тиках: 20 тиков = 1 секунда) =====
    private static final double WANDER_SPEED = 0.68;      // ~1.8 блока/с
    private static final double CHASE_SPEED = 1.11;       // ~4.8 блока/с (медленнее спринта)
    private static final double BLOOD_SPEED = 1.34;       // ~7 блоков/с (быстрее спринта)
    private static final float NORMAL_DAMAGE = 8.0F;      // 4 сердца без брони
    private static final float BLOOD_DAMAGE_ARMORED = 16.0F;
    private static final float MAX_DAMAGE_PER_HIT = 3.2F; // чтобы половина HP снималась за ~32 удара
    private static final int STUN_TICKS = 30;             // 1.5 с
    private static final int ENRAGE_TICKS = 10;           // 0.5 с (пятый удар подряд)
    private static final int BOOST_TICKS = 160;           // ускорение на 8 с
    private static final int PREPARE_TICKS = 600;         // 30 с
    private static final int KILL_TICKS = 60;             // 3 с
    private static final double BITE_DISTANCE = 0.8;

    /** Игроки, которых сейчас убивают (сторона сервера). */
    public static final Set<UUID> EXECUTING = new HashSet<>();

    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(RakeEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SEQ = SynchedEntityData.defineId(RakeEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> TARGET = SynchedEntityData.defineId(RakeEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> BLOOD = SynchedEntityData.defineId(RakeEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CRAWL = SynchedEntityData.defineId(RakeEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BREAKING = SynchedEntityData.defineId(RakeEntity.class, EntityDataSerializers.BOOLEAN);

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.rake.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.rake.walk");
    private static final RawAnimation NOTICE = RawAnimation.begin().thenPlayAndHold("animation.rake.notice");
    private static final RawAnimation RUN = RawAnimation.begin().thenLoop("animation.rake.run");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenPlayAndHold("animation.rake.attack");
    private static final RawAnimation BREAK = RawAnimation.begin().thenLoop("animation.rake.attack");
    private static final RawAnimation KILL = RawAnimation.begin().thenPlayAndHold("animation.rake.kill");
    private static final RawAnimation PREPARE = RawAnimation.begin().thenPlayAndHold("animation.rake.prepare");
    private static final RawAnimation HURT = RawAnimation.begin().thenPlayAndHold("animation.rake.hurt");
    private static final RawAnimation ENRAGE = RawAnimation.begin().thenPlayAndHold("animation.rake.enrage");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int seenSeq = -1;

    @Nullable private Player prey;
    @Nullable private Vec3 lastSeen;
    @Nullable private UUID victim;
    @Nullable private BlockPos breakPos;
    private int stateTicks, lostTicks, attackCooldown, boostTicks, breakTicks;
    private int combo, comboTimer, hits, enrageLength = ENRAGE_TICKS;
    private int prepareAt;
    private boolean prepared, natural;
    private float killYaw;

    public RakeEntity(EntityType<? extends RakeEntity> type, Level level) {
        super(type, level);
        this.prepareAt = 30 + this.random.nextInt(6);
        ((GroundPathNavigation) getNavigation()).setCanOpenDoors(true);
        this.xpReward = 50;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 200.0)
                .add(Attributes.MOVEMENT_SPEED, 0.30)
                .add(Attributes.ATTACK_DAMAGE, NORMAL_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, 64.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.8);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, WANDER_SPEED) {
            @Override public boolean canUse() { return getRakeState() == State.WANDER && super.canUse(); }
            @Override public boolean canContinueToUse() { return getRakeState() == State.WANDER && super.canContinueToUse(); }
        });
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STATE, 0);
        entityData.define(SEQ, 0);
        entityData.define(TARGET, -1);
        entityData.define(BLOOD, false);
        entityData.define(CRAWL, false);
        entityData.define(BREAKING, false);
    }

    public State getRakeState() { return State.values()[entityData.get(STATE)]; }
    public boolean isBlood() { return entityData.get(BLOOD); }
    public int getPreyId() { return entityData.get(TARGET); }
    public void setNatural(boolean value) { natural = value; }

    /** Идёт погоня (для музыки и крика на клиенте). */
    public boolean isHunting() {
        State s = getRakeState();
        return getPreyId() >= 0 && (s == State.CHASE || s == State.ATTACK || s == State.STUN || s == State.ENRAGE);
    }

    private void setState(State state) {
        entityData.set(STATE, state.ordinal());
        entityData.set(SEQ, entityData.get(SEQ) + 1);
        stateTicks = 0;
        stopBreaking();
        updateCrawl();
    }

    private void setPrey(@Nullable Player player) {
        prey = player;
        lostTicks = 0;
        lastSeen = player == null ? null : player.position();
        entityData.set(TARGET, player == null ? -1 : player.getId());
    }

    // ===== Низкий хитбокс на четвереньках (пролезает в разбитое окно 1x1) =====
    private void updateCrawl() {
        State s = getRakeState();
        boolean wantLow = s != State.WANDER && s != State.STUN;
        boolean canStand = level().noCollision(this,
                EntityDimensions.scalable(0.6F, 1.95F).makeBoundingBox(position()).deflate(1.0E-6));
        entityData.set(CRAWL, wantLow || !canStand);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (CRAWL.equals(key)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return entityData.get(CRAWL) ? EntityDimensions.scalable(0.6F, 0.95F) : super.getDimensions(pose);
    }

    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions dimensions) {
        return dimensions.height * 0.85F;
    }

    /** Не пропадает, пока бродит неподалёку: только дальше 128 блоков. */
    @Override
    public boolean removeWhenFarAway(double distanceSqr) {
        return distanceSqr > 128 * 128;
    }

    // ===== Главный цикл =====
    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        ServerLevel level = (ServerLevel) level();
        State state = getRakeState();
        boolean moon = BloodMoon.isActive(level);
        if (state != State.PREPARE) entityData.set(BLOOD, moon);

        long time = level.getDayTime() % 24000L;
        if (natural && time < 12000L && state != State.KILL) { // наступило утро
            level.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 0.8, getZ(), 30, 0.3, 0.6, 0.3, 0.01);
            discard();
            return;
        }

        stateTicks++;
        if (attackCooldown > 0) attackCooldown--;
        if (boostTicks > 0) boostTicks--;
        if (comboTimer > 0 && --comboTimer == 0) combo = 0;

        switch (state) {
            case WANDER -> tickWander();
            case NOTICE -> {
                freeze();
                if (prey != null) getLookControl().setLookAt(prey, 30, 30);
                if (stateTicks >= 40) setState(State.CHASE);
            }
            case CHASE -> tickChase();
            case ATTACK -> tickAttack();
            case STUN -> { freeze(); if (stateTicks >= STUN_TICKS) resume(); }
            case ENRAGE -> { freeze(); if (stateTicks >= enrageLength) resume(); }
            case KILL -> tickKill();
            case PREPARE -> tickPrepare(moon);
        }
        if (stateTicks % 10 == 0) updateCrawl();
    }

    private void freeze() {
        getNavigation().stop();
    }

    private void resume() {
        setState(isValidPrey(prey) ? State.CHASE : State.WANDER);
    }

    private boolean isValidPrey(@Nullable Player p) {
        return p != null && p.isAlive() && !p.isCreative() && !p.isSpectator()
                && p.level() == level() && !EXECUTING.contains(p.getUUID());
    }

    @Nullable
    private Player findPrey() {
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player p : level().players()) {
            if (!isValidPrey(p)) continue;
            double d = distanceTo(p);
            boolean found;
            if (isBlood()) {
                found = d <= 48; // в кровавую ночь чует сквозь стены
            } else {
                double sight = p.isCrouching() ? 8 : 24;
                double near = p.isCrouching() ? 2 : 4;
                Vec3 to = p.position().subtract(position()).multiply(1, 0, 1).normalize();
                Vec3 look = Vec3.directionFromRotation(0, yHeadRot);
                found = d <= near || (d <= sight && look.dot(to) > 0.4 && hasLineOfSight(p));
            }
            if (found && d < bestDist) { best = p; bestDist = d; }
        }
        return best;
    }

    private void tickWander() {
        if (getPreyId() >= 0) setPrey(null);
        if (tickCount % 5 != 0) return;
        Player p = findPrey();
        if (p != null) {
            setPrey(p);
            setState(State.NOTICE);
            freeze();
            roar();
        }
    }

    private void tickChase() {
        if (!isValidPrey(prey)) { setPrey(null); setState(State.WANDER); return; }
        Player p = prey;
        double dist = distanceTo(p);
        boolean sees = hasLineOfSight(p);
        if (isBlood()) {
            lastSeen = p.position();
            if (dist > 64) { setPrey(null); setState(State.WANDER); return; }
        } else {
            if (sees) { lostTicks = 0; lastSeen = p.position(); }
            else lostTicks++;
            if (lostTicks > 200 || dist > 48) { setPrey(null); setState(State.WANDER); return; }
        }
        getLookControl().setLookAt(p, 30, 30);

        double speed = isBlood() ? BLOOD_SPEED : CHASE_SPEED;
        if (boostTicks > 0) speed *= isBlood() ? 1.08 : 1.12;

        if (tickBreaking(p)) return;

        if (tickCount % 4 == 0 && lastSeen != null) {
            getNavigation().moveTo(lastSeen.x, lastSeen.y, lastSeen.z, speed);
        }
        if (getNavigation().isDone() && sees && dist < 6) {
            getMoveControl().setWantedPosition(p.getX(), p.getY(), p.getZ(), speed);
        }
        if (attackCooldown == 0 && sees && distanceToSqr(p) <= 2.4 * 2.4) setState(State.ATTACK);
    }

    private void tickAttack() {
        if (!isValidPrey(prey)) { setState(State.WANDER); return; }
        Player p = prey;
        getLookControl().setLookAt(p, 60, 60);
        getNavigation().moveTo(p, 0.6);
        int hitTick = isBlood() ? 5 : 8;
        int length = isBlood() ? 9 : 14;
        if (stateTicks == hitTick && distanceToSqr(p) <= 2.9 * 2.9 && hasLineOfSight(p)) {
            strike(p);
            if (getRakeState() != State.ATTACK) return; // началась анимация убийства
        }
        if (stateTicks >= length) {
            attackCooldown = isBlood() ? 8 : 20;
            setState(State.CHASE);
        }
    }

    private void strike(Player p) {
        float amount = NORMAL_DAMAGE;
        if (isBlood()) amount = p.getArmorValue() == 0 ? 1000.0F : BLOOD_DAMAGE_ARMORED;
        playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0F, 0.6F);
        if (p.hurt(damage(RakeMod.CLAW), amount) && !EXECUTING.contains(p.getUUID())) {
            p.knockback(0.5, getX() - p.getX(), getZ() - p.getZ());
        }
    }

    private DamageSource damage(ResourceKey<DamageType> key) {
        return new DamageSource(level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(key), this);
    }

    // ===== Двери и стёкла (обычные блоки не трогает) =====
    private boolean isBreakable(BlockState state) {
        if (state.getBlock() instanceof DoorBlock) return !state.getValue(DoorBlock.OPEN);
        return state.is(Tags.Blocks.GLASS) || state.is(Tags.Blocks.GLASS_PANES);
    }

    @Nullable
    private BlockPos findObstacle(Player p) {
        Vec3 dir = p.position().subtract(position()).multiply(1, 0, 1).normalize();
        for (double step : new double[]{0.45, 0.9, 1.4}) {
            for (int h = 0; h < 2; h++) {
                BlockPos pos = BlockPos.containing(getX() + dir.x * step, getY() + 0.2 + h, getZ() + dir.z * step);
                if (isBreakable(level().getBlockState(pos))) return pos;
            }
        }
        BlockHitResult hit = level().clip(new ClipContext(getEyePosition(), p.getEyePosition(),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().distToCenterSqr(getEyePosition()) < 9
                && isBreakable(level().getBlockState(hit.getBlockPos()))) {
            return hit.getBlockPos();
        }
        return null;
    }

    /** true, пока рейк занят выбиванием двери или стекла. */
    private boolean tickBreaking(Player p) {
        if (!ForgeEventFactory.getMobGriefingEvent(level(), this)) return false;
        if (breakPos == null) {
            if (!(horizontalCollision || getNavigation().isDone() || tickCount % 20 == 0)) return false;
            if (distanceTo(p) < 1.5) return false;
            breakPos = findObstacle(p);
            if (breakPos == null) return false;
            breakTicks = 0;
            entityData.set(BREAKING, true);
            entityData.set(SEQ, entityData.get(SEQ) + 1);
        }
        BlockState state = level().getBlockState(breakPos);
        if (!isBreakable(state) || breakPos.distToCenterSqr(position()) > 12) { stopBreaking(); return false; }

        freeze();
        getLookControl().setLookAt(breakPos.getX() + 0.5, breakPos.getY() + 0.5, breakPos.getZ() + 0.5);
        boolean door = state.getBlock() instanceof DoorBlock;
        int needed = isBlood() ? 12 : 45;
        breakTicks++;
        if (breakTicks % (isBlood() ? 4 : 10) == 1) {
            playSound(door ? SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR : SoundEvents.GLASS_HIT, isBlood() ? 2.0F : 1.2F, 0.8F);
        }
        level().destroyBlockProgress(getId(), breakPos, breakTicks * 10 / needed);
        if (breakTicks >= needed) {
            if (door) playSound(SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, 1.5F, 1.0F);
            level().destroyBlock(breakPos, true, this);
            stopBreaking();
        }
        return true;
    }

    private void stopBreaking() {
        if (breakPos != null) {
            level().destroyBlockProgress(getId(), breakPos, -1);
            breakPos = null;
            entityData.set(BREAKING, false);
        }
    }

    // ===== Анимация убийства =====
    public boolean canExecute() {
        return isAlive() && getRakeState() != State.KILL;
    }

    public void startExecution(ServerPlayer p) {
        Vec3 dir = position().subtract(p.position()).multiply(1, 0, 1);
        if (dir.lengthSqr() < 1.0E-4) dir = p.getLookAngle().multiply(1, 0, 1);
        if (dir.lengthSqr() < 1.0E-4) dir = new Vec3(0, 0, 1);
        dir = dir.normalize();

        victim = p.getUUID();
        EXECUTING.add(victim);
        setPrey(null);
        setState(State.KILL);
        freeze();

        Vec3 pos = p.position().add(dir.scale(BITE_DISTANCE));
        if (!level().noCollision(this, getDimensions(getPose()).makeBoundingBox(pos).deflate(1.0E-6))) pos = p.position();
        killYaw = (float) (Mth.atan2(-dir.z, -dir.x) * Mth.RAD_TO_DEG) - 90.0F;
        teleportTo(pos.x, pos.y, pos.z);
        faceVictim();

        p.stopRiding();
        p.clearFire();
        Net.toWatchers(p, new Net.Exec(p.getId(), getId(), KILL_TICKS));
    }

    private void faceVictim() {
        setYRot(killYaw);
        setYBodyRot(killYaw);
        setYHeadRot(killYaw);
    }

    private void tickKill() {
        Player found = victim == null ? null : level().getPlayerByUUID(victim);
        if (!(found instanceof ServerPlayer p) || !p.isAlive()) {
            releaseVictim();
            setState(State.WANDER);
            return;
        }
        freeze();
        faceVictim();
        p.setDeltaMovement(Vec3.ZERO);
        if (stateTicks == 7) p.setForcedPose(Pose.SLEEPING); // повалил на пол
        if (stateTicks == 8) playSound(SoundEvents.PLAYER_BIG_FALL, 2.0F, 0.7F);
        if (stateTicks >= 15 && stateTicks <= 47 && (stateTicks - 15) % 6 == 0) {
            playSound(SoundEvents.PHANTOM_BITE, 2.0F, 0.6F);
            playSound(SoundEvents.PLAYER_HURT, 1.0F, 0.8F);
            ((ServerLevel) level()).sendParticles(ParticleTypes.DAMAGE_INDICATOR,
                    p.getX(), p.getY() + 0.4, p.getZ(), 6, 0.2, 0.1, 0.2, 0.05);
        }
        if (stateTicks == 52) roar();
        if (stateTicks >= KILL_TICKS) {
            releaseVictim();
            p.hurt(damage(RakeMod.EXECUTION), 10000.0F);
            setState(State.WANDER);
        }
    }

    private void releaseVictim() {
        if (victim == null) return;
        EXECUTING.remove(victim);
        Player p = level().getPlayerByUUID(victim);
        if (p != null) {
            p.setForcedPose(null);
            Net.toWatchers(p, new Net.Exec(p.getId(), getId(), 0));
        }
        victim = null;
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        if (!level().isClientSide) {
            releaseVictim();
            stopBreaking();
        }
        super.remove(reason);
    }

    // ===== Подготовка к кровавой луне =====
    private void startPrepare() {
        prepared = true;
        setState(State.PREPARE);
        freeze();
        entityData.set(BLOOD, false);
        BloodMoon.get((ServerLevel) level()).startFromRake(PREPARE_TICKS);
    }

    private void tickPrepare(boolean moon) {
        freeze();
        if (!moon) { setState(State.WANDER); return; } // наступило утро или /bloodmoon stop
        if (stateTicks >= PREPARE_TICKS) {
            entityData.set(BLOOD, true);
            setPrey(findPrey());
            enrageLength = 24;
            setState(State.ENRAGE);
            roar();
        }
    }

    // ===== Получение урона =====
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(source, amount);
        State state = getRakeState();
        if (state == State.KILL || state == State.PREPARE) return false;
        if (!(source.getEntity() instanceof Player player)) return super.hurt(source, amount);

        if (!super.hurt(source, Math.min(amount, MAX_DAMAGE_PER_HIT))) return false;
        if (!isAlive()) return true;

        hits++;
        if (isValidPrey(player)) setPrey(player);

        ServerLevel level = (ServerLevel) level();
        long time = level.getDayTime() % 24000L;
        boolean night = time >= 12000L && time < 22000L && level.dimension() == Level.OVERWORLD;
        if (!prepared && night && !BloodMoon.isActive(level) && hits >= prepareAt && getHealth() < getMaxHealth() / 2) {
            startPrepare();
            return true;
        }
        if (boostTicks > 0) return true; // в ярости не станится

        combo++;
        comboTimer = 80; // «подряд» = не реже раза в 4 секунды
        if (combo >= 5) {
            combo = 0;
            boostTicks = BOOST_TICKS;
            enrageLength = ENRAGE_TICKS;
            setState(State.ENRAGE);
            roar();
        } else {
            setState(State.STUN);
        }
        freeze();
        return true;
    }

    // ===== Звуки =====
    private void roar() {
        playSound(RakeMod.ROAR.get(), isBlood() ? 6.0F : 2.0F, 1.0F);
    }

    @Override public int getAmbientSoundInterval() { return isBlood() ? 100 : 600; }
    @Override protected SoundEvent getAmbientSound() { return isBlood() ? RakeMod.ROAR.get() : SoundEvents.PHANTOM_AMBIENT; }
    @Override protected float getSoundVolume() { return isBlood() ? 5.0F : 0.6F; }
    @Override public float getVoicePitch() { return isBlood() ? 1.0F : 0.6F; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.ZOMBIE_HURT; }
    @Override protected SoundEvent getDeathSound() { return RakeMod.ROAR.get(); }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.ZOMBIE_STEP, isBlood() ? 1.4F : 0.15F, 0.7F);
    }

    // ===== Сохранение =====
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Hits", hits);
        tag.putInt("PrepareAt", prepareAt);
        tag.putBoolean("Prepared", prepared);
        tag.putBoolean("Natural", natural);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        hits = tag.getInt("Hits");
        if (tag.contains("PrepareAt")) prepareAt = tag.getInt("PrepareAt");
        prepared = tag.getBoolean("Prepared");
        natural = tag.getBoolean("Natural");
    }

    // ===== Анимации =====
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 4, this::animate));
    }

    private PlayState animate(AnimationState<RakeEntity> anim) {
        AnimationController<RakeEntity> controller = anim.getController();
        if (seenSeq != entityData.get(SEQ)) {
            seenSeq = entityData.get(SEQ);
            controller.forceAnimationReset();
        }
        State state = getRakeState();
        boolean breaking = entityData.get(BREAKING);
        controller.setAnimationSpeed(isBlood() && (state == State.ATTACK || breaking) ? 1.6 : 1.0);
        return switch (state) {
            case WANDER -> anim.setAndContinue(anim.isMoving() ? WALK : IDLE);
            case NOTICE -> anim.setAndContinue(NOTICE);
            case CHASE -> anim.setAndContinue(breaking ? BREAK : RUN);
            case ATTACK -> anim.setAndContinue(ATTACK);
            case STUN -> anim.setAndContinue(HURT);
            case ENRAGE -> anim.setAndContinue(ENRAGE);
            case KILL -> anim.setAndContinue(KILL);
            case PREPARE -> anim.setAndContinue(PREPARE);
        };
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
