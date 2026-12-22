package com.parallaxmc.engine.nms;

import java.util.ArrayList;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;

public final class Meta extends ArrayList<DataValue<?>> {
    public Meta() {
        super(8);
    }

    Meta(int size) {
        super(size);
    }

    public <T> Meta put(EntityDataAccessor<T> key, T value) {
        add(DataValue.create(key, value));
        return this;
    }
}
