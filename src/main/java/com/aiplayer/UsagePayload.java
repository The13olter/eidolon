package com.aiplayer;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server to client: cumulative token usage and cost summary for the F3 debug
 * screen. Clients without Eidolon simply do not receive it.
 */
public record UsagePayload(long requests, long promptTokens, long cacheHitTokens, long cacheMissTokens,
		long completionTokens, long totalTokens, double costUsd, double usdToCny,
		String currency, String model, boolean localModel) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<UsagePayload> TYPE =
			new CustomPacketPayload.Type<>(Identifier.parse("eidolon:usage"));

	public static final StreamCodec<RegistryFriendlyByteBuf, UsagePayload> CODEC =
			CustomPacketPayload.codec(UsagePayload::write, UsagePayload::new);

	public UsagePayload {
		currency = currency == null ? "auto" : currency;
		model = model == null ? "" : model;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeLong(requests);
		buffer.writeLong(promptTokens);
		buffer.writeLong(cacheHitTokens);
		buffer.writeLong(cacheMissTokens);
		buffer.writeLong(completionTokens);
		buffer.writeLong(totalTokens);
		buffer.writeDouble(costUsd);
		buffer.writeDouble(usdToCny);
		buffer.writeUtf(currency, 16);
		buffer.writeUtf(model, 64);
		buffer.writeBoolean(localModel);
	}

	private UsagePayload(RegistryFriendlyByteBuf buffer) {
		this(buffer.readLong(), buffer.readLong(), buffer.readLong(), buffer.readLong(),
				buffer.readLong(), buffer.readLong(), buffer.readDouble(), buffer.readDouble(),
				buffer.readUtf(16), buffer.readUtf(64), buffer.readBoolean());
	}

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
