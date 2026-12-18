package com.aiplayer;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server to client: one short audio clip produced by TTS. Only players who
 * have Eidolon on the client can receive it (we check canSend first).
 *
 * <p>format: 0 = MP3 (Edge TTS / OpenAI-style API), 1 = WAV (DeepSeek TTS),
 * 2 = raw 24 kHz 16-bit mono little-endian PCM.</p>
 */
public record TtsPayload(byte[] audio, byte format) implements CustomPacketPayload {
	public static final int MAX_AUDIO_BYTES = 1_000_000;
	public static final byte FORMAT_MP3 = 0;
	public static final byte FORMAT_WAV = 1;
	public static final byte FORMAT_PCM_24K_MONO_16 = 2;

	public static final CustomPacketPayload.Type<TtsPayload> TYPE =
			new CustomPacketPayload.Type<>(Identifier.parse("eidolon:tts"));

	public static final StreamCodec<RegistryFriendlyByteBuf, TtsPayload> CODEC =
			CustomPacketPayload.codec(TtsPayload::write, TtsPayload::new);

	public TtsPayload {
		if (audio == null) {
			audio = new byte[0];
		}
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeByteArray(audio);
		buffer.writeByte(format);
	}

	private TtsPayload(RegistryFriendlyByteBuf buffer) {
		this(buffer.readByteArray(MAX_AUDIO_BYTES), buffer.readByte());
	}

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
