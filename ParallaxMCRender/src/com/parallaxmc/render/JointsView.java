package com.parallaxmc.render;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.engine.player.Session;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.SimWorld;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.entity.EntityTypes;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class JointsView {
    private static final class Rope {
        final int id;
        final Set<Session> shown = new HashSet<>();

        Rope(int id) {
            this.id = id;
        }
    }

    private final Engine engine;
    private final Map<Integer, Rope> ropes = new HashMap<>();
    private final double[] a = new double[3];
    private final double[] b = new double[3];

    public JointsView(Engine engine) {
        this.engine = engine;
    }

    public void sweep() {
        for (Iterator<Map.Entry<Integer, Rope>> it = ropes.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Rope> en = it.next();
            if (engine.joints.all.containsKey(en.getKey())) {
                continue;
            }
            for (Session v : en.getValue().shown) {
                Player o = Bukkit.getPlayer(v.uuid);
                if (o != null) {
                    Net.send(Net.handle(o), List.of(Net.remove(new int[] {en.getValue().id})));
                }
            }
            it.remove();
        }
    }

    public void forgetViewer(Session v) {
        for (Rope r : ropes.values()) {
            r.shown.remove(v);
        }
    }

    public void render(SimWorld sw, Session v) {
        for (Joints.Joint j : engine.joints.all.values()) {
            if (j.kind != Joints.ROPE || j.a.world != sw) {
                continue;
            }
            Rope r = ropes.computeIfAbsent(j.id, k -> new Rope(Bukkit.getUnsafe().nextEntityId(sw.world)));
            boolean see = v.spawned.contains(j.a) && !j.a.solid && j.a.hasInfo;
            if (!see) {
                if (r.shown.remove(v)) {
                    v.out.add(Net.remove(new int[] {r.id}));
                }
                continue;
            }
            j.a.worldOfLocalGrid((float) j.ga[0], (float) j.ga[1], (float) j.ga[2], a);
            if (j.b == null) {
                b[0] = j.gb[0];
                b[1] = j.gb[1];
                b[2] = j.gb[2];
            } else {
                j.b.worldOfLocalGrid((float) j.gb[0], (float) j.gb[1], (float) j.gb[2], b);
            }
            Vector3f dir = new Vector3f((float) (b[0] - a[0]), (float) (b[1] - a[1]), (float) (b[2] - a[2]));
            float len = dir.length();
            Quaternionf q = len < 1e-4f ? new Quaternionf() : new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(dir).div(len));
            Vector3f tr = q.transform(new Vector3f(-0.5f, 0f, -0.5f));
            if (r.shown.add(v)) {
                v.out.add(Net.spawn(r.id, EntityTypes.BLOCK_DISPLAY, a[0], a[1], a[2]));
                v.out.add(Net.data(r.id, Net.part(Models.state(Material.IRON_CHAIN), null, tr, q, new Vector3f(1f, len, 1f), 1, engine.viewRange)));
            } else {
                v.out.add(Net.teleport(r.id, a[0], a[1], a[2]));
                v.out.add(Net.data(r.id, Net.rotationScaled(tr, q, new Vector3f(1f, len, 1f))));
            }
        }
    }
}
