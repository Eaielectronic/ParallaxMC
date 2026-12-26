package com.parallaxmc.engine.player;

import com.parallaxmc.engine.Observer;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.nms.Echo;
import com.parallaxmc.engine.nms.Frame;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.World;

public final class Session implements Observer {
    public interface Part {
        void forget();
    }

    public final UUID uuid;
    public World world;
    public final Set<Structure> spawned = new HashSet<>();
    public final Map<Integer, int[]> extraRiders = new HashMap<>();
    public final Frame out = new Frame();
    public final Echo echo = new Echo();
    public int moves;
    public int grounded = Integer.MIN_VALUE;
    public Part render;
    public Part vertex;

    public Session(UUID uuid, World world) {
        this.uuid = uuid;
        this.world = world;
    }

    @Override
    public UUID uuid() {
        return uuid;
    }

    public int[] riders(Structure s) {
        int[] extra = extraRiders.get(s.id);
        if (extra == null || extra.length == 0) {
            return s.riderIds;
        }
        int[] all = Arrays.copyOf(s.riderIds, s.riderIds.length + extra.length);
        System.arraycopy(extra, 0, all, s.riderIds.length, extra.length);
        return all;
    }

    public void forget() {
        echo.rest();
        for (Structure s : spawned) {
            s.viewers.remove(this);
        }
        spawned.clear();
        if (render != null) {
            render.forget();
        }
        if (vertex != null) {
            vertex.forget();
        }
    }
}
