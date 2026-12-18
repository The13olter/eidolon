package com.aiplayer;

import net.minecraft.world.phys.Vec3;

public final class MoveAction implements BotAction {
	private final Vec3 target;
	private final double range;
	private double bestDistance;
	private int lastProgressTick;
	private int ticks;

	public MoveAction(Vec3 target, double range) {
		this.target = target;
		this.range = range;
	}

	@Override
	public String name() {
		return "move_to";
	}

	@Override
	public void start(AiPlayer bot) {
		this.bestDistance = bot.position().distanceTo(target);
		this.lastProgressTick = 0;
		bot.setSprinting(true);
	}

	@Override
	public ActionResult tick(AiPlayer bot) {
		ticks++;
		Vec3 pos = bot.position();
		double dx = target.x - pos.x;
		double dz = target.z - pos.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		double vertical = Math.abs(target.y - pos.y);

		if (horizontal <= range && vertical <= 1.5) {
			bot.stopMovement();
			return ActionResult.success("已到达目标附近，当前位置 "
					+ Math.round(pos.x) + ", " + Math.round(pos.y) + ", " + Math.round(pos.z));
		}
		if (ticks == 1 && horizontal > 96) {
			return ActionResult.failure("目标距离 " + Math.round(horizontal) + " 格，太远了；请分段移动");
		}

		bot.steerTowards(target, true);
		double distanceToTarget = pos.distanceTo(target);
		if (distanceToTarget < bestDistance - 0.05) {
			bestDistance = distanceToTarget;
			lastProgressTick = ticks;
		} else if (ticks - lastProgressTick > 80) {
			return ActionResult.failure("被地形挡住，无法继续前进；请换一条路线或等障碍清除");
		}

		if (ticks % 20 == 0 && vertical > 2.0 && horizontal < 2.0) {
			return ActionResult.failure("目标在高处或低处，直线步行到不了；请换一个可达坐标");
		}
		return ActionResult.running();
	}

	@Override
	public void stop(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public int timeoutTicks() {
		return 20 * 60;
	}
}
