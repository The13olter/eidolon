package com.aiplayer;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * The vanilla listener kicks players that stop responding to keep-alives. AI
 * players never answer, so ignore the idle timeout while keeping all other
 * disconnect reasons intact.
 */
public final class AiGamePacketListener extends ServerGamePacketListenerImpl {
	public AiGamePacketListener(MinecraftServer server, net.minecraft.network.Connection connection,
			ServerPlayer player, CommonListenerCookie cookie) {
		super(server, connection, player, cookie);
	}

	@Override
	public void disconnect(Component reason) {
		if (reason != null && reason.getContents() instanceof TranslatableContents text) {
			String key = text.getKey();
			if ("multiplayer.disconnect.idling".equals(key)
					|| "multiplayer.disconnect.duplicate_login".equals(key)) {
				AiPlayerMod.LOGGER.debug("Ignoring fake-player disconnect: {}", key);
				return;
			}
		}
		super.disconnect(reason);
	}
}
