package com.aiplayer;

import net.minecraft.world.InteractionHand;

public final class EatAction implements BotAction {
	private int ticks;
	private int startFood;
	private boolean using;

	@Override
	public String name() {
		return "eat";
	}

	@Override
	public void start(AiPlayer bot) {
		bot.stopMovement();
		startFood = bot.getFoodData().getFoodLevel();
		if (startFood >= 20) {
			using = false;
			return;
		}
		int slot = bot.findFoodSlot();
		if (slot < 0) {
			using = false;
			return;
		}
		bot.gameMode.useItem(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND);
		using = true;
	}

	@Override
	public ActionResult tick(AiPlayer bot) {
		ticks++;
		if (startFood >= 20) {
			return ActionResult.success("不饿，不需要吃东西");
		}
		if (!using) {
			return ActionResult.failure("快捷栏里没有食物");
		}
		if (!bot.isUsingItem() || ticks > 80) {
			int food = bot.getFoodData().getFoodLevel();
			if (food > startFood) {
				return ActionResult.success("吃完了，饥饿值 " + food + "/20");
			}
			return ActionResult.failure("进食没有完成（可能已经吃饱或被中断）");
		}
		return ActionResult.running();
	}

	@Override
	public void stop(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public int timeoutTicks() {
		return 100;
	}
}
