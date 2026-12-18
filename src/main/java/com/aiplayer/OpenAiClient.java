package com.aiplayer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Minimal OpenAI-compatible chat-completions client with tool calling.
 */
public final class OpenAiClient {
	private final HttpClient http;
	private final AiConfig config;
	private final String endpoint;

	public OpenAiClient(AiConfig config) {
		this.config = config;
		this.http = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(15))
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build();
		String base = config.apiBaseUrl == null ? "" : config.apiBaseUrl.strip();
		if (base.isEmpty()) {
			base = "https://api.deepseek.com/v1";
		}
		if (base.endsWith("/chat/completions")) {
			this.endpoint = base;
		} else {
			this.endpoint = base.replaceAll("/+$", "") + "/chat/completions";
		}
	}

	public String endpoint() {
		return endpoint;
	}

	public boolean isConfigured() {
		return !config.resolvedApiKey().isBlank();
	}

	/**
	 * Sends one chat-completion request and returns the assistant message plus
	 * the token usage reported in the response.
	 */
	public Result complete(JsonArray messages, JsonArray tools) throws AiException, InterruptedException {
		String key = config.resolvedApiKey();
		if (key.isBlank()) {
			throw new AiException("未配置 API Key。请编辑 config/aiplayer/api.txt 的 api_key，或设置环境变量 AIPLAYER_API_KEY。");
		}

		JsonObject body = new JsonObject();
		body.addProperty("model", config.model);
		body.add("messages", messages);
		body.addProperty("temperature", config.temperature);
		body.addProperty("max_tokens", config.maxTokens);
		body.addProperty("stream", false);
		String reasoningEffort = config.resolvedReasoningEffort();
		if (!reasoningEffort.isEmpty()) {
			body.addProperty("reasoning_effort", reasoningEffort);
		}
		if (tools != null && !tools.isEmpty()) {
			body.add("tools", tools);
			body.addProperty("tool_choice", "auto");
		}

		HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
				.timeout(Duration.ofSeconds(config.requestTimeoutSeconds))
				.header("Content-Type", "application/json; charset=utf-8")
				.header("Authorization", "Bearer " + key)
				.POST(HttpRequest.BodyPublishers.ofString(body.toString()))
				.build();

		AiException last = null;
		for (int attempt = 0; attempt < 3; attempt++) {
			try {
				HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
				int status = response.statusCode();
				String text = response.body();
				if (status >= 200 && status < 300) {
					return parseResponse(text);
				}
				last = new AiException("API 返回 HTTP " + status + ": " + trim(text, 600));
				if (status != 429 && status < 500) {
					throw last;
				}
			} catch (AiException e) {
				last = e;
				if (e.getMessage() != null && e.getMessage().startsWith("API 返回 HTTP 4")) {
					throw e;
				}
			} catch (java.io.IOException e) {
				last = new AiException("连接 AI 服务失败: " + e.getMessage(), e);
			}
			if (attempt < 2) {
				Thread.sleep(1000L * (attempt + 1));
			}
		}
		throw last == null ? new AiException("AI 请求失败") : last;
	}

	private static Result parseResponse(String text) throws AiException {
		try {
			JsonElement rootElement = JsonParser.parseString(text);
			if (!rootElement.isJsonObject()) {
				throw new AiException("AI 响应不是 JSON 对象: " + trim(text, 300));
			}
			JsonObject root = rootElement.getAsJsonObject();
			if (root.has("error")) {
				JsonObject error = root.getAsJsonObject("error");
				String message = error.has("message") ? error.get("message").getAsString() : error.toString();
				throw new AiException("AI 服务错误: " + message);
			}
			JsonArray choices = root.getAsJsonArray("choices");
			if (choices == null || choices.isEmpty()) {
				throw new AiException("AI 响应没有 choices: " + trim(text, 300));
			}
			JsonObject choice = choices.get(0).getAsJsonObject();
			JsonObject message = choice.getAsJsonObject("message");
			if (message == null) {
				throw new AiException("AI 响应没有 message: " + trim(text, 300));
			}
			Usage usage = parseUsage(root);
			return new Result(message.deepCopy(), usage);
		} catch (AiException e) {
			throw e;
		} catch (Exception e) {
			throw new AiException("无法解析 AI 响应: " + e.getMessage() + " / " + trim(text, 300), e);
		}
	}

	/**
	 * Reads token usage from DeepSeek and OpenAI-style responses. DeepSeek sends
	 * prompt_cache_hit_tokens / prompt_cache_miss_tokens; OpenAI sends
	 * prompt_tokens_details.cached_tokens. Both are supported.
	 */
	private static Usage parseUsage(JsonObject root) {
		if (!root.has("usage") || !root.get("usage").isJsonObject()) {
			return Usage.EMPTY;
		}
		JsonObject usage = root.getAsJsonObject("usage");
		long prompt = getLong(usage, "prompt_tokens", getLong(usage, "input_tokens", 0));
		long completion = getLong(usage, "completion_tokens", getLong(usage, "output_tokens", 0));
		long total = getLong(usage, "total_tokens", 0);
		long hit = getLong(usage, "prompt_cache_hit_tokens", -1);
		if (hit < 0) {
			hit = nestedLong(usage, "prompt_tokens_details", "cached_tokens", -1);
		}
		if (hit < 0) {
			hit = nestedLong(usage, "input_tokens_details", "cached_tokens", -1);
		}
		if (hit < 0) {
			hit = 0;
		}
		long miss = getLong(usage, "prompt_cache_miss_tokens", -1);
		hit = Math.clamp(hit, 0, Math.max(0, prompt));
		if (miss < 0) {
			miss = Math.max(0, prompt - hit);
		}
		if (total <= 0) {
			total = prompt + completion;
		}
		return new Usage(prompt, hit, miss, completion, total);
	}

	private static long getLong(JsonObject object, String key, long fallback) {
		if (object == null || !object.has(key)) {
			return fallback;
		}
		try {
			JsonElement element = object.get(key);
			return element != null && element.isJsonPrimitive() ? element.getAsLong() : fallback;
		} catch (Exception e) {
			return fallback;
		}
	}

	private static long nestedLong(JsonObject object, String parent, String key, long fallback) {
		if (object == null || !object.has(parent) || !object.get(parent).isJsonObject()) {
			return fallback;
		}
		return getLong(object.getAsJsonObject(parent), key, fallback);
	}

	public record Usage(long promptTokens, long cacheHitTokens, long cacheMissTokens,
			long completionTokens, long totalTokens) {
		public static final Usage EMPTY = new Usage(0, 0, 0, 0, 0);

		public boolean hasData() {
			return promptTokens > 0 || completionTokens > 0 || totalTokens > 0;
		}
	}

	public record Result(JsonObject message, Usage usage) {
	}

	private static String trim(String value, int max) {
		if (value == null) {
			return "";
		}
		value = value.replaceAll("\\s+", " ").strip();
		return value.length() <= max ? value : value.substring(0, max) + "...";
	}

	public static final class AiException extends Exception {
		public AiException(String message) {
			super(message);
		}

		public AiException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
