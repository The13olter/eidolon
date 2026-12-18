package com.aiplayer;

import java.util.Locale;

/**
 * Per-model API pricing in USD per 1,000,000 tokens. Cache hit (cached input)
 * is billed at a lower rate than cache miss (fresh input). Users can override
 * all three rates in api.txt or aiplayer.json for models not listed here.
 */
public final class ModelPricing {
	private static final double MILLION = 1_000_000.0;

	public record Price(double cacheHitPerMillion, double cacheMissPerMillion,
			double outputPerMillion, boolean known, String label) {
		public double costUsd(long cacheHitTokens, long cacheMissTokens, long outputTokens) {
			return cacheHitTokens / MILLION * cacheHitPerMillion
					+ cacheMissTokens / MILLION * cacheMissPerMillion
					+ outputTokens / MILLION * outputPerMillion;
		}
	}

	private ModelPricing() {
	}

	public static Price resolve(String model, AiConfig config) {
		if (config != null
				&& config.priceCacheHitPerMillion >= 0
				&& config.priceCacheMissPerMillion >= 0
				&& config.priceOutputPerMillion >= 0) {
			return new Price(config.priceCacheHitPerMillion, config.priceCacheMissPerMillion,
					config.priceOutputPerMillion, true, "自定义价格（api.txt / aiplayer.json）");
		}
		String m = model == null ? "" : model.strip().toLowerCase(Locale.ROOT);
		// DeepSeek V3.2 standard pricing (USD / 1M tokens).
		if (m.contains("deepseek")) {
			return new Price(0.028, 0.28, 0.42, true, "DeepSeek 标准价");
		}
		// OpenAI models (specific variants checked before the base name).
		if (m.contains("gpt-4o-mini")) {
			return new Price(0.075, 0.15, 0.60, true, "OpenAI GPT-4o mini");
		}
		if (m.contains("gpt-4o")) {
			return new Price(1.25, 2.50, 10.00, true, "OpenAI GPT-4o");
		}
		if (m.contains("gpt-4.1-nano")) {
			return new Price(0.025, 0.10, 0.40, true, "OpenAI GPT-4.1 nano");
		}
		if (m.contains("gpt-4.1-mini")) {
			return new Price(0.10, 0.40, 1.60, true, "OpenAI GPT-4.1 mini");
		}
		if (m.contains("gpt-4.1")) {
			return new Price(0.50, 2.00, 8.00, true, "OpenAI GPT-4.1");
		}
		if (m.contains("gpt-5-nano")) {
			return new Price(0.005, 0.05, 0.40, true, "OpenAI GPT-5 nano");
		}
		if (m.contains("gpt-5-mini")) {
			return new Price(0.025, 0.25, 2.00, true, "OpenAI GPT-5 mini");
		}
		if (m.contains("gpt-5")) {
			return new Price(0.125, 1.25, 10.00, true, "OpenAI GPT-5");
		}
		if (m.contains("o4-mini")) {
			return new Price(0.275, 1.10, 4.40, true, "OpenAI o4-mini");
		}
		if (m.contains("o3-mini")) {
			return new Price(0.55, 1.10, 4.40, true, "OpenAI o3-mini");
		}
		if (m.contains("o1-mini")) {
			return new Price(0.55, 1.10, 4.40, true, "OpenAI o1-mini");
		}
		if (isBaseModel(m, "o3")) {
			return new Price(0.50, 2.00, 8.00, true, "OpenAI o3");
		}
		if (isBaseModel(m, "o1")) {
			return new Price(7.50, 15.00, 60.00, true, "OpenAI o1");
		}
		// Anthropic Claude via OpenAI-compatible gateways.
		if (m.contains("claude") && m.contains("opus")) {
			return new Price(1.50, 15.00, 75.00, true, "Anthropic Claude Opus");
		}
		if (m.contains("claude") && m.contains("haiku")) {
			return new Price(0.08, 0.80, 4.00, true, "Anthropic Claude Haiku");
		}
		if (m.contains("claude") && m.contains("sonnet")) {
			return new Price(0.30, 3.00, 15.00, true, "Anthropic Claude Sonnet");
		}
		return new Price(0.0, 0.0, 0.0, false, "未收录该模型，按 0 计（可在 api.txt 自定义价格）");
	}

	private static boolean isBaseModel(String model, String name) {
		if (model.equals(name) || model.endsWith("/" + name) || model.endsWith(":" + name)) {
			return true;
		}
		return model.startsWith(name + "-") && !model.contains("mini");
	}
}
