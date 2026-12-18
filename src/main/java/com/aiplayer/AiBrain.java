package com.aiplayer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The model loop: chat history, tool calls and final chat replies. All requests
 * run off the server thread; every world mutation is scheduled back onto it.
 */
public final class AiBrain {
	private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
		Thread thread = new Thread(r, "aiplayer-llm");
		thread.setDaemon(true);
		return thread;
	});
	private static final int MAX_HISTORY = 40;

	private final AiPlayer bot;
	private final AiConfig config;
	private final OpenAiClient client;
	private final ToolExecutor tools;
	private final List<JsonObject> history = new CopyOnWriteArrayList<>();
	private final ConcurrentLinkedQueue<UserMessage> pending = new ConcurrentLinkedQueue<>();
	private final AtomicBoolean busy = new AtomicBoolean();
	private volatile boolean closed;
	private volatile Runnable historyListener;

	public AiBrain(AiPlayer bot, AiConfig config) {
		this.bot = bot;
		this.config = config;
		this.client = new OpenAiClient(config);
		this.tools = new ToolExecutor(bot, config);
	}

	public boolean isBusy() {
		return busy.get() || !pending.isEmpty();
	}

	public void submit(String sender, String message) {
		if (closed || message == null || message.isBlank()) {
			return;
		}
		pending.add(new UserMessage("[玩家 " + (sender == null || sender.isBlank() ? "玩家" : sender)
				+ " 对你说] " + message.strip(), false, false));
		AiPlayerMod.LOGGER.info("[AI] queued message from {}: {}", sender, message);
		pump();
	}

	/** A player chat line. When not addressed, the model may answer with [SILENT]. */
	public void submitChat(String sender, String message, boolean addressed) {
		if (closed || message == null || message.isBlank()) {
			return;
		}
		String prefix = addressed
				? "[玩家 " + sender + " 对你说] "
				: "[群聊] 玩家 " + sender + " 说: ";
		String suffix = addressed ? "" : "\n（这不是专门对你说的；如果自然可以接话就回复，否则只输出 [SILENT]）";
		pending.add(new UserMessage(prefix + message.strip() + suffix, !addressed, false));
		AiPlayerMod.LOGGER.info("[AI] queued chat from {} (addressed={}): {}", sender, addressed, message);
		pump();
	}

	/** Internal event, e.g. "you were hit by X". */
	public void submitEvent(String message) {
		if (closed || message == null || message.isBlank()) {
			return;
		}
		pending.add(new UserMessage("[系统事件] " + message.strip(), false, false));
		AiPlayerMod.LOGGER.info("[AI] queued event: {}", message);
		pump();
	}

	/**
	 * Idle autonomous turn. The AI acts on its own but stays quiet: it may only
	 * speak by calling the say tool when it actually has something worth sharing.
	 */
	public void submitAutonomous(String message) {
		if (closed || message == null || message.isBlank()) {
			return;
		}
		pending.add(new UserMessage("[系统事件] " + message.strip(), false, true));
		AiPlayerMod.LOGGER.debug("[AI] queued autonomous turn");
		pump();
	}

	private void pump() {
		if (closed || pending.isEmpty()) {
			return;
		}
		if (busy.compareAndSet(false, true)) {
			EXECUTOR.execute(this::runLoop);
		}
	}

	private void runLoop() {
		try {
			while (!closed) {
				UserMessage message = pending.poll();
				if (message == null) {
					break;
				}
				try {
					runTurn(message);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					break;
				} catch (Exception e) {
					AiPlayerMod.LOGGER.error("AI turn failed", e);
					chatOnServer("（我这边出错了：" + shortError(e) + "）");
				}
			}
		} finally {
			busy.set(false);
			if (!closed && !pending.isEmpty()) {
				pump();
			}
		}
	}

	private void runTurn(UserMessage user) throws Exception {
		if (!client.isConfigured()) {
			chatOnServer("（我还不能思考：请在 config/aiplayer/api.txt 里填写 api_key，或设置 AIPLAYER_API_KEY。）");
			return;
		}

		JsonObject userMessage = new JsonObject();
		userMessage.addProperty("role", "user");
		userMessage.addProperty("content", user.message);
		history.add(userMessage);
		trimHistory();

		// Autonomous turns stay short so player chat gets control back quickly.
		int maxRounds = user.autonomous ? Math.min(config.maxToolRounds, 2) : config.maxToolRounds;
		for (int round = 0; round < maxRounds; round++) {
			if (closed || bot.isRemoved()) {
				return;
			}
			JsonArray messages = buildMessages();
			JsonObject assistant;
			try {
				OpenAiClient.Result response = client.complete(messages, ToolSpec.create());
				if (response.usage() != null && response.usage().hasData()) {
					AiPlayerManager manager = AiPlayerMod.getManager();
					if (manager != null) {
						manager.recordUsage(config.model, response.usage());
					}
				}
				assistant = response.message();
			} catch (OpenAiClient.AiException e) {
				AiPlayerMod.LOGGER.warn("AI request failed: {}", e.getMessage());
				chatOnServer("（AI 连接失败：" + shortError(e) + "）");
				return;
			}

			JsonArray toolCalls = extractToolCalls(assistant);
			String content = assistant.has("content") && !assistant.get("content").isJsonNull()
					? assistant.get("content").getAsString().strip()
					: "";

			if (toolCalls == null || toolCalls.isEmpty()) {
				if (!content.isEmpty()) {
					if (user.autonomous) {
						// Autonomous turns stay quiet unless the model calls the say tool.
						AiPlayerMod.LOGGER.debug("[AI] ignored autonomous text: {}", trim(content, 160));
						return;
					}
					history.add(assistant);
					trimHistory();
					if (!isSilent(content)) {
						chatOnServer(content);
					}
				}
				return;
			}

			// Keep the exact assistant tool-call message in history.
			assistant.remove("function_call");
			assistant.add("tool_calls", toolCalls);
			history.add(assistant);
			trimHistory();

			for (int i = 0; i < toolCalls.size(); i++) {
				JsonObject call = toolCalls.get(i).getAsJsonObject();
				String id = call.has("id") && !call.get("id").isJsonNull()
						? call.get("id").getAsString()
						: "call_" + round + "_" + i;
				JsonObject function = call.getAsJsonObject("function");
				if (function == null) {
					JsonObject toolResult = new JsonObject();
					toolResult.addProperty("role", "tool");
					toolResult.addProperty("tool_call_id", id);
					toolResult.addProperty("content", "error: malformed tool call");
					history.add(toolResult);
					continue;
				}
				String name = function.has("name") ? function.get("name").getAsString() : "";
				String arguments = function.has("arguments") && !function.get("arguments").isJsonNull()
						? function.get("arguments").getAsString()
						: "{}";

				AiPlayerMod.LOGGER.info("[AI tool] {} {}", name, arguments);
				String result;
				try {
					result = tools.execute(name, arguments).get(110, TimeUnit.SECONDS);
				} catch (Exception e) {
					bot.actions().cancelAll("工具调用失败");
					result = "error: " + shortError(e);
				}
				if (config.logPrompts) {
					AiPlayerMod.LOGGER.info("[AI tool result] {} -> {}", name, result);
				}

				JsonObject toolResult = new JsonObject();
				toolResult.addProperty("role", "tool");
				toolResult.addProperty("tool_call_id", id);
				toolResult.addProperty("content", trim(result, 700));
				history.add(toolResult);
				trimHistory();

				if (!user.autonomous && content != null && !content.isEmpty() && i == toolCalls.size() - 1) {
					// Some models send both text and tool calls. The text is shown after
					// the tools complete so the player is not left without feedback.
					chatOnServer(content);
				}
			}
		}

		// Tool-call budget used up: end the turn quietly instead of forcing a
		// spoken progress summary. The AI decides on its own when to talk.
	}

	private JsonArray buildMessages() {
		JsonArray messages = new JsonArray();
		JsonObject system = new JsonObject();
		system.addProperty("role", "system");
		system.addProperty("content", PromptBuilder.build(bot, config));
		messages.add(system);
		List<JsonObject> prepared = sanitized(history);
		// Old tool outputs are rarely needed in full; keep only the latest few
		// and shrink the rest so repeated requests stay small.
		int toolSeen = 0;
		for (int i = prepared.size() - 1; i >= 0; i--) {
			JsonObject message = prepared.get(i);
			String role = message.has("role") ? message.get("role").getAsString() : "";
			if (!"tool".equals(role)) {
				continue;
			}
			toolSeen++;
			if (toolSeen > 6 && message.has("content") && !message.get("content").isJsonNull()) {
				String content = message.get("content").getAsString();
				if (content.length() > 100) {
					message.addProperty("content", trim(content, 100) + "…");
				}
			}
		}
		for (JsonObject message : prepared) {
			messages.add(message);
		}
		return messages;
	}

	/**
	 * OpenAI-style APIs reject a history where an assistant tool_calls message
	 * does not have one tool result for every call. A death/reload can snapshot
	 * the brain in the middle of a tool turn, so drop incomplete turns before
	 * every request.
	 */
	private static List<JsonObject> sanitized(List<JsonObject> source) {
		List<JsonObject> result = new ArrayList<>();
		int index = 0;
		while (index < source.size()) {
			JsonObject message = source.get(index);
			String role = message.has("role") ? message.get("role").getAsString() : "";
			if ("tool".equals(role)) {
				// Orphan tool result; it is only valid after an assistant tool_calls.
				index++;
				continue;
			}
			if ("assistant".equals(role) && message.has("tool_calls")
					&& message.get("tool_calls").isJsonArray()
					&& !message.getAsJsonArray("tool_calls").isEmpty()) {
				JsonArray calls = message.getAsJsonArray("tool_calls");
				int next = index + 1;
				List<JsonObject> followingTools = new ArrayList<>();
				while (next < source.size()
						&& "tool".equals(source.get(next).has("role")
								? source.get(next).get("role").getAsString() : "")) {
					followingTools.add(source.get(next));
					next++;
				}
				List<JsonObject> ordered = new ArrayList<>();
				boolean complete = true;
				for (int i = 0; i < calls.size(); i++) {
					JsonObject call = calls.get(i).getAsJsonObject();
					String id = call.has("id") ? call.get("id").getAsString() : "";
					JsonObject found = null;
					for (JsonObject tool : followingTools) {
						String toolId = tool.has("tool_call_id") ? tool.get("tool_call_id").getAsString() : "";
						if (!id.isEmpty() && id.equals(toolId)) {
							found = tool;
							break;
						}
					}
					if (found == null) {
						complete = false;
						break;
					}
					ordered.add(found);
				}
				if (complete) {
					result.add(message.deepCopy());
					for (JsonObject tool : ordered) {
						result.add(tool.deepCopy());
					}
				}
				index = next;
				continue;
			}
			result.add(message.deepCopy());
			index++;
		}
		return result;
	}

	private static JsonArray extractToolCalls(JsonObject assistant) {
		if (assistant.has("tool_calls") && assistant.get("tool_calls").isJsonArray()) {
			return assistant.getAsJsonArray("tool_calls");
		}
		if (assistant.has("function_call") && assistant.get("function_call").isJsonObject()) {
			JsonObject call = new JsonObject();
			call.addProperty("id", "call_legacy");
			call.addProperty("type", "function");
			call.add("function", assistant.getAsJsonObject("function_call").deepCopy());
			JsonArray array = new JsonArray();
			array.add(call);
			return array;
		}
		return null;
	}

	private void trimHistory() {
		while (history.size() > MAX_HISTORY) {
			history.remove(0);
		}
		while (!history.isEmpty()) {
			JsonObject first = history.get(0);
			String role = first.has("role") ? first.get("role").getAsString() : "";
			if ("user".equals(role)) {
				break;
			}
			history.remove(0);
		}
		notifyHistoryChanged();
	}

	private void notifyHistoryChanged() {
		Runnable listener = historyListener;
		if (listener != null) {
			try {
				listener.run();
			} catch (Throwable ignored) {
			}
		}
	}

	public void setHistoryListener(Runnable listener) {
		this.historyListener = listener;
	}

	public int historySize() {
		return history.size();
	}

	public void clearHistory() {
		history.clear();
		notifyHistoryChanged();
	}

	private void chatOnServer(String message) {
		if (bot.server() == null || bot.isRemoved()) {
			return;
		}
		bot.server().execute(() -> bot.chat(message));
	}

	private static String shortError(Throwable throwable) {
		String message = throwable.getMessage();
		if (message == null || message.isBlank()) {
			message = throwable.getClass().getSimpleName();
		}
		return trim(message, 180);
	}

	private static String trim(String value, int max) {
		if (value == null) {
			return "";
		}
		return value.length() <= max ? value : value.substring(0, max) + "...";
	}

	private static boolean isSilent(String content) {
		String normalized = content.strip().toLowerCase();
		return normalized.equals("[silent]")
				|| normalized.equals("silent")
				|| normalized.equals("[沉默]")
				|| normalized.equals("（沉默）")
				|| normalized.equals("(silent)");
	}

	/** Copies the conversation so it can survive a death and respawn. */
	public List<JsonObject> snapshotHistory() {
		return sanitized(history);
	}

	/**
	 * Dialogue-only view for persistent memory: keeps player chat and spoken
	 * replies, drops tool calls/results and system events so a fresh server
	 * session starts with clean conversational context.
	 */
	public static List<JsonObject> chatOnly(List<JsonObject> source) {
		List<JsonObject> result = new ArrayList<>();
		if (source == null) {
			return result;
		}
		for (JsonObject message : source) {
			String role = message.has("role") ? message.get("role").getAsString() : "";
			String content = message.has("content") && !message.get("content").isJsonNull()
					? message.get("content").getAsString().strip()
					: "";
			if ("user".equals(role)) {
				if (content.startsWith("[玩家 ")) {
					JsonObject copy = new JsonObject();
					copy.addProperty("role", "user");
					copy.addProperty("content", content);
					result.add(copy);
				}
			} else if ("assistant".equals(role)) {
				boolean hasToolCalls = message.has("tool_calls") && message.get("tool_calls").isJsonArray()
						&& !message.getAsJsonArray("tool_calls").isEmpty();
				if (!hasToolCalls && !content.isEmpty() && !isSilent(content)) {
					JsonObject copy = new JsonObject();
					copy.addProperty("role", "assistant");
					copy.addProperty("content", content);
					result.add(copy);
				}
			}
		}
		return result;
	}

	public void restoreHistory(List<JsonObject> saved) {
		if (saved == null || saved.isEmpty()) {
			return;
		}
		history.clear();
		for (JsonObject message : sanitized(saved)) {
			history.add(message);
		}
		trimHistory();
	}

	public void close() {
		closed = true;
		pending.clear();
		bot.actions().cancelAll("AI 已下线");
	}

	private record UserMessage(String message, boolean allowSilent, boolean autonomous) {
	}
}
