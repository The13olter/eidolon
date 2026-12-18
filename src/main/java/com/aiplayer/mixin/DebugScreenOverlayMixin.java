package com.aiplayer.mixin;

import com.aiplayer.client.ClientUsage;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Appends Eidolon token/cost lines to the left column of the F3 debug screen
 * and draws them in green.
 */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugScreenOverlayMixin {
	private static final int EIDOLON_GREEN = 0xFF55FF55;

	@Inject(method = "renderLines", at = @At("HEAD"))
	private void eidolon$appendUsageLines(GuiGraphics graphics, List<String> lines, boolean left,
			CallbackInfo callback) {
		if (!left) {
			return;
		}
		try {
			List<String> extra = ClientUsage.lines();
			if (!extra.isEmpty()) {
				lines.addAll(extra);
			}
		} catch (Throwable ignored) {
		}
	}

	@Redirect(
			method = "renderLines",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V"))
	private void eidolon$colorizeUsageLines(GuiGraphics graphics, Font font, String text,
			int x, int y, int color, boolean shadow) {
		int drawColor = text != null && text.startsWith("Eidolon ") ? EIDOLON_GREEN : color;
		graphics.drawString(font, text, x, y, drawColor, shadow);
	}
}
