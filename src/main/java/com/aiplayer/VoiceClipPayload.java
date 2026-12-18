package com.aiplayer;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client to server: a short speech clip captured from the player's microphone.
 * Audio is raw 16 kHz, 16-bit signed, mono, little-endian PCM.
 */
public record VoiceClipPayload(byte[] pcm) implements CustomPacketPayload {
	public static final int MAX_PCM_BYTES = 1_000_000;
	public static final int SAMPLE_RATE = 16000;

	public static final CustomPacketPayload.Type<VoiceClipPayload> TYPE =
			new CustomPacketPayload.Type<>(Identifier.parse("eidolon:voice_clip"));

	public static final StreamCodec<RegistryFriendlyByteBuf, VoiceClipPayload> CODEC =
			CustomPacketPayload.codec(VoiceClipPayload::write, VoiceClipPayload::new);

	public VoiceClipPayload {
		if (pcm == null) {
			pcm = new byte[0];
		}
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeByteArray(pcm);
	}

	private VoiceClipPayload(RegistryFriendlyByteBuf buffer) {
		this(buffer.readByteArray(MAX_PCM_BYTES));
	}

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
