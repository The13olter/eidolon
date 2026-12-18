package com.aiplayer;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

public final class UseItemAction implements BotAction {
	private int ticks;

	@Override
	public String name() {
		return "use_item";
	}

	@Override
	public void start(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public ActionResult tick(AiPlayer bot) {
		ticks++;
		if (bot.getMainHandItem().isEmpty()) {
			return ActionResult.failure("主手没有物品");
		}
		InteractionResult result = bot.gameMode.useItem(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND);
		if (result.consumesAction() || bot.isUsingItem()) {
			return ActionResult.success("使用了 " + AiPlayer.itemName(bot.getMainHandItem()));
		}
		return ActionResult.failure("物品没有产生使用效果");
	}

	@Override
	public void stop(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public int timeoutTicks() {
		return 40;
	}
}
