package com.aiplayer.client;

import com.aiplayer.UsagePayload;
import com.aiplayer.UsageTracker;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Client-side copy of the latest usage payload, shown on the F3 debug screen.
 */
public final class ClientUsage {
	private static volatile UsagePayload latest;

	private ClientUsage() {
	}

	public static void update(UsagePayload payload) {
		latest = payload;
	}

	public static void reset() {
		latest = null;
	}

	/** Lines appended to the left side of the F3 debug screen. */
	public static List<String> lines() {
		UsagePayload payload = latest;
		if (payload == null || payload.localModel()) {
			return List.of();
		}
		String language = "en_us";
		try {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft != null && minecraft.getLanguageManager() != null) {
				String selected = minecraft.getLanguageManager().getSelected();
				if (selected != null && !selected.isBlank()) {
					language = selected;
				}
			}
		} catch (Throwable ignored) {
		}
		List<String> lines = new ArrayList<>(2);
		double rate = UsageTracker.cacheHitRate(payload.cacheHitTokens(), payload.promptTokens());
		lines.add("Eidolon Token: 输入 " + payload.promptTokens()
				+ " | 缓存命中 " + payload.cacheHitTokens()
				+ " (" + UsageTracker.percent(rate) + ")"
				+ " | 输出 " + payload.completionTokens()
				+ " | 总计 " + payload.totalTokens()
				+ " | 请求 " + payload.requests() + " 次");
		String currency = UsageTracker.resolveCurrency(payload.currency(), language);
		String cost = UsageTracker.formatCost(payload.costUsd(), payload.currency(),
				payload.usdToCny(), language);
		String model = payload.model() == null || payload.model().isBlank() ? "-" : payload.model();
		lines.add("Eidolon 费用: " + cost + " " + currency + " · 模型 " + model);
		return lines;
	}
}
