package dev.chatfilter.chattag.mixin.client;

import dev.chatfilter.chattag.client.SurfaceText;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSignEditScreen.class)
abstract class SignEditPreviewMixin extends Screen {
    @Shadow @Final private SignBlockEntity sign;
    @Shadow @Final private String[] messages;
    @Shadow private int line;

    protected SignEditPreviewMixin(Component title) {
        super(title);
    }

    @Inject(method = "render", at = @At("TAIL"), require = 1)
    private void chatfilter$previewCurrentLine(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        var preview = SurfaceText.preview(font, messages[line], sign.getMaxTextLineWidth());
        int textWidth = font.width(preview);
        if (textWidth == 0) return;
        // Separate from the editable face and immediately above the vanilla Done button.
        int x = width / 2;
        int y = height / 4 + 130;
        int left = x - textWidth / 2;
        graphics.fill(left - 3, y - 2, left + textWidth + 3, y + font.lineHeight + 1, 0xA0000000);
        graphics.drawCenteredString(font, preview, x, y, 0xFFFFFFFF);
    }
}
