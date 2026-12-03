package com.parallaxmc.render;

import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;

final class Solids {
    final Renderer renderer;

    Solids(Renderer renderer) {
        this.renderer = renderer;
    }

    public void solidState(SimWorld sw, Structure s) {
        s.solidChanged(false);
        if (s.state == 1) {
            s.sleepTick();
        } else {
            s.sleepTicks(0);
        }
        if (s.holdSolid > 0 && s.solid) {
            s.holdSolid--;
            float sp = Math.abs(s.lx) + Math.abs(s.ly) + Math.abs(s.lz) + Math.abs(s.ax) + Math.abs(s.ay) + Math.abs(s.az);
            if (!s.hasInfo || sp < 0.08f) {
                if (s.state == 1) {
                    s.holdSolid = 0;
                    s.sleepTicks(31);
                }
                return;
            }
        }
        boolean want = renderer.e.solidify && s.hasInfo && s.state == 1 && s.sleepTicks > 30 && s.parts.length == 0 && (s.solid || aligned(s));
        if (s.solid && s.hasInfo && displaced(s)) {
            want = false;
            s.sleepTicks(0);
        } else if (!want && s.solid && s.hasInfo && s.parts.length == 0) {
            float sp = Math.abs(s.lx) + Math.abs(s.ly) + Math.abs(s.lz) + Math.abs(s.ax) + Math.abs(s.ay) + Math.abs(s.az);
            if (sp < 0.03f && aligned(s)) {
                return;
            }
        }
        if (want == s.solid) {
            return;
        }
        s.solidChanged(true);
        if (want) {
            computeSolid(sw, s);
            s.settleSolid();
        } else {
            s.unsolidify();
        }
    }

    boolean displaced(Structure s) {
        if (s.solidVoxel == null || s.solidVoxel.length == 0 || s.solidPos.length == 0) {
            return false;
        }
        int i = s.solidVoxel[0];
        if (i < 0 || i >= s.n) {
            return false;
        }
        Quaternionf snap = new Quaternionf().rotateY((float) (quarter(s) * Math.PI / 2));
        Structure.localToWorld(s.vx[i] + 0.5f - s.comX, s.vy[i] + 0.5f - s.comY, s.vz[i] + 0.5f - s.comZ, s.px, s.py, s.pz, snap.x, snap.y, snap.z, snap.w, renderer.tmp);
        long at = BlockPos.asLong((int) Math.floor(renderer.tmp[0]), (int) Math.floor(renderer.tmp[1]), (int) Math.floor(renderer.tmp[2]));
        return at != s.solidPos[0];
    }

    public static int quarter(Structure s) {
        return s.quarterTurns();
    }

    public boolean aligned(Structure s) {
        return s.aligned();
    }

    public void computeSolid(SimWorld sw, Structure s) {
        int q = quarter(s);
        Quaternionf snap = new Quaternionf().rotateY((float) (q * Math.PI / 2));
        Rotation rot = switch (Math.floorMod(-q, 4)) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
        List<Long> pos = new ArrayList<>(s.exposed.length);
        IntArrayList vox = new IntArrayList();
        List<BlockState> st = new ArrayList<>(s.exposed.length);
        for (int k = 0; k < s.exposed.length; k++) {
            int i = s.exposed[k];
            Structure.localToWorld(s.vx[i] + 0.5f - s.comX, s.vy[i] + 0.5f - s.comY, s.vz[i] + 0.5f - s.comZ, s.px, s.py, s.pz, snap.x, snap.y, snap.z, snap.w, renderer.tmp);
            BlockPos bp = BlockPos.containing(renderer.tmp[0], renderer.tmp[1], renderer.tmp[2]);
            BlockState real = sw.level.getBlockStateIfLoaded(bp);
            if (real == null || !(real.isAir() || renderer.e.cells.phantom(sw.world, bp.asLong()) || (!real.getFluidState().isEmpty() && real.getCollisionShape(sw.level, bp).isEmpty()))) {
                continue;
            }
            pos.add(bp.asLong());
            vox.add(i);
            st.add(s.states[i].rotate(rot));
        }
        s.solidCells(pos.stream().mapToLong(Long::longValue).toArray(), vox.toIntArray(), st.toArray(new BlockState[0]));
    }

}
