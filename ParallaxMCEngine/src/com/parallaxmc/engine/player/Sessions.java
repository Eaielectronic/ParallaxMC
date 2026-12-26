package com.parallaxmc.engine.player;

import com.parallaxmc.engine.Observer;
import com.parallaxmc.engine.Structure;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.entity.Player;

public final class Sessions {
    private final Map<UUID, Session> all = new HashMap<>();

    public Session of(Player p) {
        Session s = all.get(p.getUniqueId());
        if (s == null) {
            s = new Session(p.getUniqueId(), p.getWorld());
            all.put(p.getUniqueId(), s);
        } else if (s.world != p.getWorld()) {
            s.forget();
            s.world = p.getWorld();
        }
        return s;
    }

    public Session get(UUID id) {
        return all.get(id);
    }

    public Session get(Player p) {
        return all.get(p.getUniqueId());
    }

    public Session remove(UUID id) {
        return all.remove(id);
    }

    public void close() {
        for (Session s : all.values()) {
            s.echo.close();
        }
    }

    public Collection<Session> all() {
        return all.values();
    }

    public static List<Session> watchers(Structure s) {
        List<Session> out = new ArrayList<>(s.viewers.size());
        for (Observer o : s.viewers) {
            out.add((Session) o);
        }
        return out;
    }
}
