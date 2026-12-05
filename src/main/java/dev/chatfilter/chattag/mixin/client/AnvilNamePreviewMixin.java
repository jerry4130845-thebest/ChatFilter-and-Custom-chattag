package dev.chatfilter.chattag.mixin.client;

import dev.chatfilter.chattag.client.SurfaceText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AnvilScreen.class)
abstract class AnvilNamePreviewMixin {
    @Shadow private EditBox name;

    @Inject(method = "renderFg", at = @At("TAIL"), require = 1)
    private void chatfilter$previewRename(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        var font = Minecraft.getInstance().font;
        var preview = SurfaceText.preview(font, name.getValue(), name.getInnerWidth());
        int textWidth = font.width(preview);
        if (textWidth == 0) return;
        int x = name.getX();
        int y = name.getY() + name.getHeight() + 1;
        graphics.fill(x - 2, y - 1, x + textWidth + 2, y + font.lineHeight, 0xA0000000);
        graphics.drawString(font, preview, x, y, 0xFFFFFFFF);
    }
}
