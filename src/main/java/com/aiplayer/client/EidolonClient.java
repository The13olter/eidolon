package com.aiplayer.client;

import com.aiplayer.AiPlayerMod;
import com.aiplayer.TtsPayload;
import com.aiplayer.UsagePayload;
import com.aiplayer.VoiceStatePayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

public final class EidolonClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(TtsPayload.TYPE, (payload, context) ->
				context.client().execute(() -> TtsAudioPlayer.play(payload.audio(), payload.format())));
		ClientPlayNetworking.registerGlobalReceiver(VoiceStatePayload.TYPE, (payload, context) ->
				context.client().execute(() -> VoiceInput.setServerEnabled(payload.enabled())));
		ClientPlayNetworking.registerGlobalReceiver(UsagePayload.TYPE, (payload, context) ->
				context.client().execute(() -> ClientUsage.update(payload)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
				client.execute(() -> {
					VoiceInput.setServerEnabled(false);
					ClientUsage.reset();
				}));

		KeyMapping muteKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.eidolon.voice_mute",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_M,
				KeyMapping.Category.MISC));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (muteKey.consumeClick()) {
				boolean muted = VoiceInput.toggleMute();
				if (client.player != null) {
					client.player.displayClientMessage(
							Component.literal(muted ? "您已静音" : "已取消静音")
									.withStyle(muted ? ChatFormatting.RED : ChatFormatting.GREEN),
							false);
				}
			}
		});
		AiPlayerMod.LOGGER.info("Eidolon TTS and voice input client receivers ready");
	}
}
