package com.sados.chainmining.network;

import com.sados.chainmining.SadosChainMiningMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record ChainStatePayload(boolean active) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ChainStatePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SadosChainMiningMod.MODID, "chain_state"));

    public static final StreamCodec<ByteBuf, ChainStatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL,
                    ChainStatePayload::active,
                    ChainStatePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
