package com.aiplayer;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Comparator;
import java.util.List;

public final class AttackAction implements BotAction {
	private final double maxDistance;
	private final boolean allowPvp;
	private LivingEntity target;
	private boolean fixedTarget;
	private int ticks;

	public AttackAction(double maxDistance, boolean allowPvp) {
		this.maxDistance = Math.max(2.0, maxDistance);
		this.allowPvp = allowPvp;
	}

	public AttackAction(double maxDistance, boolean allowPvp, LivingEntity target) {
		this(maxDistance, allowPvp);
		this.target = target;
		this.fixedTarget = true;
	}

	@Override
	public String name() {
		return "attack_nearest";
	}

	@Override
	public void start(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public ActionResult tick(AiPlayer bot) {
		ticks++;
		if (target == null || !target.isAlive() || target.level() != bot.level()) {
			if (fixedTarget) {
				return ActionResult.failure("攻击目标已经不在了");
			}
			target = findTarget(bot);
		}
		if (target == null) {
			return ActionResult.failure("附近没有可攻击的目标");
		}
		if (target instanceof Player && !allowPvp) {
			return ActionResult.failure("当前不允许 PvP（allowPvp=false），不能攻击玩家");
		}

		bot.lookAt(target.getX(), target.getEyeY(), target.getZ());
		double distance = bot.distanceTo(target);
		if (distance > 3.2) {
			if (ticks > 20 * 8) {
				return ActionResult.failure("追不上目标 " + target.getName().getString());
			}
			bot.steerTowards(target.position(), true);
			return ActionResult.running();
		}

		bot.stopMovement();
		if (!bot.canAttack(target)) {
			return ActionResult.failure("无法攻击 " + target.getName().getString());
		}
		bot.attack(target);
		bot.swing(InteractionHand.MAIN_HAND);
		return ActionResult.success("攻击了 " + target.getName().getString()
				+ "（剩余生命 " + String.format("%.1f", target.getHealth()) + "）");
	}

	private LivingEntity findTarget(AiPlayer bot) {
		List<LivingEntity> candidates = bot.level().getEntitiesOfClass(LivingEntity.class,
				bot.getBoundingBox().inflate(maxDistance),
				entity -> entity != bot
						&& entity.isAlive()
						&& !entity.isSpectator()
						&& !(entity instanceof Player player && (!allowPvp || player.isCreative())));
		return candidates.stream()
				.min(Comparator.comparingDouble(bot::distanceTo))
				.orElse(null);
	}

	@Override
	public void stop(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public int timeoutTicks() {
		return 20 * 12;
	}
}
