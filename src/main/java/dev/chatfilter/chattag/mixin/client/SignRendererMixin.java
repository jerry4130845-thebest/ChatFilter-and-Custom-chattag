package dev.chatfilter.chattag.mixin.client;

import dev.chatfilter.chattag.client.SurfaceText;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Function;

@Mixin(SignRenderer.class)
abstract class SignRendererMixin {
    @ModifyArg(method = "renderSignText", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/SignText;getRenderMessages(ZLjava/util/function/Function;)[Lnet/minecraft/util/FormattedCharSequence;"),
            index = 1, require = 1, allow = 1)
    private Function<Component, FormattedCharSequence> chatfilter$styleSignLines(Function<Component, FormattedCharSequence> formatter) {
        // Both faces and hanging signs share this renderer. Vanilla still selects the filtered text.
        return line -> formatter.apply(SurfaceText.render(line));
    }
}
