package com.aiplayer;

import com.google.gson.JsonObject;
import io.github.whitemagic2014.tts.TTSVoice;
import io.github.whitemagic2014.tts.bean.Voice;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Text-to-speech. By default an OpenAI-compatible speech API is used with the
 * same endpoint/key as the language model (or a dedicated TTS API configured in
 * api.txt). If no TTS API is available, or the API does not support speech, it
 * falls back to Microsoft Edge Neural TTS. Both paths are cloud based, CPU-light,
 * need no GPU, and produce MP3 that clients with Eidolon installed can play.
 */
public final class TtsService {
	/** Selected Edge Neural voices (all support Chinese/English well). */
	public static final List<String> YOUNG_VOICES = List.of(
			"zh-CN-YunyangNeural", "zh-CN-YunxiNeural", "zh-CN-XiaoxiaoNeural",
			"zh-CN-YunjianNeural", "zh-CN-XiaoyiNeural",
			"en-US-BrianNeural", "en-US-AvaNeural",
			"en-US-AndrewNeural", "en-US-EmmaNeural");

	/** Common OpenAI-compatible /audio/speech voices. */
	public static final List<String> API_VOICES = List.of(
			"alloy", "ash", "ballad", "coral", "echo", "fable",
			"marin", "nova", "onyx", "sage", "shimmer", "verse", "cedar");

	/** DeepSeek native TTS (/tools/tts) voice ids. */
	public static final List<String> DEEPSEEK_VOICES = List.of("stella", "tide");

