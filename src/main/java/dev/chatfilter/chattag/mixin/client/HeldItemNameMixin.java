package dev.chatfilter.chattag.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.chatfilter.chattag.client.SurfaceText;
import net.minecraft.client.gui.Gui;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Gui.class)
abstract class HeldItemNameMixin {
    @WrapOperation(method = "renderSelectedItemName", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getHoverName()Lnet/minecraft/network/chat/Component;"),
            require = 1, allow = 1)
    private Component chatfilter$styleHeldItemName(ItemStack stack, Operation<Component> original) {
        Component name = original.call(stack);
        return stack.has(DataComponents.CUSTOM_NAME) ? SurfaceText.render(name) : name;
    }
}
