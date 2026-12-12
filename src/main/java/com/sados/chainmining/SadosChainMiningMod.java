package com.sados.chainmining;

import com.sados.chainmining.network.ChainStatePayload;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@Mod(SadosChainMiningMod.MODID)
public class SadosChainMiningMod {
    public static final String MODID = "sadoschainmining";

    public SadosChainMiningMod(IEventBus modEventBus) {
        modEventBus.addListener(this::registerPayloads);
        NeoForge.EVENT_BUS.register(new ChainMiningHandler());
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(
                ChainStatePayload.TYPE,
                ChainStatePayload.STREAM_CODEC,
                (payload, context) -> ChainMiningHandler.setPlayerActive(context.player().getUUID(), payload.active())
        );
    }
}
