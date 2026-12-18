package com.aiplayer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * Speech-to-text through an OpenAI-compatible /audio/transcriptions endpoint
 * (for example OpenAI Whisper). The client captures 16 kHz mono PCM; this class
 * wraps it into a WAV container and uploads it as multipart/form-data.
 */
public final class SttService {
	private final AiConfig config;
	private final HttpClient http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "eidolon-stt");
		thread.setDaemon(true);
		return thread;
	});

	public SttService(AiConfig config) {
		this.config = config;
	}

	public boolean available() {
		return config.sttAvailable();
	}

	/** Asynchronously transcribes; callback gets (text, null) or (null, error). */
	public void transcribe(byte[] pcm, BiConsumer<String, String> callback) {
		executor.submit(() -> {
			try {
				String text = callApi(pcm);
				callback.accept(text, null);
			} catch (Throwable t) {
				String message = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
				callback.accept(null, trim(message, 240));
			}
		});
	}

	private String callApi(byte[] pcm) throws Exception {
		String base = config.resolvedSttApiBaseUrl();
		if (base == null || base.isBlank()) {
			throw new IllegalStateException("未配置 STT API 地址");
		}
		String key = config.resolvedSttApiKey();
		if (key.isBlank()) {
			throw new IllegalStateException("未配置 STT API Key");
		}
		String endpoint;
		if (base.endsWith("/audio/transcriptions")) {
			endpoint = base;
		} else {
			endpoint = base.replaceAll("/+$", "") + "/audio/transcriptions";
		}
		byte[] wav = pcmToWav(pcm, VoiceClipPayload.SAMPLE_RATE, 1, 16);
		String boundary = "----EidolonStt" + Long.toHexString(System.nanoTime());
		ByteArrayOutputStream body = new ByteArrayOutputStream(wav.length + 512);
		writeField(body, boundary, "model", config.resolvedSttModel());
		if (config.sttLanguage != null && !config.sttLanguage.isBlank()) {
			writeField(body, boundary, "language", config.sttLanguage.strip());
		}
		body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(("Content-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n")
				.getBytes(StandardCharsets.UTF_8));
		body.write("Content-Type: audio/wav\r\n\r\n".getBytes(StandardCharsets.UTF_8));
		body.write(wav);
		body.write("\r\n".getBytes(StandardCharsets.UTF_8));
		body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

		HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
				.timeout(Duration.ofSeconds(60))
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.header("Authorization", "Bearer " + key)
				.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
				.build();
		HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
		int status = response.statusCode();
		byte[] bytes = response.body();
		String text = bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
		if (status < 200 || status >= 300) {
			throw new IllegalStateException("HTTP " + status + ": " + trim(text, 240));
		}
		return parseText(text);
	}

	private static void writeField(ByteArrayOutputStream body, String boundary, String name, String value)
			throws Exception {
		body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n")
				.getBytes(StandardCharsets.UTF_8));
		body.write(value.getBytes(StandardCharsets.UTF_8));
		body.write("\r\n".getBytes(StandardCharsets.UTF_8));
	}

	private static String parseText(String raw) {
		String trimmed = raw == null ? "" : raw.strip();
		if (trimmed.isEmpty()) {
			return "";
		}
		try {
			JsonElement root = JsonParser.parseString(trimmed);
			if (root.isJsonObject()) {
				JsonObject obj = root.getAsJsonObject();
				if (obj.has("text") && !obj.get("text").isJsonNull()) {
					return obj.get("text").getAsString().strip();
				}
				if (obj.has("error")) {
					JsonElement error = obj.get("error");
					String message = error.isJsonObject() && error.getAsJsonObject().has("message")
							? error.getAsJsonObject().get("message").getAsString()
							: error.toString();
					throw new IllegalStateException(message);
				}
			}
		} catch (IllegalStateException e) {
			throw e;
		} catch (Exception ignored) {
			// Some providers return plain text instead of JSON.
		}
		return trimmed;
	}

	/** Wraps raw little-endian PCM in a standard RIFF/WAVE header. */
	public static byte[] pcmToWav(byte[] pcm, int sampleRate, int channels, int bitsPerSample) {
		int byteRate = sampleRate * channels * bitsPerSample / 8;
		int blockAlign = channels * bitsPerSample / 8;
		int dataSize = pcm.length;
		int riffSize = 36 + dataSize;
		ByteArrayOutputStream out = new ByteArrayOutputStream(44 + dataSize);
		writeAscii(out, "RIFF");
		writeLe32(out, riffSize);
		writeAscii(out, "WAVE");
		writeAscii(out, "fmt ");
		writeLe32(out, 16);
		writeLe16(out, 1); // PCM
		writeLe16(out, channels);
		writeLe32(out, sampleRate);
		writeLe32(out, byteRate);
		writeLe16(out, blockAlign);
		writeLe16(out, bitsPerSample);
		writeAscii(out, "data");
		writeLe32(out, dataSize);
		out.write(pcm, 0, pcm.length);
		return out.toByteArray();
	}

	private static void writeAscii(ByteArrayOutputStream out, String value) {
		for (int i = 0; i < value.length(); i++) {
			out.write(value.charAt(i) & 0xFF);
		}
	}

	private static void writeLe16(ByteArrayOutputStream out, int value) {
		out.write(value & 0xFF);
		out.write((value >> 8) & 0xFF);
	}

	private static void writeLe32(ByteArrayOutputStream out, int value) {
		out.write(value & 0xFF);
		out.write((value >> 8) & 0xFF);
		out.write((value >> 16) & 0xFF);
		out.write((value >> 24) & 0xFF);
	}

	private static String trim(String value, int max) {
		if (value == null) {
			return "";
		}
		value = value.replaceAll("\\s+", " ").strip();
		return value.length() <= max ? value : value.substring(0, max) + "...";
	}

	public void stop() {
		executor.shutdownNow();
		try {
			executor.awaitTermination(2, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
