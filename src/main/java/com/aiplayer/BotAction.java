package com.aiplayer;

public interface BotAction {
	String name();

	void start(AiPlayer bot);

	ActionResult tick(AiPlayer bot);

	default void stop(AiPlayer bot) {
	}

	default int timeoutTicks() {
		return 20 * 30;
	}
}
