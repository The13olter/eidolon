package com.aiplayer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.GameType;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Configuration for the AI player.
 *
 * <p>Advanced options live in {@code config/aiplayer.json}. The beginner-friendly
 * API settings live in {@code config/aiplayer/api.txt}; that file is enough for
 * a normal user and is created automatically.</p>
 */
public final class AiConfig {
	private static final Gson GSON = new GsonBuilder()
			.setPrettyPrinting()
			.disableHtmlEscaping()
			.create();

	// ---- General ----
	public int configVersion = 0;
	public boolean enabled = true;
	public boolean autoSpawn = true;
	public boolean alwaysRespond = false;
	public boolean listenToAllChat = true;
	/** Chance to react to a group-chat line that was not addressed to the AI. */
	public double groupChatChance = 1.0;
	public int groupChatCooldownSeconds = 3;
	public boolean autonomous = true;
	public int autonomousIntervalSeconds = 180;
	/**
	 * Hand body control to the model continuously: when idle, start a new
	 * autonomous decision turn after autonomousIdleSeconds instead of waiting
	 * the long autonomousIntervalSeconds. Set false to use the old interval.
	 */
	public Boolean continuousAutonomous = true;
	public Integer autonomousIdleSeconds = 3;
	/**
	 * Default radius (in blocks) for the AI's block scan. The AI reads the
	 * outermost blocks touching the same connected see-through space it is in.
	 */
	public int scanRadius = 12;
	/** Currency for cost display: auto (by game language), cny, usd. */
	public String currency = "auto";
	/** USD to CNY exchange rate used only for displaying costs in CNY. */
	public double usdToCny = 7.2;
	/** Optional custom pricing in USD per 1M tokens; negative = use built-in model table. */
	public double priceCacheHitPerMillion = -1.0;
	public double priceCacheMissPerMillion = -1.0;
	public double priceOutputPerMillion = -1.0;
	public String gameMode = "survival";
	/** Persist the conversation history to config/aiplayer/memory.json across restarts. */
	public Boolean memoryEnabled = true;
	public boolean proactiveChat = false;
	public int proactiveIntervalSeconds = 300;
	public boolean allowPvp = true;
	public boolean logPrompts = false;
	/** Empty the AI inventory whenever it joins/respawns. */
	public boolean clearInventoryOnJoin = true;
	/** Fingerprint of the API configuration that was already greeted. */
	public String lastGreetedApi = "";

	// ---- LLM (OpenAI-compatible) ----
	public String apiBaseUrl = "https://api.deepseek.com/v1";
	public transient String apiKey = "";
	public String model = "deepseek-chat";
	public String playerName = "";
	public double temperature = 0.7;
	public int maxTokens = 900;
	/** Reasoning effort sent as reasoning_effort. Empty/auto = none on DeepSeek, omitted elsewhere. */
	public String reasoningEffort = "";
	public int requestTimeoutSeconds = 90;
	public int maxToolRounds = 6;
	public String systemPromptExtra = "";

	// ---- TTS ----
	public boolean ttsEnabled = true;
	/**
	 * auto = use the independent TTS API when its key is configured, otherwise
	 * Edge Neural TTS. api = prefer API, edge = always Edge.
	 */
	public String ttsProvider = "auto";
	/** Independent TTS API base. Empty = default DeepSeek TTS base (or OpenAI if style=openai). */
	public String ttsApiBaseUrl = "";
	/** Independent TTS key. Empty = default settings (Edge TTS, no key needed). */
	public transient String ttsApiKey = "";
	/**
	 * API style: auto = DeepSeek native /tools/tts for DeepSeek endpoints,
	 * OpenAI-compatible /audio/speech otherwise; deepseek / openai force one.
	 */
	public String ttsApiStyle = "auto";
	/** OpenAI-compatible speech model used by /audio/speech. */
	public String ttsModel = "tts-1";
	/** Optional fixed API voice. Empty means: pick by skin gender. */
	public String ttsApiVoice = "";
	public String ttsApiMaleVoice = "onyx";
	public String ttsApiFemaleVoice = "nova";
	/** Edge TTS voice. Empty means: pick by skin gender + message language. */
	public String ttsVoice = "";
	public String ttsMaleVoiceZh = "zh-CN-YunyangNeural";
	public String ttsFemaleVoiceZh = "zh-CN-XiaoxiaoNeural";
	public String ttsMaleVoiceEn = "en-US-BrianNeural";
	public String ttsFemaleVoiceEn = "en-US-AvaNeural";
	public int ttsRate = 0;
	public int ttsVolume = 0;

