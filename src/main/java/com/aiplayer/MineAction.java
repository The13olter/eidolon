package com.aiplayer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Walks up to a block, faces it, and breaks it after a hardness-based delay.
 * Vanilla's per-tick break-progress API changed in 1.21.11, so the AI uses the
 * server game mode's block destruction entry point after a realistic delay.
 */
public final class MineAction implements BotAction {
	private final BlockPos pos;
	private int ticks;
	private int breakAtTick;
	private boolean impossible;

	public MineAction(BlockPos pos) {
		this.pos = pos.immutable();
	}

	@Override
	public String name() {
		return "mine_block";
	}

	@Override
	public void start(AiPlayer bot) {
		bot.stopMovement();
		BlockState state = bot.level().getBlockState(pos);
		if (state.isAir()) {
			breakAtTick = 0;
			return;
		}
		bot.bestToolSlot(state);
		float hardness = state.getDestroySpeed(bot.level(), pos);
		if (hardness < 0.0f) {
			impossible = true;
			return;
		}
		// Roughly matches hand/tool mining time, but is not tool-speed exact.
		breakAtTick = (int) Math.clamp(hardness * 25.0f, 8.0f, 400.0f);
	}

	@Override
	public ActionResult tick(AiPlayer bot) {
		ticks++;
		BlockState state = bot.level().getBlockState(pos);
		if (state.isAir()) {
			return ActionResult.success("方块已破坏: " + pos.toShortString());
		}
		if (impossible) {
			return ActionResult.failure("这个方块无法破坏: " + state.getBlock().getName().getString());
		}
		if (!bot.level().mayInteract(bot, pos)) {
			return ActionResult.failure("这个方块受保护，不能破坏: " + pos.toShortString());
		}

		Vec3 center = Vec3.atCenterOf(pos);
		double distance = Math.sqrt(bot.getEyePosition().distanceToSqr(center));
		bot.lookAt(center.x, center.y, center.z);

		if (distance > 4.2) {
			if (ticks > 20 * 12) {
				return ActionResult.failure("无法靠近 " + pos.toShortString() + "（距离 " + Math.round(distance) + " 格）");
			}
			bot.steerTowards(center, true);
			return ActionResult.running();
		}

		bot.stopMovement();
		if (ticks % 10 == 0) {
			bot.bestToolSlot(state);
		}
		bot.swing(InteractionHand.MAIN_HAND);

		if (ticks >= breakAtTick) {
			boolean broken = bot.gameMode.destroyBlock(pos);
			if (broken || bot.level().getBlockState(pos).isAir()) {
				return ActionResult.success("方块已破坏: " + pos.toShortString()
						+ "，掉落物请自行拾取");
			}
			return ActionResult.failure("破坏方块失败（可能受保护）");
		}

		if (ticks > 20 * 25) {
			return ActionResult.failure("挖掘超时；方块可能太硬，或者需要更好的工具");
		}
		return ActionResult.running();
	}

	@Override
	public void stop(AiPlayer bot) {
		bot.stopMovement();
	}

	@Override
	public int timeoutTicks() {
		return 20 * 28;
	}
}
