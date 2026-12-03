package com.terralith.rustdiag.mixin;

import com.terralith.rustdiag.Perf;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void rustdiag$begin(boolean advance, CallbackInfo ci) {
        Perf.frameBegin();
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void rustdiag$end(boolean advance, CallbackInfo ci) {
        Perf.frameEnd();
    }
}
