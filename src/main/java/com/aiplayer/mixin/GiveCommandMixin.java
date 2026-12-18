package com.aiplayer.mixin;

import com.aiplayer.AiPlayer;
import com.aiplayer.AiPlayerMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.GiveCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

/**
 * In survival/adventure/hardcore the AI must gather its own items. Creative is
 * the only mode where a server operator may hand it blocks for building.
 */
@Mixin(GiveCommand.class)
public abstract class GiveCommandMixin {
	@Inject(method = "giveItem", at = @At("HEAD"), cancellable = true)
	private static void eidolon$blockGiveToSurvivalAi(CommandSourceStack source, ItemInput item,
			Collection<ServerPlayer> targets, int count, CallbackInfoReturnable<Integer> callback) {
		for (ServerPlayer target : targets) {
			if (target instanceof AiPlayer ai
					&& ai.gameMode.getGameModeForPlayer() != GameType.CREATIVE) {
				source.sendFailure(Component.literal(
						"Eidolon：AI 在生存/冒险/极限模式下只能自己收集物品。"));
				callback.setReturnValue(0);
				callback.cancel();
				return;
			}
			if (target instanceof AiPlayer
					&& (AiPlayerMod.getManager() == null
							|| !AiPlayerMod.getManager().isCreativeContext())) {
				source.sendFailure(Component.literal(
						"Eidolon：当前不是创造环境，不能给 AI 发放物品。"));
				callback.setReturnValue(0);
				callback.cancel();
				return;
			}
		}
	}
}
