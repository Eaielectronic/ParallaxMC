package com.terralith.rustdiag.mixin;

import com.terralith.rustdiag.Diag;
import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @Unique
    private Vec3 rustdiag$before;
    @Unique
    private Vec3 rustdiag$request;
    @Unique
    private String rustdiag$shapes;
    @Unique
    private int rustdiag$ignored;

    @Inject(method = "move", at = @At("HEAD"))
    private void rustdiag$head(MoverType type, Vec3 delta, CallbackInfo ci) {
        if (!Diag.on()) {
            rustdiag$before = null;
            return;
        }
        LocalPlayer p = (LocalPlayer) (Object) this;
        rustdiag$before = p.position();
        rustdiag$request = delta;
        List<VoxelShape> list = p.level().getEntityCollisions(p, p.getBoundingBox().expandTowards(delta));
        rustdiag$shapes = Diag.shapes(list);
        net.minecraft.world.phys.AABB me = p.getBoundingBox().deflate(1e-7);
        int ign = 0;
        for (VoxelShape s : list) {
            if (!s.isEmpty() && s.bounds().intersects(me)) {
                ign++;
            }
        }
        rustdiag$ignored = ign;
    }

    @Inject(method = "move", at = @At("RETURN"))
    private void rustdiag$tail(MoverType type, Vec3 delta, CallbackInfo ci) {
        if (rustdiag$before == null || delta.lengthSqr() < 1e-10) {
            return;
        }
        LocalPlayer p = (LocalPlayer) (Object) this;
        Vec3 got = p.position().subtract(rustdiag$before);
        Diag.line("MV type=" + type + " req=" + Diag.v(rustdiag$request) + " got=" + Diag.v(got) + " hc=" + (p.horizontalCollision ? 1 : 0) + " vc=" + (p.verticalCollision ? 1 : 0)
            + " g=" + (p.onGround() ? 1 : 0) + " ign=" + rustdiag$ignored + " t=" + com.terralith.rustdiag.Ride.t(System.nanoTime()) + " ents=" + rustdiag$shapes);
        rustdiag$before = null;
    }
}
