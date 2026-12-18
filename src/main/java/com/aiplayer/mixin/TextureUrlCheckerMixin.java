package com.aiplayer.mixin;

import com.mojang.authlib.yggdrasil.TextureUrlChecker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.net.URI;
import java.util.Locale;

/**
 * Authlib only accepts skin URLs from Mojang's own domains (minecraft.net /
 * mojang.com), so a local Eidolon skin server (http://127.0.0.1:port/skin/...)
 * is rejected before Minecraft even tries to download it.
 *
 * <p>This mixin independently allows only Eidolon-style local skin URLs whose
 * host is loopback, a private/LAN address, or the server the client is
 * currently connected to. The implementation is original; no code from
 * CustomSkinLoader (GPLv3) is used.</p>
 */
@Mixin(TextureUrlChecker.class)
public abstract class TextureUrlCheckerMixin {
	@Inject(method = "isAllowedTextureDomain", at = @At("HEAD"), cancellable = true)
	private static void eidolon$allowLocalSkinUrl(String url, CallbackInfoReturnable<Boolean> cir) {
		if (url == null) {
			return;
		}
		try {
			URI uri = new URI(url).normalize();
			String scheme = uri.getScheme();
			if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
				return;
			}
			String path = uri.getPath();
			if (path == null || !path.startsWith("/skin/")
					|| !path.toLowerCase(Locale.ROOT).endsWith(".png")) {
				return;
			}
			String host = uri.getHost();
			if (host == null) {
				return;
			}
			host = host.toLowerCase(Locale.ROOT);
			if (host.startsWith("[") && host.endsWith("]")) {
				host = host.substring(1, host.length() - 1);
			}
			if (isLocalHost(host) || isPrivateAddress(host) || isCurrentServerHost(host)) {
				cir.setReturnValue(Boolean.TRUE);
			}
		} catch (Throwable ignored) {
			// Invalid URL: keep vanilla behavior.
		}
	}

	private static boolean isLocalHost(String host) {
		return host.equals("localhost")
				|| host.endsWith(".localhost")
				|| host.endsWith(".local")
				|| (!host.contains(".") && !host.contains(":"));
	}

	private static boolean isPrivateAddress(String host) {
		if (host.equals("::1") || host.startsWith("fc") || host.startsWith("fd")
				|| host.startsWith("fe80:")) {
			return true;
		}
		String[] parts = host.split("\\.");
		if (parts.length != 4) {
			return false;
		}
		try {
			int a = Integer.parseInt(parts[0]);
			int b = Integer.parseInt(parts[1]);
			if (a == 127 || a == 10) {
				return true;
			}
			if (a == 192 && b == 168) {
				return true;
			}
			if (a == 172 && b >= 16 && b <= 31) {
				return true;
			}
			return a == 169 && b == 254;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	private static boolean isCurrentServerHost(String host) {
		try {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft == null) {
				return false;
			}
			ServerData data = minecraft.getCurrentServer();
			if (data == null || data.ip == null) {
				return false;
			}
			String server = data.ip.strip().toLowerCase(Locale.ROOT);
			if (server.startsWith("[")) {
				int end = server.indexOf(']');
				if (end > 0) {
					server = server.substring(1, end);
				}
			} else {
				int colon = server.lastIndexOf(':');
				if (colon > 0 && server.indexOf(':') == colon) {
					server = server.substring(0, colon);
				}
			}
			return server.equals(host);
		} catch (Throwable ignored) {
			return false;
		}
	}
}
