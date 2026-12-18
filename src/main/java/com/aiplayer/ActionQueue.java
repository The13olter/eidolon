package com.aiplayer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Executes one bot action at a time on the server thread. The language-model
 * thread waits on the returned future, so tool calls behave synchronously from
 * the model's point of view while the game keeps ticking.
 */
public final class ActionQueue {
	private final ArrayDeque<Pending> queue = new ArrayDeque<>();
	private Pending current;
	private long startedAt;

	public CompletableFuture<String> submit(BotAction action) {
		CompletableFuture<String> future = new CompletableFuture<>();
		queue.addLast(new Pending(action, future));
		return future;
	}

	public boolean isBusy() {
		return current != null || !queue.isEmpty();
	}

	public String currentName() {
		return current == null ? "idle" : current.action.name();
	}

	public void tick(AiPlayer bot) {
		if (current == null) {
			current = queue.pollFirst();
			if (current == null) {
				return;
			}
			startedAt = bot.level().getGameTime();
			try {
				if (!(current.action instanceof WaitAction)) {
					bot.onActionStart();
				}
				current.action.start(bot);
			} catch (Throwable t) {
				AiPlayerMod.LOGGER.error("Action {} failed to start", current.action.name(), t);
				finish(ActionResult.failure("动作启动失败: " + t.getMessage()));
				return;
			}
		}

		if (bot.isRemoved() || !bot.isAlive()) {
			finish(ActionResult.failure("AI 玩家已死亡或被移除"));
			return;
		}

		long elapsed = bot.level().getGameTime() - startedAt;
		if (elapsed > current.action.timeoutTicks()) {
			try {
				current.action.stop(bot);
			} catch (Throwable ignored) {
			}
			finish(ActionResult.failure("动作超时: " + current.action.name()));
			return;
		}

		ActionResult result;
		try {
			result = current.action.tick(bot);
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.error("Action {} tick failed", current.action.name(), t);
			try {
				current.action.stop(bot);
			} catch (Throwable ignored) {
			}
			finish(ActionResult.failure("动作出错: " + t.getClass().getSimpleName() + ": " + t.getMessage()));
			return;
		}
		if (result.done()) {
			try {
				current.action.stop(bot);
			} catch (Throwable ignored) {
			}
			finish(result);
		}
	}

	private void finish(ActionResult result) {
		if (current == null) {
			return;
		}
		Pending done = current;
		current = null;
		if (result.success()) {
			done.future.complete(result.message() == null || result.message().isBlank() ? "ok" : result.message());
		} else {
			done.future.complete("error: " + (result.message() == null ? "unknown" : result.message()));
		}
	}

	public void cancelAll(String reason) {
		List<Pending> all = new ArrayList<>();
		if (current != null) {
			all.add(current);
			current = null;
		}
		all.addAll(queue);
		queue.clear();
		for (Pending pending : all) {
			pending.future.complete("cancelled: " + reason);
		}
	}

	public void clearQueueKeepCurrent() {
		while (!queue.isEmpty()) {
			queue.pollFirst().future.complete("cancelled: superseded by a new command");
		}
	}

	private record Pending(BotAction action, CompletableFuture<String> future) {
	}
}