	private final AiPlayerManager manager;
	private final AiConfig config;
	private final HttpClient http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "eidolon-tts");
		thread.setDaemon(true);
		return thread;
	});

	/** After an API failure, skip the API for a while and use Edge directly. */
	private volatile long apiCooldownUntil;
	private volatile String apiCooldownReason = "";

	public TtsService(AiPlayerManager manager, AiConfig config) {
		this.manager = manager;
		this.config = config;
	}

	public void speak(String text) {
		speak(text, false);
	}

	/** Synthesizes even if no client is listening; used by /ai voice test. */
	public void test(String text) {
		speak(text, true);
	}

	private void speak(String text, boolean force) {
		if (!config.ttsEnabled || text == null || text.isBlank() || manager.server() == null) {
			return;
		}
		if (!force && !hasReceiver()) {
			return;
		}
		String clean = text.replace('\n', ' ').replace('\r', ' ').strip();
		if (clean.length() > 240) {
			clean = clean.substring(0, 240);
		}
		String spoken = clean;
		executor.submit(() -> synthesizeAndSend(spoken));
	}

	private boolean hasReceiver() {
		MinecraftServer server = manager.server();
		if (server == null) {
			return false;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (ServerPlayNetworking.canSend(player, TtsPayload.TYPE)) {
				return true;
			}
		}
		return false;
	}

	private void synthesizeAndSend(String text) {
		// 1) API TTS when configured and not force-disabled / cooling down.
		if (shouldTryApi()) {
			try {
				String voice = resolveApiVoice();
				AudioClip clip = synthesizeViaApi(text, voice);
				if (clip.data().length > 0) {
					AiPlayerMod.LOGGER.info("TTS synthesized {} bytes via API ({} / {} / format {})",
							clip.data().length, config.isDeepSeekTtsStyle() ? "deepseek-tts" : "openai-speech",
							voice, clip.format());
					apiCooldownReason = "";
					deliver(clip.data(), clip.format());
					return;
				}
			} catch (Throwable t) {
				String reason = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
				long cooldown = 60_000L;
				if (reason.contains("HTTP 404") || reason.contains("HTTP 405") || reason.contains("HTTP 501")) {
					cooldown = 10 * 60_000L;
				} else if (reason.contains("HTTP 400") || reason.contains("HTTP 422")) {
					cooldown = 5 * 60_000L;
				} else if (reason.contains("HTTP 401") || reason.contains("HTTP 403")) {
					cooldown = 5 * 60_000L;
				}
				apiCooldownUntil = System.currentTimeMillis() + cooldown;
				apiCooldownReason = trim(reason, 160);
				AiPlayerMod.LOGGER.warn("API TTS failed ({}), using Edge TTS for {}s: {}",
						config.resolvedTtsModel(), cooldown / 1000, apiCooldownReason);
			}
		}

		// 2) Edge Neural TTS fallback / default.
		try {
			String voiceName = resolveVoice(text);
			Voice voice = findVoice(voiceName);
			if (voice == null) {
				AiPlayerMod.LOGGER.warn("Unknown TTS voice {}, falling back", voiceName);
				voice = findVoice(defaultVoice(isChinese(text)));
			}
			if (voice == null) {
				return;
			}
			Voice requestedVoice = voice;
			voice = edgeVoiceForText(voice, text);
			byte[] audio = EdgeTtsClient.synthesize(voice, text, "+0Hz",
					percent(config.ttsRate), percent(config.ttsVolume), 30_000);
			if (audio.length == 0) {
				AiPlayerMod.LOGGER.warn("Edge TTS returned no audio for voice {}", voice.getShortName());
				return;
			}
			AiPlayerMod.LOGGER.info("TTS synthesized {} bytes with Edge voice {}{}", audio.length,
					voice.getShortName(),
					voice.getShortName().equalsIgnoreCase(requestedVoice.getShortName())
							? "" : " (requested " + requestedVoice.getShortName() + ")");
			deliver(audio, TtsPayload.FORMAT_MP3);
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.warn("TTS failed: {}", t.getMessage());
		}
	}

	private boolean shouldTryApi() {
		if ("edge".equals(config.ttsProvider)) {
			return false;
		}
		if (!config.ttsApiConfigured()) {
			return false;
		}
		return System.currentTimeMillis() >= apiCooldownUntil;
	}

	private AudioClip synthesizeViaApi(String text, String voice) throws Exception {
		String base = config.resolvedTtsApiBaseUrl();
		boolean deepSeek = config.isDeepSeekTtsStyle();
		String endpoint;
		JsonObject body = new JsonObject();
		if (deepSeek) {
			if (base.endsWith("/tools/tts")) {
				endpoint = base;
			} else {
				endpoint = base.replaceAll("/+$", "") + "/tools/tts";
			}
			body.addProperty("text", text);
			body.addProperty("voice_id", voice);
			body.addProperty("format", "wav");
			body.addProperty("filter_markdown", true);
		} else {
			if (base.endsWith("/audio/speech")) {
				endpoint = base;
			} else {
				endpoint = base.replaceAll("/+$", "") + "/audio/speech";
			}
			body.addProperty("model", config.resolvedTtsModel());
			body.addProperty("input", text);
			body.addProperty("voice", voice);
			body.addProperty("response_format", "mp3");
			double speed = Math.clamp(1.0 + config.ttsRate / 100.0, 0.5, 2.0);
			if (Math.abs(speed - 1.0) > 0.001) {
				body.addProperty("speed", speed);
			}
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
				.timeout(Duration.ofSeconds(45))
				.header("Content-Type", "application/json; charset=utf-8")
				.header("Authorization", "Bearer " + config.resolvedTtsApiKey())
				.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
				.build();
		HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
		int status = response.statusCode();
		byte[] bytes = response.body();
		if (status < 200 || status >= 300) {
			String errorText = bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
			throw new IllegalStateException("HTTP " + status + ": " + trim(errorText, 240));
		}
		if (bytes == null || bytes.length == 0) {
			throw new IllegalStateException("empty audio response");
		}
		String contentType = response.headers().firstValue("Content-Type").orElse("")
				.toLowerCase(Locale.ROOT);
		if (contentType.contains("json") || contentType.contains("text/")) {
			throw new IllegalStateException("unexpected response: "
					+ trim(new String(bytes, StandardCharsets.UTF_8), 200));
		}
		if (bytes.length > TtsPayload.MAX_AUDIO_BYTES) {
			throw new IllegalStateException("audio too large: " + bytes.length);
		}
		byte format = TtsPayload.FORMAT_MP3;
		if (deepSeek) {
			// DeepSeek /tools/tts returns WAV by default (audio/wav).
			if (contentType.contains("wav") || contentType.contains("wave") || isRiffWave(bytes)) {
				format = TtsPayload.FORMAT_WAV;
			} else if (contentType.contains("pcm") || contentType.contains("octet-stream")) {
				format = TtsPayload.FORMAT_PCM_24K_MONO_16;
			} else {
				format = TtsPayload.FORMAT_WAV;
			}
		}
		return new AudioClip(bytes, format);
	}

	private static boolean isRiffWave(byte[] data) {
		return data.length >= 12
				&& data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
				&& data[8] == 'W' && data[9] == 'A' && data[10] == 'V' && data[11] == 'E';
	}

	private void deliver(byte[] audio, byte format) {
		MinecraftServer server = manager.server();
		if (server == null) {
			return;
		}
		server.execute(() -> sendAudio(audio, format));
	}

	private void sendAudio(byte[] audio, byte format) {
		MinecraftServer server = manager.server();
		if (server == null) {
			return;
		}
		TtsPayload payload = new TtsPayload(audio, format);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			try {
				if (ServerPlayNetworking.canSend(player, TtsPayload.TYPE)) {
					ServerPlayNetworking.send(player, payload);
				}
			} catch (Throwable t) {
				AiPlayerMod.LOGGER.debug("Could not send TTS to {}", player.getGameProfile().name(), t);
			}
		}
	}

	/** Edge voice: fixed if set, otherwise skin gender + message language. */
	public String resolveVoice(String text) {
		if (config.ttsVoice != null && !config.ttsVoice.isBlank()) {
			return config.ttsVoice.strip();
		}
		boolean chinese = isChinese(text);
		boolean male = manager.isMaleVoice();
		if (chinese) {
			return male ? config.ttsMaleVoiceZh : config.ttsFemaleVoiceZh;
		}
		return male ? config.ttsMaleVoiceEn : config.ttsFemaleVoiceEn;
	}

	/** API voice: fixed if set, otherwise skin gender. */
	public String resolveApiVoice() {
		String fixed = config.ttsApiVoice == null ? "" : config.ttsApiVoice.strip();
		if (config.isDeepSeekTtsStyle()) {
			String lower = fixed.toLowerCase(Locale.ROOT);
			if (DEEPSEEK_VOICES.contains(lower)) {
				return lower;
			}
			// DeepSeek native TTS only offers stella (female) and tide (male).
			return manager.isMaleVoice() ? "tide" : "stella";
		}
		if (!fixed.isBlank()) {
			return fixed;
		}
		return manager.isMaleVoice() ? config.ttsApiMaleVoice : config.ttsApiFemaleVoice;
	}

	public String autoVoice(boolean chinese) {
		boolean male = manager.isMaleVoice();
		if (chinese) {
			return male ? config.ttsMaleVoiceZh : config.ttsFemaleVoiceZh;
		}
		return male ? config.ttsMaleVoiceEn : config.ttsFemaleVoiceEn;
	}

	public String defaultVoice(boolean chinese) {
		return autoVoice(chinese);
	}

	public static boolean isChinese(String text) {
		if (text == null) {
			return false;
		}
		return text.codePoints().anyMatch(cp ->
				Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
						|| (cp >= 0x3040 && cp <= 0x30FF));
	}

	public static boolean isKnownVoice(String name) {
		if (name == null || name.isBlank()) {
			return false;
		}
		return findVoiceStatic(name) != null;
	}

	private static Voice findVoiceStatic(String name) {
		try {
			for (Voice voice : TTSVoice.provides()) {
				if (voice.getShortName() != null && voice.getShortName().equalsIgnoreCase(name)) {
					return voice;
				}
			}
		} catch (Throwable ignored) {
		}
		return null;
	}

	/**
	 * Edge's standard en-US voices only synthesize English (Chinese text makes
	 * Edge return an empty audio frame). Edge also ships multilingual versions
	 * of the same voices (AndrewMultilingualNeural, AvaMultilingualNeural, ...)
	 * that keep the English voice identity while speaking Chinese too. Chinese
	 * voices already read English natively, so only Chinese text with a
	 * non-Chinese voice needs the multilingual counterpart.
	 */
	private static Voice edgeVoiceForText(Voice requested, String text) {
		if (requested == null || !isChinese(text)) {
			return requested;
		}
		String shortName = requested.getShortName() == null ? "" : requested.getShortName();
		String lower = shortName.toLowerCase(Locale.ROOT);
		if (lower.startsWith("zh-") || lower.contains("multilingual")) {
			return requested;
		}
		if (shortName.endsWith("Neural")) {
			String candidateName = shortName.substring(0, shortName.length() - "Neural".length())
					+ "MultilingualNeural";
			Voice sameName = findVoice(candidateName);
			if (sameName != null) {
				return sameName;
			}
		}
		boolean male = requested.getGender() != null && requested.getGender().equalsIgnoreCase("Male");
		Voice multilingual = findVoice(male
				? "en-US-AndrewMultilingualNeural"
				: "en-US-AvaMultilingualNeural");
		return multilingual != null ? multilingual : requested;
	}

	private static Voice findVoice(String name) {
		return findVoiceStatic(name);
	}

	private static String percent(int value) {
		return (value >= 0 ? "+" : "") + value + "%";
	}

	private String providerStatus() {
		String mode = config.ttsProvider;
		if ("edge".equals(mode)) {
			return "强制 Edge TTS";
		}
		if (!config.ttsApiConfigured()) {
			return "auto → 未配置 TTS API（tts_api_key 为空），使用默认 Edge TTS";
		}
		String source = "独立 TTS API";
		String api = source + "（" + (config.isDeepSeekTtsStyle()
				? "DeepSeek /tools/tts"
				: "OpenAI /audio/speech · " + config.resolvedTtsModel())
				+ " · " + config.resolvedTtsApiBaseUrl() + "）";
		if (System.currentTimeMillis() < apiCooldownUntil) {
			return "auto → API 暂时不可用，已改用 Edge TTS（" + apiCooldownReason + "）";
		}
		if ("api".equals(mode)) {
			return "优先 API：" + api + "（失败时仍会自动改用 Edge TTS）";
		}
		return "auto → 优先 API：" + api + "（不支持时自动改用 Edge TTS）";
	}

	public String voiceInfo() {
		String edgeAutoZh = autoVoice(true);
		String edgeAutoEn = autoVoice(false);
		String edgeCurrent = config.ttsVoice == null || config.ttsVoice.isBlank()
				? "自动（中文 " + edgeAutoZh + " / English " + edgeAutoEn + "）"
				: config.ttsVoice;
		boolean deepSeek = config.isDeepSeekTtsStyle();
		String fixedApi = config.ttsApiVoice == null ? "" : config.ttsApiVoice.strip();
		String apiCurrent;
		if (!fixedApi.isEmpty() && (!deepSeek || DEEPSEEK_VOICES.contains(fixedApi.toLowerCase(Locale.ROOT)))) {
			apiCurrent = fixedApi;
		} else if (deepSeek) {
			apiCurrent = "自动（男 tide / 女 stella）";
		} else {
			apiCurrent = "自动（男 " + config.ttsApiMaleVoice + " / 女 " + config.ttsApiFemaleVoice + "）";
		}
		String apiVoices = deepSeek ? String.join(", ", DEEPSEEK_VOICES) : String.join(", ", API_VOICES);
		return "TTS: " + (config.ttsEnabled ? "开启" : "关闭")
				+ "\n通道: " + providerStatus()
				+ "\nAPI 音色: " + apiCurrent
				+ "\nEdge 音色: " + edgeCurrent
				+ "\n皮肤模型: " + (manager.isMaleVoice() ? "Steve/classic（男声）" : "Alex/slim（女声）")
				+ "\nAPI 可选音色: " + apiVoices
				+ "\nEdge 可选音色: " + String.join(", ", YOUNG_VOICES)
				+ "\n切换: /ai voice set <音色>（Edge 音色名带 Neural；DeepSeek 音色 stella/tide；OpenAI 音色如 alloy）"
				+ "\n自动: /ai voice auto；通道: /ai voice provider auto|api|edge；试听: /ai voice test";
	}

	public String setVoice(String name) {
		if (name == null || name.isBlank()) {
			return "用法: /ai voice set <音色>，或 /ai voice auto";
		}
		String cleaned = name.strip();
		String edgeCandidate = cleaned.toLowerCase(Locale.ROOT).endsWith("neural")
				? cleaned
				: cleaned + "Neural";
		boolean edgeLike = cleaned.toLowerCase(Locale.ROOT).endsWith("neural")
				|| cleaned.contains("-");
		if (isKnownVoice(edgeCandidate) || edgeLike) {
			if (!isKnownVoice(edgeCandidate)) {
				return "未知 Edge 音色: " + name + "。可用: " + String.join(", ", YOUNG_VOICES);
			}
			config.ttsVoice = edgeCandidate;
			config.save();
			return "Edge TTS 音色已设为 " + edgeCandidate + "（下一条消息生效）";
		}
		if (!cleaned.matches("[A-Za-z0-9_.-]{1,40}")) {
			return "音色名不合法: " + name + "。DeepSeek 音色: stella / tide；Edge 音色例如 zh-CN-XiaoyiNeural";
		}
		String lower = cleaned.toLowerCase(Locale.ROOT);
		if (config.isDeepSeekTtsStyle() && !DEEPSEEK_VOICES.contains(lower)) {
			return "当前是 DeepSeek TTS，只支持两个音色: stella（女声）、tide（男声）。"
					+ "请用 /ai voice set stella 或 /ai voice set tide。"
					+ "（想用 OpenAI 风格音色，请在 api.txt 设置 tts_api_style=openai 或换 tts_api_base）";
		}
		config.ttsApiVoice = lower;
		config.save();
		apiCooldownUntil = 0;
		return "API TTS 音色已设为 " + config.ttsApiVoice + "（下一条消息生效；使用 API TTS 时有效。"
				+ "当前通道: " + providerStatus() + "）";
	}

	public String setAuto() {
		config.ttsVoice = "";
		config.ttsApiVoice = "";
		config.save();
		String apiAuto = config.isDeepSeekTtsStyle()
				? "DeepSeek 男 tide / 女 stella"
				: "OpenAI 男 " + config.ttsApiMaleVoice + " / 女 " + config.ttsApiFemaleVoice;
		return "TTS 音色已设为自动：Steve 男声 / Alex 女声（API: " + apiAuto
				+ "；Edge 按中英文自动选择）";
	}

	public String setProvider(String raw) {
		if (raw == null || raw.isBlank()) {
			return "用法: /ai voice provider <auto|api|edge>";
		}
		String value = raw.strip().toLowerCase(Locale.ROOT);
		if (!value.equals("auto") && !value.equals("api") && !value.equals("edge")) {
			return "未知通道: " + raw + "（可用: auto / api / edge）";
		}
		config.ttsProvider = value;
		config.save();
		apiCooldownUntil = 0;
		apiCooldownReason = "";
		return switch (value) {
			case "edge" -> "TTS 通道已设为 Edge TTS";
			case "api" -> "TTS 通道已设为 API（优先 " + (config.isDeepSeekTtsStyle()
					? "DeepSeek /tools/tts" : "OpenAI /audio/speech · " + config.resolvedTtsModel())
					+ " @ " + config.resolvedTtsApiBaseUrl() + "；失败时仍会自动改用 Edge TTS）";
			default -> "TTS 通道已设为自动（有可用 API 就优先 API，否则 Edge TTS）";
		};
	}

	public String setEnabled(boolean enabled) {
		config.ttsEnabled = enabled;
		config.save();
		return enabled ? "TTS 已开启" : "TTS 已关闭";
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

	private record AudioClip(byte[] data, byte format) {
	}
}
