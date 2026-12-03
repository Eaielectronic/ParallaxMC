package com.terralith.rustdiag.mixin;

import com.terralith.rustdiag.Perf;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void rustdiag$begin(DeltaTracker tracker, boolean advance, CallbackInfo ci) {
        Perf.renderBegin();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void rustdiag$end(DeltaTracker tracker, boolean advance, CallbackInfo ci) {
        Perf.renderEnd();
        com.terralith.rustdiag.Ride.frame(net.minecraft.client.Minecraft.getInstance(), tracker);
    }
}
