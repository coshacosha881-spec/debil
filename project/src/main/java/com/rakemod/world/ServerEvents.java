package com.rakemod.world;

import com.rakemod.RakeMod;
import com.rakemod.entity.RakeEntity;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RakeMod.ID)
public final class ServerEvents {
    private static final float SPAWN_CHANCE = 0.04F;       // раз в 10 секунд на игрока
    private static final float BLOOD_SPAWN_CHANCE = 0.25F;

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.level instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        BloodMoon.get(level).tick(level);
        if (level.getGameTime() % 200 == 0) spawnRake(level);
    }

    private static void spawnRake(ServerLevel level) {
        long time = level.getDayTime() % 24000L;
        if (time < 13000L || time > 22500L || level.getDifficulty() == Difficulty.PEACEFUL) return;
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        float chance = BloodMoon.get(level).isActive() ? BLOOD_SPAWN_CHANCE : SPAWN_CHANCE;

        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || level.random.nextFloat() > chance) continue;
            if (!level.getEntitiesOfClass(RakeEntity.class, player.getBoundingBox().inflate(96)).isEmpty()) continue;
            for (int attempt = 0; attempt < 10; attempt++) {
                double angle = level.random.nextDouble() * Math.PI * 2;
                double dist = 30 + level.random.nextInt(20);
                int x = Mth.floor(player.getX() + Math.cos(angle) * dist);
                int z = Mth.floor(player.getZ() + Math.sin(angle) * dist);
                if (!level.hasChunkAt(new BlockPos(x, player.getBlockY(), z))) continue;
                BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (level.getBrightness(LightLayer.BLOCK, pos) > 7 || !level.getFluidState(pos.below()).isEmpty()) continue;
                if (!level.noCollision(RakeMod.RAKE.get().getAABB(x + 0.5, pos.getY(), z + 0.5))) continue;
                RakeEntity rake = RakeMod.RAKE.get().spawn(level, pos, MobSpawnType.EVENT);
                if (rake != null) rake.setNatural(true);
                break;
            }
        }
    }

    /** Смертельный удар когтями превращается в анимацию убийства. */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer player
                && e.getSource().is(RakeMod.CLAW)
                && e.getSource().getEntity() instanceof RakeEntity rake
                && rake.canExecute()
                && !RakeEntity.EXECUTING.contains(player.getUUID())) {
            e.setCanceled(true);
            player.setHealth(1.0F);
            rake.startExecution(player);
        }
    }

    @SubscribeEvent
    public static void onAttacked(LivingAttackEvent e) {
        if (e.getEntity() instanceof ServerPlayer player
                && RakeEntity.EXECUTING.contains(player.getUUID())
                && !e.getSource().is(RakeMod.EXECUTION)
                && !e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerAttack(AttackEntityEvent e) {
        if (RakeEntity.EXECUTING.contains(e.getEntity().getUUID())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent e) {
        RakeEntity.EXECUTING.clear();
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("bloodmoon")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("start").executes(c -> moonCommand(c.getSource(), true)))
                .then(Commands.literal("stop").executes(c -> moonCommand(c.getSource(), false))));
    }

    private static int moonCommand(CommandSourceStack source, boolean start) {
        ServerLevel level = source.getServer().overworld();
        if (start) BloodMoon.get(level).forceStart(level);
        else BloodMoon.get(level).stop();
        source.sendSuccess(() -> Component.literal(start ? "Кровавая ночь началась" : "Кровавая ночь закончилась"), true);
        return 1;
    }
}
