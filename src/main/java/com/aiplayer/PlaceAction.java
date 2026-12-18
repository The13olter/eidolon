package com.aiplayer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class PlaceAction implements BotAction {
	private final BlockPos base;
	private final Direction face;
	private final BlockPos target;
	private int ticks;
	private boolean hasItem;

	public PlaceAction(BlockPos base, Direction face) {
		this.base = base.immutable();
		this.face = face;
		this.target = this.base.relative(face);
	}

	@Override
	public String name() {
		return "place_block";
	}

	@Override
	public void start(AiPlayer bot) {
		hasItem = bot.findBlockItemSlot() >= 0;
		bot.stopMovement();
	}

	@Override
	public ActionResult tick(AiPlayer bot) {
		ticks++;
		if (!hasItem) {
			return ActionResult.failure("快捷栏里没有可放置的方块");
		}
		if (!bot.level().getBlockState(target).canBeReplaced()) {
			return ActionResult.failure("目标位置 " + target.toShortString() + " 已经被占用");
		}
		if (!bot.level().mayInteract(bot, base)) {
			return ActionResult.failure("这个位置受保护，不能放置方块");
		}

		Vec3 center = Vec3.atCenterOf(base);
		double distance = Math.sqrt(bot.getEyePosition().distanceToSqr(center));
		if (distance > 4.0) {
			if (ticks > 20 * 10) {
				return ActionResult.failure("无法靠近放置点（距离 " + Math.round(distance) + " 格）");
			}
			bot.steerTowards(center, true);
			return ActionResult.running();
		}

		bot.stopMovement();
		Vec3 hit = center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		bot.lookAt(hit.x, hit.y, hit.z);
		ItemStack stack = bot.getMainHandItem();
		if (stack.isEmpty()) {
			return ActionResult.failure("主手没有方块");
		}

		BlockHitResult hitResult = new BlockHitResult(hit, face, base, false);
		int before = stack.getCount();
		InteractionResult result = bot.gameMode.useItemOn(bot, bot.level(), stack, InteractionHand.MAIN_HAND, hitResult);
		bot.swing(InteractionHand.MAIN_HAND);
		boolean placed = result.consumesAction() || !bot.level().getBlockState(target).canBeReplaced();
		if (placed && bot.gameMode.isSurvival() && stack.getCount() == before) {
			// Some server-side interaction paths report success without consuming
			// the stack; keep survival placement honest.
			stack.shrink(1);
		}
		if (placed) {
			return ActionResult.success("已放置方块到 " + target.toShortString());
		}
		return ActionResult.failure("放置失败：目标位置可能不可用，或物品不是方块");
	}

	@Override
	public void stop(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public int timeoutTicks() {
		return 20 * 15;
	}
}
