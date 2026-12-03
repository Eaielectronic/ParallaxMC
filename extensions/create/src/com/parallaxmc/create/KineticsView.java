package com.parallaxmc.create;

import com.parallaxmc.create.Kinetics;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.render.Scene;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class KineticsView {
    private static final class State {
        Scene scene;
        double angleShown;
        double sentAngle = Double.NaN;
        int sinceUpdate;
        int lastPeriod = 1;
        double chord;
        int chordFor = -1;
    }

    private static final Map<Material, net.minecraft.world.item.ItemStack> ITEMS = new EnumMap<>(Material.class);
    private final Host plugin;
    private final Map<Integer, State> states = new HashMap<>();

    public KineticsView(Host plugin) {
        this.plugin = plugin;
    }

    private static double chordStep(Kinetics.Node n, State st) {
        if (st.chordFor == n.elems.size() && st.chord > 0) {
            return st.chord;
        }
        double r = 0;
        for (Kinetics.Elem el : n.elems) {
            if (el.spin()) {
                Vector3f c = new Vector3f(el.center());
                Vector3f ax = new Vector3f(el.axis());
                c.sub(new Vector3f(ax).mul(c.dot(ax)));
                r = Math.max(r, c.length());
            }
        }
        st.chord = r < 0.01 ? 10.0 : 2 * Math.acos(1 - Math.min(1.0, 0.006 / r));
        st.chordFor = n.elems.size();
        return st.chord;
    }

    private State st(Kinetics.Node n) {
        return states.computeIfAbsent(n.id, k -> new State());
    }

    public void tick(int tick) {
        Kinetics k = CreateModule.current == null ? null : CreateModule.current.kinetics;
        if (k == null) {
            return;
        }
        for (Iterator<Map.Entry<Integer, State>> it = states.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, State> en = it.next();
            if (!k.byId.containsKey(en.getKey())) {
                if (en.getValue().scene != null) {
                    en.getValue().scene.close();
                }
                it.remove();
            }
        }
        for (Kinetics.Node n : k.byId.values()) {
            World w = Bukkit.getWorld(n.world);
            if (w == null || !w.isChunkLoaded(n.x >> 4, n.z >> 4)) {
                continue;
            }
            if (plugin.engine.yard != null && plugin.engine.yard.isYard(w)) {
                if (st(n).scene != null) {
                    hide(n);
                }
                continue;
            }
            render(n, w, tick);
        }
    }

    public void shutdown() {
        for (State s : states.values()) {
            if (s.scene != null) {
                s.scene.close();
            }
        }
        states.clear();
    }

    private void hide(Kinetics.Node n) {
        if (st(n).scene != null) {
            st(n).scene.close();
            st(n).scene = null;
        }
        st(n).sentAngle = Double.NaN;
    }

    public static net.minecraft.world.item.ItemStack itemOf(Material m) {
        return ITEMS.computeIfAbsent(m, k -> CraftItemStack.asNMSCopy(new ItemStack(k)));
    }

    private static Quaternionf spinOf(Kinetics.Elem el, double angle) {
        return el.spin() ? new Quaternionf().fromAxisAngleRad(el.axis(), (float) angle) : new Quaternionf();
    }

    private Meta elemState(Kinetics.Node n, Kinetics.Elem el, int i, double angle, float arm, int interp) {
        Quaternionf spin = spinOf(el, angle);
        Quaternionf r = new Quaternionf(spin).mul(el.rot());
        Vector3f t = spin.transform(new Vector3f(el.center()));
        if (n.part == Kinetics.Part.DEPLOYER && i == 1) {
            t.add(new Vector3f(Kinetics.dirOf(n.facing)).mul(arm));
        }
        return Net.part(null, itemOf(el.mat()), t, r, new Vector3f(el.size()), interp, 1.2f);
    }

    private void define(Kinetics.Node n, World w) {
        if (st(n).scene == null) {
            st(n).scene = new Scene(w, n.x + 0.5, n.y + 0.5, n.z + 0.5);
            st(n).scene.range = 72;
        }
        List<EntityType<?>> kinds = new ArrayList<>();
        List<Meta> states = new ArrayList<>();
        for (int i = 0; i < n.elems.size(); i++) {
            kinds.add(EntityTypes.ITEM_DISPLAY);
            states.add(elemState(n, n.elems.get(i), i, n.angle, 0f, 0));
        }
        st(n).scene.define(kinds, states);
        st(n).sentAngle = n.angle;
        st(n).angleShown = n.angle;
        st(n).sinceUpdate = 0;
        st(n).lastPeriod = 1;
    }

    private void render(Kinetics.Node n, World w, int tick) {
        if (n.elems.isEmpty()) {
            return;
        }
        if (st(n).scene == null || st(n).scene.size() != n.elems.size()) {
            define(n, w);
            return;
        }
        float arm = 0f;
        boolean armed = false;
        if (n.part == Kinetics.Part.DEPLOYER && n.armTicks > 0) {
            n.armTicks--;
            arm = (float) Math.sin((8 - n.armTicks) / 8.0 * Math.PI) * 0.6f;
            armed = true;
        }
        st(n).sinceUpdate++;
        double rate = n.speed * Math.PI * 2 / 60.0 * 0.05;
        double sym = Math.PI * 2 / Math.max(1, n.symmetry);
        double maxStep = Math.min(Math.min(1.2, sym * 0.45), chordStep(n, st(n)));
        int period = Math.abs(rate) < 1e-6 ? 1 : (int) Math.max(1, Math.min(20, Math.floor(maxStep / Math.abs(rate))));
        if (!st(n).scene.watched()) {
            period = Math.max(period, 20);
        }
        double drift = n.angle - st(n).sentAngle + rate * (st(n).lastPeriod - st(n).sinceUpdate);
        if (!armed && st(n).sinceUpdate < st(n).lastPeriod && Math.abs(drift) < 0.02 + Math.abs(rate) * 2) {
            return;
        }
        double predicted = n.angle + rate * period;
        double step = predicted - st(n).sentAngle;
        if (Math.abs(step) < 1e-5 && !armed) {
            st(n).sinceUpdate = 0;
            st(n).lastPeriod = 1;
            return;
        }
        int dur = armed ? 1 : period;
        st(n).sinceUpdate = 0;
        st(n).lastPeriod = dur;
        double shown = Math.abs(step) > sym / 2 && n.symmetry > 1 ? Math.IEEEremainder(step, sym) : step;
        if (Math.abs(step) > Math.PI * 4) {
            shown = Math.IEEEremainder(step, sym);
        }
        st(n).sentAngle = predicted;
        double target = st(n).angleShown + shown;
        st(n).angleShown = target;
        for (int i = 0; i < n.elems.size(); i++) {
            Kinetics.Elem el = n.elems.get(i);
            boolean arm1 = n.part == Kinetics.Part.DEPLOYER && i == 1;
            if (!el.spin() && !arm1) {
                continue;
            }
            var full = elemState(n, el, i, target, arm, 0);
            Quaternionf spin = spinOf(el, target);
            Quaternionf r = new Quaternionf(spin).mul(el.rot());
            Vector3f t = spin.transform(new Vector3f(el.center()));
            if (arm1) {
                t.add(new Vector3f(Kinetics.dirOf(n.facing)).mul(arm));
            }
            Meta delta = new Meta();
            delta.put(Net.TRANSLATION, t);
            delta.put(Net.LEFT_ROT, r);
            delta.put(Net.INTERP_START, 0);
            delta.put(Net.INTERP_DURATION, dur);
            st(n).scene.update(i, delta, full);
        }
    }
}
