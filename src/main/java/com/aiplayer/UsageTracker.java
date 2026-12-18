package com.aiplayer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Cumulative API token usage and estimated cost. Persisted to
 * config/aiplayer/usage.json so F3 and /ai usage survive restarts.
 */
public final class UsageTracker {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	public long requests;
	public long promptTokens;
	public long cacheHitTokens;
	public long cacheMissTokens;
	public long completionTokens;
	public long totalTokens;
	public double costUsd;

	public String lastModel = "";
	public long lastPromptTokens;
	public long lastCacheHitTokens;
	public long lastCacheMissTokens;
	public long lastCompletionTokens;
	public double lastCostUsd;

	public record Snapshot(long requests, long promptTokens, long cacheHitTokens, long cacheMissTokens,
			long completionTokens, long totalTokens, double costUsd, String model,
			long lastPromptTokens, long lastCacheHitTokens, long lastCompletionTokens, double lastCostUsd) {
	}

	public synchronized void load() {
		resetFields();
		Path path = AiConfig.usageFile();
		if (!Files.exists(path)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			UsageTracker loaded = GSON.fromJson(reader, UsageTracker.class);
			if (loaded != null) {
				requests = Math.max(0, loaded.requests);
				promptTokens = Math.max(0, loaded.promptTokens);
				cacheHitTokens = Math.max(0, loaded.cacheHitTokens);
				cacheMissTokens = Math.max(0, loaded.cacheMissTokens);
				completionTokens = Math.max(0, loaded.completionTokens);
				totalTokens = Math.max(0, loaded.totalTokens);
				costUsd = Math.max(0.0, loaded.costUsd);
				lastModel = loaded.lastModel == null ? "" : loaded.lastModel;
				lastPromptTokens = Math.max(0, loaded.lastPromptTokens);
				lastCacheHitTokens = Math.max(0, loaded.lastCacheHitTokens);
				lastCacheMissTokens = Math.max(0, loaded.lastCacheMissTokens);
				lastCompletionTokens = Math.max(0, loaded.lastCompletionTokens);
				lastCostUsd = Math.max(0.0, loaded.lastCostUsd);
			}
		} catch (Exception e) {
			AiPlayerMod.LOGGER.warn("Could not read usage file {}, starting from zero", path, e);
			resetFields();
		}
	}

