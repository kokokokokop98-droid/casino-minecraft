package com.example.casino;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public class Net {
    public record Action(String name, long amount, String arg) implements CustomPacketPayload {
        public static final Type<Action> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CasinoMod.ID, "action"));
        public static final StreamCodec<ByteBuf, Action> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Action::name,
                ByteBufCodecs.VAR_LONG, Action::amount,
                ByteBufCodecs.STRING_UTF8, Action::arg,
                Action::new);

        @Override
        public Type<Action> type() { return TYPE; }
    }

    public record State(CompoundTag data) implements CustomPacketPayload {
        public static final Type<State> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CasinoMod.ID, "state"));
        public static final StreamCodec<ByteBuf, State> CODEC =
                ByteBufCodecs.COMPOUND_TAG.map(State::new, State::data);

        @Override
        public Type<State> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToServer(Action.TYPE, Action.CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) Games.handle(sp, p);
        });
        r.playToClient(State.TYPE, State.CODEC, (p, ctx) -> CasinoScreen.receive(p.data()));
    }
}
