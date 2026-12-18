package com.aiplayer;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server to client: whether speech recognition is available with the current
 * configuration. When false the client does not open the microphone at all.
 */
public record VoiceStatePayload(boolean enabled) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<VoiceStatePayload> TYPE =
			new CustomPacketPayload.Type<>(Identifier.parse("eidolon:voice_state"));

	public static final StreamCodec<RegistryFriendlyByteBuf, VoiceStatePayload> CODEC =
			CustomPacketPayload.codec(VoiceStatePayload::write, VoiceStatePayload::new);

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeBoolean(enabled);
	}

	private VoiceStatePayload(RegistryFriendlyByteBuf buffer) {
		this(buffer.readBoolean());
	}

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
