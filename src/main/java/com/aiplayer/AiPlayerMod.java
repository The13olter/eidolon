package com.aiplayer;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AiPlayerMod implements ModInitializer {
	public static final String MOD_ID = "eidolon";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static AiPlayerManager manager;

	@Override
	public void onInitialize() {
		manager = new AiPlayerManager();
		PayloadTypeRegistry.playS2C().register(TtsPayload.TYPE, TtsPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(VoiceStatePayload.TYPE, VoiceStatePayload.CODEC);
		PayloadTypeRegistry.playS2C().register(UsagePayload.TYPE, UsagePayload.CODEC);
		PayloadTypeRegistry.playC2S().register(VoiceClipPayload.TYPE, VoiceClipPayload.CODEC);

		ServerLifecycleEvents.SERVER_STARTING.register(manager::onServerStarting);
		ServerLifecycleEvents.SERVER_STARTED.register(manager::onServerStarted);
		ServerLifecycleEvents.SERVER_STOPPING.register(manager::onServerStopping);
		ServerTickEvents.START_SERVER_TICK.register(manager::onTick);
		ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) ->
				manager.onChat(sender, message.signedContent()));
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			manager.sendVoiceState(handler.getPlayer());
			manager.sendUsageState(handler.getPlayer());
		});
		ServerPlayNetworking.registerGlobalReceiver(VoiceClipPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			context.server().execute(() -> manager.onVoiceClip(player, payload.pcm()));
		});

		AiCommand.register();
		LOGGER.info("Eidolon initialized");
	}

	public static AiPlayerManager getManager() {
		return manager;
	}
}
