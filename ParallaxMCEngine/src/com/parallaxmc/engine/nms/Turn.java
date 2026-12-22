package com.parallaxmc.engine.nms;

import com.parallaxmc.engine.Structure;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import org.joml.Quaternionf;

public final class Turn {
    private static final DataValue<?> START = DataValue.create(Net.INTERP_START, 0);

    private final Quaternionf q;
    private final DataValue<?> duration;
    private final DataValue<?>[] rotations = new DataValue<?>[32];

    public Turn(Quaternionf q, int ticks) {
        this.q = q;
        duration = ticks < 0 ? null : DataValue.create(Net.INTERP_DURATION, ticks);
    }

    public Meta of(Structure s, int voxel) {
        int o = s.o(voxel);
        if (rotations[o] == null) {
            rotations[o] = DataValue.create(Net.LEFT_ROT, new Quaternionf(s.rot(voxel, q)));
        }
        Meta v = new Meta(4);
        if (duration != null) {
            v.add(duration);
        }
        v.add(DataValue.create(Net.TRANSLATION, s.translation(voxel, q, true)));
        v.add(rotations[o]);
        v.add(START);
        return v;
    }
}
