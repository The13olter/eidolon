package com.aiplayer;

import io.github.whitemagic2014.tts.TTS;
import io.github.whitemagic2014.tts.bean.Voice;
import org.java_websocket.client.DnsResolver;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ServerHandshake;

import java.io.ByteArrayOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Minimal Edge Read Aloud client. The tts-edge-java streaming helper appends
 * every WebSocket binary message as-is, including its "Path:audio" header;
 * those header bytes end up in the MP3 stream and make JLayer output loud
 * static. This client parses the 2-byte big-endian header length and strips the
 * header from every binary frame, keeping only real audio payload.
 */
final class EdgeTtsClient {
	private static final String ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold";
	private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
			+ "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0";
	private static final String OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3";

	private EdgeTtsClient() {
	}

	/**
	 * Synthesizes text with Edge Neural TTS and returns raw MP3 bytes. Returns
	 * an empty array when the service accepted the request but produced no audio
	 * (for example an English voice given Chinese text).
	 */
	static byte[] synthesize(Voice voice, String text, String pitch, String rate, String volume,
			int timeoutMs) throws Exception {
		if (voice == null) {
			throw new IllegalArgumentException("voice is null");
		}
		String clean = cleanText(text);
		if (clean.isBlank()) {
			throw new IllegalArgumentException("text is blank");
		}
		String url;
		try {
			url = TTS.createSecMSGEC();
		} catch (Throwable t) {
			throw new IllegalStateException("无法生成 Edge TTS 令牌: " + t.getMessage(), t);
		}
		Map<String, String> headers = new HashMap<>();
		headers.put("Origin", ORIGIN);
		headers.put("Pragma", "no-cache");
		headers.put("Cache-Control", "no-cache");
		headers.put("User-Agent", USER_AGENT);
		headers.put("Accept-Encoding", "gzip, deflate, br, zstd");
		headers.put("Accept-Language", "en-US,en;q=0.9");

		String timestamp = timestamp();
		String requestId = UUID.randomUUID().toString().replace("-", "");
		Session session = new Session(URI.create(url), headers, Math.max(3000, timeoutMs));
		session.setDnsResolver(new DnsResolver() {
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
		try {
			if (!session.connectBlocking(Math.max(3000, timeoutMs), TimeUnit.MILLISECONDS)) {
				throw new IllegalStateException("无法连接 Edge TTS");
			}
			session.send(speechConfig(timestamp));
			session.send(ssmlRequest(timestamp, requestId, voice, pitch, rate, volume, clean));
			boolean finished = session.await(timeoutMs);
			if (session.error != null && session.audio().length == 0) {
				throw new IllegalStateException("Edge TTS 连接失败: " + session.error.getMessage(), session.error);
			}
			if (!finished) {
				throw new IllegalStateException("Edge TTS 超时");
			}
			return session.audio();
		} finally {
			try {
				session.close();
			} catch (Throwable ignored) {
			}
		}
	}

	private static String timestamp() {
		return new SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT'Z (zzzz)", Locale.US).format(new Date());
	}

	private static String speechConfig(String timestamp) {
		return "X-Timestamp:" + timestamp
				+ "\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n"
				+ "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{"
				+ "\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},"
				+ "\"outputFormat\":\"" + OUTPUT_FORMAT + "\"}}}}\n";
	}

	private static String ssmlRequest(String timestamp, String requestId, Voice voice,
			String pitch, String rate, String volume, String text) {
		String locale = voice.getLocale() == null || voice.getLocale().isBlank() ? "en-US" : voice.getLocale();
		String ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='"
				+ escapeXml(locale) + "'><voice name='" + escapeXml(voice.getName()) + "'>"
				+ "<prosody pitch='" + escapeXml(pitch) + "' rate='" + escapeXml(rate)
				+ "' volume='" + escapeXml(volume) + "'>"
				+ escapeXml(text) + "</prosody></voice></speak>";
		return "X-RequestId:" + requestId
				+ "\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:" + timestamp
				+ "Z\r\nPath:ssml\r\n\r\n" + ssml;
	}

	private static String cleanText(String text) {
		if (text == null) {
			return "";
		}
		StringBuilder sb = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c <= 8 || (c >= 11 && c <= 12) || (c >= 14 && c <= 31)) {
				sb.append(' ');
			} else {
				sb.append(c);
			}
		}
		return sb.toString().strip();
	}

