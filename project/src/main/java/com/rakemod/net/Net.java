package com.rakemod.net;

import com.rakemod.RakeMod;
import com.rakemod.client.ClientState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

public final class Net {
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(RakeMod.ID, "main"), () -> "1", "1"::equals, "1"::equals);

    /** Состояние кровавой луны. */
    public record Moon(boolean active, float intensity, int prep) {
        static void encode(Moon m, FriendlyByteBuf b) {
            b.writeBoolean(m.active);
            b.writeFloat(m.intensity);
            b.writeVarInt(m.prep);
        }

        static Moon decode(FriendlyByteBuf b) {
            return new Moon(b.readBoolean(), b.readFloat(), b.readVarInt());
        }

        static void handle(Moon m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientState.onMoon(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** Анимация убийства: ticks = 0 означает «отпустить». */
    public record Exec(int victimId, int rakeId, int ticks) {
        static void encode(Exec m, FriendlyByteBuf b) {
            b.writeVarInt(m.victimId);
            b.writeVarInt(m.rakeId);
            b.writeVarInt(m.ticks);
        }

        static Exec decode(FriendlyByteBuf b) {
            return new Exec(b.readVarInt(), b.readVarInt(), b.readVarInt());
        }

        static void handle(Exec m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientState.onExec(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    public static void register() {
        CHANNEL.registerMessage(0, Moon.class, Moon::encode, Moon::decode, Moon::handle);
        CHANNEL.registerMessage(1, Exec.class, Exec::encode, Exec::decode, Exec::handle);
    }

    public static void toDimension(ServerLevel level, Object message) {
        CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), message);
    }

    public static void toWatchers(Entity entity, Object message) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> entity), message);
    }
}
