package com.aiplayer.mixin;

import org.java_websocket.client.DnsResolver;
import org.java_websocket.client.WebSocketClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Map;

/**
 * speech.platform.bing.com publishes both IPv4 and IPv6. On networks without a
 * working IPv6 route Java sometimes picks the AAAA record and the TTS socket
 * times out. Force the Edge TTS WebSocket to use its IPv4 address.
 */
@Mixin(targets = "io.github.whitemagic2014.tts.TTSWebsocket")
public abstract class TtsWebsocketMixin {
	@Inject(
			method = "<init>",
			at = @At(
					value = "INVOKE",
					target = "Lorg/java_websocket/client/WebSocketClient;connectBlocking()Z",
					shift = At.Shift.BEFORE))
	private void eidolon$forceIpv4(String url, Map<String, String> headers, int timeout,
			CallbackInfo callback) {
		((WebSocketClient) (Object) this).setDnsResolver(new DnsResolver() {
			@Override
			public InetAddress resolve(URI uri) throws UnknownHostException {
				InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
				for (InetAddress address : addresses) {
					if (address instanceof Inet4Address) {
						return address;
					}
				}
				return addresses.length == 0 ? InetAddress.getLoopbackAddress() : addresses[0];
			}
		});
	}
}