	public synchronized void save() {
		Path path = AiConfig.usageFile();
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not save usage file {}", path, e);
		}
	}

	public synchronized void record(AiConfig config, String model, long promptTokens, long cacheHitTokens,
			long cacheMissTokens, long completionTokens, long totalTokens) {
		if (promptTokens <= 0 && completionTokens <= 0 && totalTokens <= 0) {
			return;
		}
		long prompt = Math.max(0, promptTokens);
		long hit = Math.clamp(cacheHitTokens, 0, prompt);
		long miss = Math.max(0, cacheMissTokens);
		if (hit + miss < prompt) {
			miss = Math.max(0, prompt - hit);
		}
		if (hit + miss > prompt) {
			miss = Math.max(0, prompt - hit);
		}
		long completion = Math.max(0, completionTokens);
		long total = totalTokens > 0 ? totalTokens : prompt + completion;
		ModelPricing.Price price = ModelPricing.resolve(model, config);
		double cost = price.costUsd(hit, miss, completion);

		this.requests++;
		this.promptTokens += prompt;
		this.cacheHitTokens += hit;
		this.cacheMissTokens += miss;
		this.completionTokens += completion;
		this.totalTokens += total;
		this.costUsd += cost;
		this.lastModel = model == null ? "" : model;
		this.lastPromptTokens = prompt;
		this.lastCacheHitTokens = hit;
		this.lastCacheMissTokens = miss;
		this.lastCompletionTokens = completion;
		this.lastCostUsd = cost;
		save();
	}

	public synchronized void reset() {
		resetFields();
		save();
	}

	private void resetFields() {
		requests = 0;
		promptTokens = 0;
		cacheHitTokens = 0;
		cacheMissTokens = 0;
		completionTokens = 0;
		totalTokens = 0;
		costUsd = 0.0;
		lastModel = "";
		lastPromptTokens = 0;
		lastCacheHitTokens = 0;
		lastCacheMissTokens = 0;
		lastCompletionTokens = 0;
		lastCostUsd = 0.0;
	}

	public synchronized Snapshot snapshot() {
		return new Snapshot(requests, promptTokens, cacheHitTokens, cacheMissTokens, completionTokens,
				totalTokens, costUsd, lastModel, lastPromptTokens, lastCacheHitTokens,
				lastCompletionTokens, lastCostUsd);
	}

	public static String resolveCurrency(String setting, String languageCode) {
		String value = setting == null ? "auto" : setting.strip().toLowerCase(Locale.ROOT);
		if (value.equals("cny") || value.equals("rmb") || value.equals("人民币") || value.equals("yuan")) {
			return "CNY";
		}
		if (value.equals("usd") || value.equals("dollar") || value.equals("美元") || value.equals("$")) {
			return "USD";
		}
		String lang = languageCode == null ? "" : languageCode.strip().toLowerCase(Locale.ROOT);
		return lang.startsWith("zh") ? "CNY" : "USD";
	}

	public static String formatCost(double usd, AiConfig config, String languageCode) {
		return formatCost(usd, config == null ? "auto" : config.currency,
				config == null || config.usdToCny <= 0 ? 7.2 : config.usdToCny, languageCode);
	}

	public static String formatCost(double usd, String currencySetting, double usdToCny, String languageCode) {
		String currency = resolveCurrency(currencySetting, languageCode);
		double rate = usdToCny <= 0 ? 7.2 : usdToCny;
		double value;
		String symbol;
		if ("CNY".equals(currency)) {
			value = usd * rate;
			symbol = "¥";
		} else {
			value = usd;
			symbol = "$";
		}
		String number;
		if (value > 0 && value < 0.0001) {
			number = String.format(Locale.ROOT, "%.6f", value);
		} else {
			number = String.format(Locale.ROOT, "%.4f", value);
		}
		return symbol + number;
	}

	public static String formatCostWithUnit(double usd, AiConfig config, String languageCode) {
		String currency = resolveCurrency(config == null ? "auto" : config.currency, languageCode);
		return formatCost(usd, config, languageCode) + " " + currency;
	}

	public static double cacheHitRate(long hit, long prompt) {
		if (prompt <= 0) {
			return 0.0;
		}
		return Math.clamp((double) hit / prompt, 0.0, 1.0);
	}

	public static String percent(double ratio) {
		return String.format(Locale.ROOT, "%.1f%%", ratio * 100.0);
	}

	public synchronized String info(AiConfig config, String languageCode) {
		Snapshot s = snapshot();
		ModelPricing.Price price = ModelPricing.resolve(s.model().isBlank() ? config.model : s.model(), config);
		String currencySetting = config.currency == null ? "auto" : config.currency.strip().toLowerCase(Locale.ROOT);
		String currencyLabel = switch (currencySetting) {
			case "cny", "rmb", "人民币", "yuan" -> "人民币 CNY（手动）";
			case "usd", "dollar", "美元", "$" -> "美元 USD（手动）";
			default -> "自动（按游戏语言：" + resolveCurrency("auto", languageCode) + "）";
		};
		if (s.requests() == 0) {
			return "暂无 API 调用用量数据。\n" + usageFooter(config, currencyLabel);
		}
		StringBuilder sb = new StringBuilder();
		sb.append("累计调用: ").append(s.requests()).append(" 次")
				.append("  最近模型: ").append(s.model().isBlank() ? config.model : s.model()).append('\n');
		sb.append("Token 输入: ").append(s.promptTokens())
				.append("（缓存命中 ").append(s.cacheHitTokens())
				.append(" / ").append(percent(cacheHitRate(s.cacheHitTokens(), s.promptTokens())))
				.append("，缓存未命中 ").append(s.cacheMissTokens()).append("）\n");
		sb.append("Token 输出: ").append(s.completionTokens())
				.append("  总计: ").append(s.totalTokens()).append('\n');
		sb.append("估算费用: ").append(formatCostWithUnit(s.costUsd(), config, languageCode))
				.append("（已按缓存命中/未命中分别计价）\n");
		if ("CNY".equals(resolveCurrency(config.currency, languageCode))) {
			sb.append("换算汇率: 1 USD = ").append(String.format(Locale.ROOT, "%.2f", config.usdToCny))
					.append(" CNY\n");
		}
		sb.append("价格来源: ").append(price.label())
				.append(String.format(Locale.ROOT, "（缓存命中 $%.3f / 未命中 $%.3f / 输出 $%.3f 每百万 token）",
						price.cacheHitPerMillion(), price.cacheMissPerMillion(), price.outputPerMillion())).append('\n');
		if (s.lastPromptTokens() > 0 || s.lastCompletionTokens() > 0) {
			sb.append("最近一次: 输入 ").append(s.lastPromptTokens())
					.append("（缓存命中 ").append(s.lastCacheHitTokens()).append("）")
					.append(" 输出 ").append(s.lastCompletionTokens())
					.append("，约 ").append(formatCost(s.lastCostUsd(), config, languageCode)).append('\n');
		}
		sb.append(usageFooter(config, currencyLabel));
		return sb.toString();
	}

	private static String usageFooter(AiConfig config, String currencyLabel) {
		return "显示币种: " + currencyLabel
				+ "\n切换币种: /ai currency auto|cny|usd"
				+ "\n重置统计: /ai usage reset"
				+ "\n自定义价格: api.txt 的 price_cache_hit / price_cache_miss / price_output（美元/百万 token）";
	}
}
