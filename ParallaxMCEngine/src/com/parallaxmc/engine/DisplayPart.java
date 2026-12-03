package com.parallaxmc.engine;

import com.parallaxmc.engine.model.Models;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class DisplayPart {
    public final Models.PartDef def;
    public final Vector3f t;
    public final Quaternionf r;
    public final Vector3f scale;
    public final Vector3f pivot;
    public final Vector3f axis;
    public float angle;
    public float sentAngle;
    public int id;
    public int voxel = -1;
    public Object link;

    public DisplayPart(Models.PartDef def, Vector3f t, Quaternionf r, Vector3f scale, Vector3f pivot, Vector3f axis) {
        this.def = def;
        this.t = t;
        this.r = r;
        this.scale = scale;
        this.pivot = pivot;
        this.axis = axis;
    }

    public Quaternionf spin() {
        return angle == 0f ? new Quaternionf() : new Quaternionf().rotateAxis(angle, axis.x, axis.y, axis.z);
    }
}
