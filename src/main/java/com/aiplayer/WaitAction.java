package com.aiplayer;

public final class WaitAction implements BotAction {
	private final int duration;
	private int ticks;

	public WaitAction(int duration) {
		this.duration = Math.max(1, duration);
	}

	@Override
	public String name() {
		return "wait";
	}

	@Override
	public void start(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public ActionResult tick(AiPlayer bot) {
		ticks++;
		if (ticks >= duration) {
			return ActionResult.success("等待结束了");
		}
		return ActionResult.running();
	}

	@Override
	public void stop(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public int timeoutTicks() {
		return duration + 40;
	}
}
