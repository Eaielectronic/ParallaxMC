package com.parallaxmc.engine.nms;

import java.util.ArrayList;
import java.util.Collection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;

public final class Frame extends ArrayList<Packet<? super ClientGamePacketListener>> {
    public Frame() {
        super();
    }

    public Frame(int capacity) {
        super(capacity);
    }

    public Frame(Collection<? extends Packet<? super ClientGamePacketListener>> c) {
        super(c);
    }
}