	private static String escapeXml(String value) {
		if (value == null) {
			return "";
		}
		StringBuilder sb = new StringBuilder(value.length());
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
				case '&' -> sb.append("&amp;");
				case '<' -> sb.append("&lt;");
				case '>' -> sb.append("&gt;");
				case '"' -> sb.append("&quot;");
				case '\'' -> sb.append("&apos;");
				default -> sb.append(c);
			}
		}
		return sb.toString();
	}

	/**
	 * Returns the offset where audio data starts inside an Edge binary frame.
	 * Returns data.length when the frame carries no audio (metadata or a
	 * header-only empty frame).
	 */
	static int audioPayloadOffset(byte[] data) {
		if (data == null || data.length < 2) {
			return data == null ? 0 : data.length;
		}
		int headerLength = ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
		if (headerLength > 0 && 2 + headerLength <= data.length) {
			String header = new String(data, 2, headerLength, StandardCharsets.ISO_8859_1);
			boolean audioPath = header.contains("Path:audio\r\n") || header.contains("Path:audio\n")
					|| header.endsWith("Path:audio") || header.contains("Content-Type:audio/");
			return audioPath ? 2 + headerLength : data.length;
		}
		// Fallback for unexpected framing: skip a textual header if present.
		int headerEnd = indexOf(data, new byte[]{'\r', '\n', '\r', '\n'}, 0);
		if (headerEnd >= 0 && headerEnd < 2048) {
			String header = new String(data, 0, headerEnd, StandardCharsets.ISO_8859_1);
			if (header.contains("Path:audio")) {
				return headerEnd + 4;
			}
		}
		return data.length;
	}

	private static int indexOf(byte[] data, byte[] needle, int from) {
		outer:
		for (int i = from; i <= data.length - needle.length; i++) {
			for (int j = 0; j < needle.length; j++) {
				if (data[i + j] != needle[j]) {
					continue outer;
				}
			}
			return i;
		}
		return -1;
	}

	private static final class Session extends WebSocketClient {
		private final ByteArrayOutputStream audio = new ByteArrayOutputStream();
		private final CountDownLatch finished = new CountDownLatch(1);
		private volatile Exception error;

		Session(URI uri, Map<String, String> headers, int connectTimeoutMs) {
			super(uri, new Draft_6455(), headers, connectTimeoutMs);
		}

		@Override
		public void onOpen(ServerHandshake handshake) {
		}

		@Override
		public void onMessage(String message) {
			if (message == null) {
				return;
			}
			if (message.contains("Path:turn.end")) {
				finished.countDown();
				try {
					close();
				} catch (Throwable ignored) {
				}
			}
		}

		@Override
		public void onMessage(ByteBuffer bytes) {
			if (bytes == null || !bytes.hasRemaining()) {
				return;
			}
			byte[] data = new byte[bytes.remaining()];
			bytes.get(data);
			int offset = audioPayloadOffset(data);
			if (offset < data.length) {
				synchronized (audio) {
					audio.write(data, offset, data.length - offset);
				}
			}
		}

		@Override
		public void onClose(int code, String reason, boolean remote) {
			finished.countDown();
		}

		@Override
		public void onError(Exception ex) {
			error = ex;
			finished.countDown();
		}

		boolean await(int timeoutMs) throws InterruptedException {
			return finished.await(Math.max(1000, timeoutMs), TimeUnit.MILLISECONDS);
		}

		byte[] audio() {
			synchronized (audio) {
				return audio.toByteArray();
			}
		}
	}
}
