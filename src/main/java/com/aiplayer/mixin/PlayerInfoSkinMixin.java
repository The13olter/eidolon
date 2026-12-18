package com.aiplayer.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * Minecraft 1.21.11 filters unsigned (non-Mojang-signed) skins for other players.
 * A mod cannot sign a player-supplied local skin, so this client-side mixin reads
 * the skin directly from the profile's {@code textures} property, bypassing the
 * "secure skin" filter.
 *
 * <p>It only acts when Eidolon actually attached a texture property, so a
 * dedicated "universal skin" mod can handle players without one.</p>
 */
@Mixin(PlayerInfo.class)
public abstract class PlayerInfoSkinMixin {
	@Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
	private void eidolon$useLocalSkin(CallbackInfoReturnable<PlayerSkin> callback) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft == null) {
			return;
		}
		try {
			PlayerInfo self = (PlayerInfo) (Object) this;
			GameProfile profile = self.getProfile();
			if (profile.properties().get("textures").isEmpty()) {
				return;
			}
			Optional<PlayerSkin> skin = minecraft.getSkinManager()
					.get(profile)
					.getNow(Optional.empty());
			skin.ifPresent(callback::setReturnValue);
		} catch (Throwable ignored) {
			// Fall back to vanilla/other mods if the texture is not ready yet.
		}
	}
}
