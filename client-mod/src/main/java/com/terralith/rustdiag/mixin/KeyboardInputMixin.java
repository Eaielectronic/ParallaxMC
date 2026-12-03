package com.terralith.rustdiag.mixin;

import com.terralith.rustdiag.Pilot;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void rustdiag$pilot(CallbackInfo ci) {
        if (!Pilot.active()) {
            return;
        }
        Input k = Pilot.keys();
        this.keyPresses = k;
        float fb = k.forward() == k.backward() ? 0f : k.forward() ? 1f : -1f;
        float lr = k.left() == k.right() ? 0f : k.left() ? 1f : -1f;
        this.moveVector = new Vec2(lr, fb).normalized();
        ci.cancel();
    }
}