	// ---- Speech recognition (STT; OpenAI-compatible /audio/transcriptions) ----
	/** Master switch. Speech recognition stays off when no independent STT API key is configured. */
	public boolean sttEnabled = true;
	/** Independent STT API base. Empty = default OpenAI Whisper base. */
	public String sttApiBaseUrl = "";
	/** Independent STT key. Empty = speech recognition disabled (default off). */
	public transient String sttApiKey = "";
	public String sttModel = "whisper-1";
	/** Optional ISO language hint such as zh or en. Empty = auto detect. */
	public String sttLanguage = "";

	// ---- Spawn ----
	public boolean useWorldSpawn = true;
	public double spawnX = 0.0;
	public double spawnY = 64.0;
	public double spawnZ = 0.0;

	// ---- Skin ----
	/** Name (without .png) of the currently selected file in {@link #skinsDirectory()}. */
	public String selectedSkin = "";
	/** Address written into the skin URL. 127.0.0.1 works for singleplayer. */
	public String skinHost = "127.0.0.1";
	public int skinPort = 0;
	/** Default model for skins without a -slim/-classic suffix. */
	public String skinModel = "slim";

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("aiplayer.json");
	}

	/** Folder where players drop their 64x64 skin PNGs. */
	public static Path skinsDirectory() {
		return FabricLoader.getInstance().getConfigDir().resolve("aiplayer").resolve("skins");
	}

	/** Beginner-friendly API settings. */
	public static Path apiFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("aiplayer").resolve("api.txt");
	}

	/** Persistent conversation memory. */
	public static Path memoryFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("aiplayer").resolve("memory.json");
	}

	/** Persistent token usage and cost totals. */
	public static Path usageFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("aiplayer").resolve("usage.json");
	}

	public boolean memoryEnabled() {
		return memoryEnabled == null || memoryEnabled;
	}

	public boolean continuousAutonomous() {
		return continuousAutonomous == null || continuousAutonomous;
	}

	public int autonomousIdleTicks() {
		int seconds = autonomousIdleSeconds == null ? 3 : autonomousIdleSeconds;
		return Math.clamp(seconds, 1, 60) * 20;
	}

	public static AiConfig loadOrCreate() {
		Path path = path();
		boolean created = false;
		AiConfig config;
		if (!Files.exists(path)) {
			config = new AiConfig();
			created = true;
		} else {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				config = GSON.fromJson(reader, AiConfig.class);
				if (config == null) {
					config = new AiConfig();
				}
			} catch (IOException | JsonSyntaxException e) {
				AiPlayerMod.LOGGER.error("Could not read {}, using defaults", path, e);
				config = new AiConfig();
			}
		}
		config.normalize();
		config.ensureApiFile();
		config.applySimpleApiFile();
		config.normalize();
		if (created) {
			config.save();
		}
		return config;
	}

	public void save() {
		normalize();
		Path path = path();
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			AiPlayerMod.LOGGER.error("Could not save {}", path, e);
		}
	}

	/** Sets the player name and keeps api.txt in sync for the next reload. */
	public void setPlayerName(String name) {
		this.playerName = name == null ? "" : name.strip();
		save();
		Path file = apiFile();
		if (!Files.exists(file)) {
			return;
		}
		try {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			boolean replaced = false;
			for (int i = 0; i < lines.size(); i++) {
				String line = lines.get(i).strip();
				if (line.startsWith("player_name") || line.startsWith("playername")) {
					lines.set(i, "player_name=" + this.playerName);
					replaced = true;
					break;
				}
			}
			if (!replaced) {
				lines.add("player_name=" + this.playerName);
			}
			Files.write(file, lines, StandardCharsets.UTF_8);
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not update {}", file, e);
		}
	}

	private void normalize() {
		if (apiBaseUrl == null || apiBaseUrl.isBlank()) {
			apiBaseUrl = "https://api.deepseek.com/v1";
		}
		if (model == null || model.isBlank()) {
			model = "deepseek-chat";
		}
		if (playerName == null) {
			playerName = "";
		}
		if (skinHost == null || skinHost.isBlank() || skinHost.equalsIgnoreCase("auto")) {
			skinHost = "127.0.0.1";
		}
		if (selectedSkin == null) {
			selectedSkin = "";
		}
		if (skinModel == null || (!skinModel.equals("classic") && !skinModel.equals("slim"))) {
			skinModel = "slim";
		}
		maxTokens = Math.clamp(maxTokens, 64, 8192);
		maxToolRounds = Math.clamp(maxToolRounds, 1, 16);
		requestTimeoutSeconds = Math.clamp(requestTimeoutSeconds, 10, 300);
		proactiveIntervalSeconds = Math.clamp(proactiveIntervalSeconds, 30, 3600);
		autonomousIntervalSeconds = Math.clamp(autonomousIntervalSeconds, 20, 3600);
		groupChatChance = Math.clamp(groupChatChance, 0.0, 1.0);
		groupChatCooldownSeconds = Math.clamp(groupChatCooldownSeconds, 0, 300);
		if (configVersion < 2) {
			if (autonomousIntervalSeconds == 90) {
				autonomousIntervalSeconds = 180;
			}
			if (proactiveIntervalSeconds == 180) {
				proactiveIntervalSeconds = 300;
			}
			configVersion = 2;
		}
		if (configVersion < 3) {
			if ("zh-CN-YunxiNeural".equals(ttsMaleVoiceZh)) {
				ttsMaleVoiceZh = "zh-CN-YunyangNeural";
			}
			configVersion = 3;
		}
		if (configVersion < 4) {
			configVersion = 4;
		}
		if (configVersion < 5) {
			// New defaults: PvP allowed unless turned off; no periodic chatter;
			// always hear player chat and reply naturally (model may stay silent).
			allowPvp = true;
			proactiveChat = false;
			groupChatChance = 1.0;
			groupChatCooldownSeconds = 3;
			configVersion = 5;
		}
		if (configVersion < 6) {
			configVersion = 6;
		}
		if (memoryEnabled == null) {
			memoryEnabled = true;
		}
		if (continuousAutonomous == null) {
			continuousAutonomous = true;
		}
		if (autonomousIdleSeconds == null) {
			autonomousIdleSeconds = 3;
		}
		autonomousIdleSeconds = Math.clamp(autonomousIdleSeconds, 1, 60);
		scanRadius = Math.clamp(scanRadius, 4, 24);
		if (configVersion < 7) {
			configVersion = 7;
		}
		if (configVersion < 8) {
			configVersion = 8;
		}
		currency = normalizeCurrency(currency);
		if (!Double.isFinite(usdToCny) || usdToCny <= 0.0) {
			usdToCny = 7.2;
		}
		usdToCny = Math.clamp(usdToCny, 0.1, 100.0);
		priceCacheHitPerMillion = normalizePrice(priceCacheHitPerMillion);
		priceCacheMissPerMillion = normalizePrice(priceCacheMissPerMillion);
		priceOutputPerMillion = normalizePrice(priceOutputPerMillion);
		if (gameMode == null) {
			gameMode = "survival";
		}
		try {
			GameType.valueOf(gameMode.toUpperCase(Locale.ROOT));
			gameMode = gameMode.toLowerCase(Locale.ROOT);
		} catch (IllegalArgumentException e) {
			gameMode = "survival";
		}
		skinPort = Math.clamp(skinPort, 0, 65535);
		temperature = Math.clamp(temperature, 0.0, 2.0);
		if (ttsProvider == null) {
			ttsProvider = "auto";
		}
		ttsProvider = ttsProvider.strip().toLowerCase(Locale.ROOT);
		if (!ttsProvider.equals("auto") && !ttsProvider.equals("api") && !ttsProvider.equals("edge")) {
			ttsProvider = "auto";
		}
		if (ttsApiBaseUrl == null) {
			ttsApiBaseUrl = "";
		}
		ttsApiBaseUrl = ttsApiBaseUrl.strip();
		if (ttsModel == null || ttsModel.isBlank()) {
			ttsModel = "tts-1";
		}
		ttsModel = ttsModel.strip();
		if (ttsApiStyle == null) {
			ttsApiStyle = "auto";
		}
		ttsApiStyle = ttsApiStyle.strip().toLowerCase(Locale.ROOT);
		if (!ttsApiStyle.equals("auto") && !ttsApiStyle.equals("deepseek") && !ttsApiStyle.equals("openai")) {
			ttsApiStyle = "auto";
		}
		if (ttsApiVoice == null) {
			ttsApiVoice = "";
		}
		ttsApiVoice = ttsApiVoice.strip();
		if (ttsApiMaleVoice == null || ttsApiMaleVoice.isBlank()) {
			ttsApiMaleVoice = "onyx";
		}
		if (ttsApiFemaleVoice == null || ttsApiFemaleVoice.isBlank()) {
			ttsApiFemaleVoice = "nova";
		}
		if (ttsVoice == null) {
			ttsVoice = "";
		}
		ttsVoice = ttsVoice.strip();
		if (ttsMaleVoiceZh == null || ttsMaleVoiceZh.isBlank()) {
			ttsMaleVoiceZh = "zh-CN-YunyangNeural";
		}
		if (ttsFemaleVoiceZh == null || ttsFemaleVoiceZh.isBlank()) {
			ttsFemaleVoiceZh = "zh-CN-XiaoxiaoNeural";
		}
		if (ttsMaleVoiceEn == null || ttsMaleVoiceEn.isBlank()) {
			ttsMaleVoiceEn = "en-US-BrianNeural";
		}
		if (ttsFemaleVoiceEn == null || ttsFemaleVoiceEn.isBlank()) {
			ttsFemaleVoiceEn = "en-US-AvaNeural";
		}
		ttsRate = Math.clamp(ttsRate, -50, 100);
		ttsVolume = Math.clamp(ttsVolume, -50, 100);
		if (sttApiBaseUrl == null) {
			sttApiBaseUrl = "";
		}
		sttApiBaseUrl = sttApiBaseUrl.strip();
		if (sttModel == null || sttModel.isBlank()) {
			sttModel = "whisper-1";
		}
		sttModel = sttModel.strip();
		if (sttLanguage == null) {
			sttLanguage = "";
		}
		sttLanguage = sttLanguage.strip();
		if (lastGreetedApi == null) {
			lastGreetedApi = "";
		}
		if (reasoningEffort == null) {
			reasoningEffort = "";
		}
		reasoningEffort = reasoningEffort.strip().toLowerCase(Locale.ROOT);
		switch (reasoningEffort) {
			case "auto", "default" -> reasoningEffort = "";
			case "off", "disabled", "false", "disable", "关闭" -> reasoningEffort = "none";
			case "enabled", "on", "true", "enable", "开启" -> reasoningEffort = "high";
			case "none", "minimal", "low", "medium", "high", "max", "xhigh" -> {
			}
			default -> reasoningEffort = "";
		}
	}

	private void ensureApiFile() {
		Path file = apiFile();
		if (Files.exists(file)) {
			return;
		}
		try {
			Files.createDirectories(file.getParent());
			String content = """
					# ===== Eidolon API 配置 =====
					# 只需要填 api_key；改完保存，回到游戏执行 /ai reload。
					# 必填：把你的 API Key 粘贴在等号后面（不要加引号）
					api_key=

					# API 地址：DeepSeek 默认即可；OpenAI 改成 https://api.openai.com/v1
					# 本地 Ollama 可填 http://127.0.0.1:11434/v1
					api_base=https://api.deepseek.com/v1

					# 模型名（不是玩家名）
					model=deepseek-chat

					# 思考强度：留空 = 自动（DeepSeek 默认关闭思考 reasoning_effort=none；其他 API 不发送）
					# 可选：none（关闭思考）/ minimal / low / medium / high / max
					reasoning_effort=

					# AI 玩家名：留空 = AI；也可以写自定义名字（最多 16 个字母/数字/_/-/.）
					player_name=

					# 方块识别半径（格，4~24）：AI 能读取与自己在同一片通透空间里、直接接触该空间的方块表面
					# 留空 = 使用 aiplayer.json 里的 scanRadius（默认 12）
					scan_radius=

					# ===== 用量与费用（可选）=====
					# 费用显示币种：留空/auto = 按游戏语言（中文 -> CNY 人民币，其他 -> USD 美元）；也可填 cny / usd
					currency=
					# 美元兑人民币汇率（只用于人民币显示换算；留空默认 7.2）
					usd_to_cny=
					# 自定义价格（美元 / 每百万 token；留空或 -1 = 使用内置模型价格表）
					price_cache_hit=
					price_cache_miss=
					price_output=

					# ===== TTS 语音（独立设置；留空 = 默认 Edge TTS，不需要 Key）=====
					# 语音 API 和上面的模型 API 互相独立，不再共用 api_key / api_base。
					# 想用 DeepSeek 语音：填 tts_api_key，tts_api_base 留空默认 https://api.deepseek.com/v1
					# （走 /v1/tools/tts，音色 stella 女 / tide 男）；也可填 tts_api_base 用其他服务。
					# tts_api_key 留空 = 使用免费的 Edge TTS。
					tts_api_key=
					tts_api_base=
					tts_api_style=auto
					tts_model=tts-1
					# API 音色：留空 = 按皮肤自动（DeepSeek: 女 stella / 男 tide；OpenAI: 女 nova / 男 onyx）
					tts_voice=
					# 想强制只用某一种：auto（默认）/ api / edge
					tts_provider=auto

					# ===== 语音识别 STT（独立设置；stt_api_key 留空 = 默认不开启）=====
					# 需要支持 OpenAI 兼容 /audio/transcriptions 的服务（如 OpenAI Whisper）。
					# 语音识别和上面的模型 API 互相独立；填 stt_api_key 即启用。
					# stt_api_base 留空默认 https://api.openai.com/v1（其他服务如 Groq/本地 whisper 请填地址）。
					stt_api_key=
					stt_api_base=
					stt_model=whisper-1
					# 识别语言提示（可选）：zh / en / ja 等；留空自动识别
					stt_language=
					""";
			Files.writeString(file, content, StandardCharsets.UTF_8);
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not create {}", file, e);
		}
	}

	private void applySimpleApiFile() {
		Path file = apiFile();
		if (!Files.exists(file)) {
			return;
		}
		try {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			for (String raw : lines) {
				String line = raw.strip();
				if (line.isEmpty() || line.startsWith("#")) {
					continue;
				}
				int equals = line.indexOf('=');
				if (equals <= 0) {
					continue;
				}
				String key = line.substring(0, equals).strip().toLowerCase();
				String value = line.substring(equals + 1).strip();
				if (value.isEmpty()) {
					continue;
				}
				switch (key) {
					case "api_key", "apikey", "key" -> apiKey = value;
					case "api_base", "apibase", "base_url", "url" -> apiBaseUrl = value;
					case "model" -> model = value;
					case "reasoning_effort", "reasoning", "thinking_effort", "thinking" -> reasoningEffort = value;
					case "player_name", "playername", "name" -> playerName = value;
					case "scan_radius", "scanradius", "scan_range", "surface_scan_radius" -> {
						try {
							scanRadius = Integer.parseInt(value.strip());
						} catch (NumberFormatException ignored) {
						}
					}
					case "currency", "money_currency", "cost_currency" -> currency = value;
					case "usd_to_cny", "exchange_rate", "usd_cny" -> usdToCny = parseDouble(value, usdToCny);
					case "price_cache_hit", "price_cache_hit_per_million" ->
							priceCacheHitPerMillion = parseDouble(value, priceCacheHitPerMillion);
					case "price_cache_miss", "price_cache_miss_per_million" ->
							priceCacheMissPerMillion = parseDouble(value, priceCacheMissPerMillion);
					case "price_output", "price_output_per_million" ->
							priceOutputPerMillion = parseDouble(value, priceOutputPerMillion);
					case "tts_api_key", "tts_apikey", "tts_key" -> ttsApiKey = value;
					case "tts_api_base", "tts_apibase", "tts_base_url", "tts_base", "tts_url" -> ttsApiBaseUrl = value;
					case "tts_model" -> ttsModel = value;
					case "tts_api_style", "tts_style", "tts_endpoint_style" -> ttsApiStyle = value;
					case "tts_provider" -> ttsProvider = value;
					case "tts_voice", "tts_api_voice" -> {
						if (looksLikeEdgeVoice(value)) {
							ttsVoice = value;
						} else {
							ttsApiVoice = value;
						}
					}
					case "edge_voice" -> ttsVoice = value;
					case "api_voice" -> ttsApiVoice = value;
					case "stt_api_key", "stt_apikey", "stt_key" -> sttApiKey = value;
					case "stt_api_base", "stt_apibase", "stt_base_url", "stt_base", "stt_url" -> sttApiBaseUrl = value;
					case "stt_model" -> sttModel = value;
					case "stt_language", "stt_lang" -> sttLanguage = value;
					case "stt_enabled" -> sttEnabled = !value.equalsIgnoreCase("false")
							&& !value.equals("0") && !value.equalsIgnoreCase("off");
					default -> {
					}
				}
			}
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not read {}", file, e);
		}
	}

	/**
	 * The reasoning_effort value to send with chat completions. DeepSeek enables
	 * thinking at "high" when the parameter is omitted, so unless configured
	 * otherwise we explicitly send "none" to turn thinking off. Other providers
	 * receive nothing by default so they never reject an unknown value.
	 */
	public String resolvedReasoningEffort() {
		String value = reasoningEffort == null ? "" : reasoningEffort.strip().toLowerCase(Locale.ROOT);
		if (value.equals("off") || value.equals("disabled") || value.equals("false")) {
			return "none";
		}
		if (value.equals("enabled") || value.equals("on") || value.equals("true")) {
			return "high";
		}
		if (!value.isEmpty() && !value.equals("auto") && !value.equals("default")) {
			return value;
		}
		if (isDeepSeekUrl(apiBaseUrl)) {
			return "none";
		}
		return "";
	}

	public String reasoningEffortInfo() {
		String configured = reasoningEffort == null || reasoningEffort.isBlank()
				? "无（默认 / 自动）"
				: reasoningEffort;
		String effective = resolvedReasoningEffort();
		return "当前思考强度: " + configured
				+ "\n实际发送的参数: " + (effective.isEmpty() ? "不发送（由服务商默认决定）" : "reasoning_effort=" + effective)
				+ "\n修改: /ai thinking <none|low|medium|high|max|auto>";
	}

	private static double parseDouble(String raw, double fallback) {
		try {
			return Double.parseDouble(raw.strip());
		} catch (Exception e) {
			return fallback;
		}
	}

	private static double normalizePrice(double value) {
		if (!Double.isFinite(value) || value < 0.0) {
			return -1.0;
		}
		return Math.min(value, 10000.0);
	}

	private static String normalizeCurrency(String raw) {
		String value = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
		return switch (value) {
			case "cny", "rmb", "yuan", "¥", "￥", "人民币", "元" -> "cny";
			case "usd", "dollar", "dollars", "$", "美元", "美金" -> "usd";
			default -> "auto";
		};
	}

	public String currencyInfo() {
		String setting = normalizeCurrency(currency);
		String label = switch (setting) {
			case "cny" -> "人民币 CNY（¥）";
			case "usd" -> "美元 USD（$）";
			default -> "自动（中文游戏语言显示 CNY ¥，其他语言显示 USD $）";
		};
		return "费用显示币种: " + label
				+ "\n修改: /ai currency auto|cny|usd"
				+ "\n也可在 api.txt 设置 currency=，或在 aiplayer.json 修改 currency。";
	}

	/** Sets currency display mode from /ai currency and keeps api.txt in sync. */
	public String setCurrency(String raw) {
		String value = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
		if (value.isEmpty() || value.equals("auto") || value.equals("自动") || value.equals("default")) {
			currency = "auto";
		} else if (value.equals("cny") || value.equals("rmb") || value.equals("yuan")
				|| value.equals("¥") || value.equals("￥") || value.equals("人民币") || value.equals("元")) {
			currency = "cny";
		} else if (value.equals("usd") || value.equals("dollar") || value.equals("$")
				|| value.equals("美元") || value.equals("美金")) {
			currency = "usd";
		} else {
			return "未知币种: " + raw + "（可用: auto / cny / usd）";
		}
		save();
		syncApiCurrency();
		return "费用显示币种已更新。\n" + currencyInfo();
	}

	private void syncApiCurrency() {
		Path file = apiFile();
		if (!Files.exists(file)) {
			return;
		}
		try {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			boolean replaced = false;
			for (int i = 0; i < lines.size(); i++) {
				String line = lines.get(i).strip();
				if (line.startsWith("currency") || line.startsWith("cost_currency")) {
					lines.set(i, "currency=" + currency);
					replaced = true;
					break;
				}
			}
			if (!replaced) {
				lines.add("currency=" + currency);
			}
			Files.write(file, lines, StandardCharsets.UTF_8);
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not update currency in {}", file, e);
		}
	}

	public String scanRadiusInfo() {
		return "方块识别半径: " + scanRadius + " 格（范围 4~24）"
				+ "\n修改: /ai scanradius <4-24>，或编辑 config/aiplayer.json 的 scanRadius、api.txt 的 scan_radius 后执行 /ai reload";
	}

	/** Sets the default block scan radius and keeps api.txt in sync. */
	public String setScanRadius(String raw) {
		int value;
		try {
			value = Integer.parseInt(raw == null ? "" : raw.strip());
		} catch (NumberFormatException e) {
			return "用法: /ai scanradius <4-24>（当前 " + scanRadius + " 格）";
		}
		if (value < 4 || value > 24) {
			return "方块识别半径必须在 4~24 之间（当前 " + scanRadius + " 格）。";
		}
		this.scanRadius = value;
		save();
		syncApiScanRadius(value);
		return "方块识别半径已设为 " + value + " 格。\n" + scanRadiusInfo();
	}

	private void syncApiScanRadius(int value) {
		Path file = apiFile();
		if (!Files.exists(file)) {
			return;
		}
		try {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			boolean replaced = false;
			for (int i = 0; i < lines.size(); i++) {
				String line = lines.get(i).strip();
				if (line.startsWith("scan_radius") || line.startsWith("scanRadius")) {
					lines.set(i, "scan_radius=" + value);
					replaced = true;
					break;
				}
			}
			if (!replaced) {
				lines.add("scan_radius=" + value);
			}
			Files.write(file, lines, StandardCharsets.UTF_8);
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not update scan_radius in {}", file, e);
		}
	}

	/** Sets the thinking level from the /ai thinking command and keeps api.txt in sync. */
	public String setReasoningEffort(String raw) {
		String value = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
		String normalized = switch (value) {
			case "", "auto", "default", "自动" -> "";
			case "none", "off", "disable", "disabled", "false", "关", "关闭", "无", "不思考" -> "none";
			case "minimal" -> "minimal";
			case "low", "低" -> "low";
			case "medium", "mid", "中" -> "medium";
			case "high", "高" -> "high";
			case "max", "最高" -> "max";
			case "xhigh" -> "xhigh";
			default -> null;
		};
		if (normalized == null) {
			return "未知思考强度: " + raw + "（可用: none / low / medium / high / max / auto）";
		}
		this.reasoningEffort = normalized;
		save();
		syncApiReasoningEffort(normalized);
		return "思考强度已更新。\n" + reasoningEffortInfo();
	}

	private void syncApiReasoningEffort(String value) {
		Path file = apiFile();
		if (!Files.exists(file)) {
			return;
		}
		try {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			boolean replaced = false;
			for (int i = 0; i < lines.size(); i++) {
				String line = lines.get(i).strip();
				if (line.startsWith("reasoning_effort") || line.startsWith("thinking_effort")) {
					lines.set(i, "reasoning_effort=" + value);
					replaced = true;
					break;
				}
			}
			if (!replaced) {
				lines.add("reasoning_effort=" + value);
			}
			Files.write(file, lines, StandardCharsets.UTF_8);
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not update reasoning_effort in {}", file, e);
		}
	}

	public boolean apiConfigured() {
		return !resolvedApiKey().isBlank();
	}

	/**
	 * True when the model API points at a locally deployed model/server
	 * (localhost, loopback, private/LAN address, mDNS name or a single-label
	 * container host). Token usage/cost is not shown on F3 in that case.
	 */
	public boolean isLocalApi() {
		String base = apiBaseUrl == null ? "" : apiBaseUrl.strip();
		if (base.isEmpty()) {
			return false;
		}
		String host;
		try {
			java.net.URI uri = java.net.URI.create(base);
			host = uri.getHost();
			if (host == null) {
				host = java.net.URI.create("http://" + base).getHost();
			}
		} catch (Exception e) {
			return false;
		}
		if (host == null || host.isBlank()) {
			return false;
		}
		host = host.strip().toLowerCase(Locale.ROOT);
		if (host.startsWith("[") && host.endsWith("]")) {
			host = host.substring(1, host.length() - 1);
		}
		if (host.equals("localhost") || host.equals("0.0.0.0") || host.equals("::1")
				|| host.equals("::") || host.endsWith(".local") || host.endsWith(".localhost")
				|| host.equals("host.docker.internal")) {
			return true;
		}
		if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.")
				|| host.startsWith("169.254.")) {
			return true;
		}
		if (host.startsWith("172.")) {
			String[] parts = host.split("\\.");
			if (parts.length >= 2) {
				try {
					int second = Integer.parseInt(parts[1]);
					if (second >= 16 && second <= 31) {
						return true;
					}
				} catch (NumberFormatException ignored) {
				}
			}
		}
		if (host.contains(":")) {
			// IPv6 unique-local (fc00::/7) and link-local (fe80::/10).
			if (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe8")
					|| host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb")) {
				return true;
			}
		}
		// Single-label host names such as http://ollama:11434/v1 or http://lmstudio:1234.
		return !host.contains(".") && !host.contains(":");
	}

	/**
	 * A non-reversible fingerprint of endpoint + model + key. It lets Eidolon
	 * greet once per API, and greet again only when the API actually changes.
	 */
	public String apiFingerprint() {
		if (!apiConfigured()) {
			return "";
		}
		String material = (apiBaseUrl == null ? "" : apiBaseUrl) + "\n"
				+ (model == null ? "" : model) + "\n" + resolvedApiKey();
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(material.getBytes(StandardCharsets.UTF_8)))
					.substring(0, 32);
		} catch (Exception e) {
			return Integer.toHexString(material.hashCode());
		}
	}

	/**
	 * The AI player name. Defaults to "AI"; it is independent from the API model.
	 */
	public String displayName() {
		String name = playerName == null ? "" : playerName.strip();
		name = name.replaceAll("[\\p{Cntrl}§]", "").strip();
		return name.isEmpty() ? "AI" : name;
	}

	/**
	 * Minecraft's game profile name is limited to 16 characters by the protocol.
	 */
	public String profileName() {
		String name = displayName().replaceAll("[^A-Za-z0-9_.-]", "_");
		if (name.isEmpty()) {
			name = "AI";
		}
		if (name.length() > 16) {
			name = name.substring(0, 16);
		}
		return name;
	}

	public String resolvedApiKey() {
		if (apiKey != null && !apiKey.isBlank()) {
			return apiKey.strip();
		}
		for (String env : new String[]{"AIPLAYER_API_KEY", "DEEPSEEK_API_KEY", "OPENAI_API_KEY"}) {
			String value = System.getenv(env);
			if (value != null && !value.isBlank()) {
				return value.strip();
			}
		}
		return "";
	}

	private static boolean looksLikeEdgeVoice(String value) {
		return value != null && value.toLowerCase(Locale.ROOT).endsWith("neural");
	}

	/**
	 * The independent TTS API key. Unlike before, TTS no longer reuses the model
	 * API key: if this is empty the default Edge TTS is used.
	 */
	public String resolvedTtsApiKey() {
		if (ttsApiKey != null && !ttsApiKey.isBlank()) {
			return ttsApiKey.strip();
		}
		String env = System.getenv("EIDOLON_TTS_API_KEY");
		return env == null ? "" : env.strip();
	}

	public String resolvedTtsApiBaseUrl() {
		String base = ttsApiBaseUrl == null ? "" : ttsApiBaseUrl.strip();
		if (!base.isEmpty()) {
			return base;
		}
		// Default base when only tts_api_key is filled in.
		if ("openai".equals(ttsApiStyle)) {
			return "https://api.openai.com/v1";
		}
		return "https://api.deepseek.com/v1";
	}

	public String resolvedTtsModel() {
		String value = ttsModel == null ? "" : ttsModel.strip();
		return value.isEmpty() ? "tts-1" : value;
	}

	public boolean ttsApiConfigured() {
		return !resolvedTtsApiKey().isBlank();
	}

	/** Whether the TTS API should use DeepSeek's native /tools/tts protocol. */
	public boolean isDeepSeekTtsStyle() {
		if ("deepseek".equals(ttsApiStyle)) {
			return true;
		}
		if ("openai".equals(ttsApiStyle)) {
			return false;
		}
		String base = resolvedTtsApiBaseUrl();
		String lower = base.toLowerCase(Locale.ROOT);
		if (lower.contains("/tools/tts") || lower.contains("deepseek.com")) {
			return true;
		}
		try {
			String host = java.net.URI.create(base).getHost();
			return host != null && host.toLowerCase(Locale.ROOT).contains("deepseek");
		} catch (Exception e) {
			return false;
		}
	}

	/** The independent STT API key; empty means speech recognition is off. */
	public String resolvedSttApiKey() {
		if (sttApiKey != null && !sttApiKey.isBlank()) {
			return sttApiKey.strip();
		}
		String env = System.getenv("EIDOLON_STT_API_KEY");
		return env == null ? "" : env.strip();
	}

	public String resolvedSttApiBaseUrl() {
		String base = sttApiBaseUrl == null ? "" : sttApiBaseUrl.strip();
		if (!base.isEmpty()) {
			return base;
		}
		return "https://api.openai.com/v1";
	}

	public String resolvedSttModel() {
		String value = sttModel == null ? "" : sttModel.strip();
		return value.isEmpty() ? "whisper-1" : value;
	}

	private static boolean isDeepSeekUrl(String base) {
		if (base == null) {
			return false;
		}
		String lower = base.toLowerCase(Locale.ROOT);
		if (lower.contains("deepseek.com")) {
			return true;
		}
		try {
			String host = java.net.URI.create(base).getHost();
			return host != null && host.toLowerCase(Locale.ROOT).contains("deepseek");
		} catch (Exception e) {
			return false;
		}
	}

	/**
	 * Speech recognition needs an independent OpenAI-compatible
	 * /audio/transcriptions API key (for example OpenAI Whisper). It never
	 * reuses the model API; with no key the feature stays off.
	 */
	public boolean sttAvailable() {
		if (!sttEnabled) {
			return false;
		}
		if (resolvedSttApiKey().isBlank()) {
			return false;
		}
		String base = resolvedSttApiBaseUrl();
		if (base.isBlank()) {
			return false;
		}
		return !isDeepSeekUrl(base);
	}
}
