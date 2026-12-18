package com.aiplayer;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

import java.lang.reflect.Field;

/**
 * A connection with no socket. It keeps the vanilla {@code ServerPlayer}
 * machinery happy while never actually sending or receiving packets.
 */
public final class AiConnection extends Connection {
	public AiConnection() {
		super(PacketFlow.SERVERBOUND);
		try {
			// Field names are remapped in production, so locate the channel by
			// type instead of by name.
			for (Field field : Connection.class.getDeclaredFields()) {
				if (Channel.class.isAssignableFrom(field.getType())) {
					field.setAccessible(true);
					field.set(this, new EmbeddedChannel());
					return;
				}
			}
			throw new NoSuchFieldException("No Channel field on Connection");
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Could not initialise the fake connection channel", e);
		}
	}

	@Override
	public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
		// No client to send to.
	}

	@Override
	public void handleDisconnection() {
	}

	@Override
	public void setReadOnly() {
	}

	@Override
	public void setListenerForServerboundHandshake(PacketListener listener) {
	}

	@Override
	public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T listener) {
	}
}
