package com.parallaxmc.engine.nms.compat;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class PacketsModern {
    private PacketsModern() {
    }

    static Packet<ClientGamePacketListener> explode(Vec3 at, Vec3 push, ParticleOptions particle, Holder<SoundEvent> sound) {
        return new ClientboundExplodePacket(at, 0.1f, 0, Optional.of(push), particle, sound, WeightedList.of(), false);
    }

    static Packet<ClientGamePacketListener> openSign(BlockPos pos, Object slot) {
        return new ClientboundOpenSignEditorPacket(pos, (SignTextSlot) slot);
    }

    static BlockPos signPos(ClientboundOpenSignEditorPacket p) {
        return p.pos();
    }

    static Object signSlot(ClientboundOpenSignEditorPacket p) {
        return p.slot();
    }

    static int chunkX(ClientboundLevelChunkWithLightPacket p) {
        return p.x();
    }

    static int chunkZ(ClientboundLevelChunkWithLightPacket p) {
        return p.z();
    }

    static double[] at(ClientboundLevelParticlesPacket p) {
        return new double[] {p.x(), p.y(), p.z()};
    }

    static boolean far(ClientboundLevelParticlesPacket p) {
        return p.overrideLimiter();
    }

    static Packet<ClientGamePacketListener> moved(ClientboundLevelParticlesPacket lp, double[] c, Quaternionf q) {
        float dx = lp.xDist(), dy = lp.yDist(), dz = lp.zDist();
        if (lp.count() == 0) {
            Vector3f d = q.transform(new Vector3f(dx, dy, dz));
            dx = d.x;
            dy = d.y;
            dz = d.z;
        }
        Vector3f m = q.transform(new Vector3f(lp.xMaxSpeed(), lp.yMaxSpeed(), lp.zMaxSpeed()));
        return new ClientboundLevelParticlesPacket(lp.particle(), lp.overrideLimiter(), lp.alwaysShow(), c[0], c[1], c[2], dx, dy, dz, m.x, m.y, m.z, lp.count(), lp.randomizationType());
    }
}
