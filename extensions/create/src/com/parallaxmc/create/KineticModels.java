package com.parallaxmc.create;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import com.parallaxmc.engine.model.Models;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.inventory.ItemStack;

public final class KineticModels {
    private KineticModels() {
    }

    static Kinetics.Elem box(Material m, float cx, float cy, float cz, float sx, float sy, float sz, float yaw, boolean spin) {
        return new Kinetics.Elem(m, new Vector3f(cx, cy, cz), new Vector3f(sx, sy, sz), new Quaternionf().rotateY(yaw), spin, new Vector3f(0, 1, 0), 1f);
    }

    public static final Material LIGHT = Material.PACKED_MUD;

    public static final Material DARK = Material.BROWN_TERRACOTTA;

    static void rod(List<Kinetics.Elem> m) {
        m.add(box(DARK, 0, 0, 0, 0.24f, 0.996f, 0.24f, 0, true));
        m.add(box(LIGHT, 0, 0, 0, 0.25f, 1f, 0.13f, 0, true));
        m.add(box(LIGHT, 0, 0, 0, 0.13f, 1f, 0.25f, 0, true));
    }

    static void ring(List<Kinetics.Elem> out, Material m, int count, float radius, float y, float sx, float sy, float sz, float phase) {
        for (int k = 0; k < count; k++) {
            float a = (float) (phase + k * Math.PI * 2 / count);
            out.add(box(m, (float) Math.cos(a) * radius, y, (float) Math.sin(a) * radius, sx, sy, sz, -a, true));
        }
    }

    public static List<Kinetics.Elem> model(Kinetics.Part p) {
        List<Kinetics.Elem> m = new ArrayList<>();
        switch (p) {
            case SHAFT -> rod(m);
            case COG -> {
                rod(m);
                m.add(box(Material.SPRUCE_PLANKS, 0, 0, 0, 0.8f, 0.22f, 0.8f, 0, true));
                m.add(box(Material.SPRUCE_PLANKS, 0, 0, 0, 0.79f, 0.21f, 0.79f, (float) (Math.PI / 4), true));
                for (int k = 0; k < 4; k++) {
                    m.add(box(DARK, 0, 0, 0, 1.12f, 0.2f, 0.16f, (float) -(Math.PI / 8 + k * Math.PI / 4), true));
                }
            }
            case LARGE_COG -> {
                rod(m);
                m.add(box(Material.SPRUCE_PLANKS, 0, 0, 0, 1.45f, 0.22f, 1.45f, 0, true));
                m.add(box(Material.SPRUCE_PLANKS, 0, 0, 0, 1.44f, 0.21f, 1.44f, (float) (Math.PI / 4), true));
                for (int k = 0; k < 8; k++) {
                    m.add(box(DARK, 0, 0, 0, 2.09f, 0.2f, 0.17f, (float) -(Math.PI / 16 + k * Math.PI / 8), true));
                }
                m.add(box(DARK, 0, 0.12f, 0, 0.5f, 0.06f, 0.5f, 0, true));
            }
            case GEARBOX -> {
                m.add(box(Material.POLISHED_ANDESITE, 0, 0, 0, 0.86f, 0.86f, 0.86f, 0, false));
                for (int k = 0; k < 4; k++) {
                    float a = (float) (k * Math.PI / 2 + Math.PI / 4);
                    m.add(box(DARK, (float) Math.cos(a) * 0.43f, 0, (float) Math.sin(a) * 0.43f, 0.16f, 0.96f, 0.16f, 0, false));
                }
            }
            case MOTOR -> {
                m.add(box(Material.PURPUR_BLOCK, 0, -0.08f, 0, 0.86f, 0.8f, 0.86f, 0, false));
                m.add(box(Material.AMETHYST_BLOCK, 0, -0.08f, 0, 0.92f, 0.2f, 0.92f, 0, false));
                m.add(box(LIGHT, 0, 0.4f, 0, 0.25f, 0.2f, 0.25f, 0, true));
            }
            case CRANK -> {
                rod(m);
                m.add(box(LIGHT, 0.2f, 0.36f, 0, 0.55f, 0.1f, 0.14f, 0, true));
                m.add(box(DARK, 0.42f, 0.5f, 0, 0.12f, 0.3f, 0.12f, 0, true));
            }
            case WATER_WHEEL -> {
                rod(m);
                for (int k = 0; k < 4; k++) {
                    m.add(box(LIGHT, 0, 0, 0, 2.6f, 0.14f, 0.14f, (float) (k * Math.PI / 4), true));
                }
                ring(m, Material.OAK_PLANKS, 8, 1.3f, 0, 0.12f, 0.8f, 0.62f, 0);
                ring(m, DARK, 16, 1.02f, 0.3f, 0.1f, 0.12f, 0.42f, (float) (Math.PI / 16));
                ring(m, DARK, 16, 1.02f, -0.3f, 0.1f, 0.12f, 0.42f, (float) (Math.PI / 16));
            }
            case ENGINE -> {
                m.add(box(Material.IRON_BLOCK, 0, -0.25f, 0, 0.9f, 0.5f, 0.9f, 0, false));
                m.add(box(Material.COPPER_BLOCK, 0, 0.05f, 0, 0.5f, 0.5f, 0.5f, 0, false));
                m.add(box(LIGHT, 0, 0.42f, 0, 0.25f, 0.16f, 0.25f, 0, true));
                m.add(box(DARK, 0, 0.36f, 0, 0.75f, 0.08f, 0.2f, 0, true));
                m.add(box(DARK, 0, 0.36f, 0, 0.75f, 0.08f, 0.2f, (float) (Math.PI / 2), true));
            }
            case BEARING -> {
                m.add(box(Material.POLISHED_ANDESITE, 0, -0.12f, 0, 0.98f, 0.74f, 0.98f, 0, false));
                m.add(box(Material.SPRUCE_PLANKS, 0, 0.37f, 0, 0.94f, 0.24f, 0.94f, 0, true));
                m.add(box(LIGHT, 0, 0.37f, 0, 0.3f, 0.26f, 0.3f, 0, true));
            }
            case FAN -> {
                m.add(box(Material.POLISHED_ANDESITE, 0, -0.35f, 0, 0.96f, 0.26f, 0.96f, 0, false));
                for (int k = 0; k < 4; k++) {
                    float a = (float) (k * Math.PI / 2 + Math.PI / 4);
                    m.add(box(Material.POLISHED_ANDESITE, (float) Math.cos(a) * 0.44f, 0.08f, (float) Math.sin(a) * 0.44f, 0.1f, 0.62f, 0.1f, 0, false));
                }
                m.add(box(LIGHT, 0, 0.1f, 0, 0.22f, 0.3f, 0.22f, 0, true));
                for (int k = 0; k < 4; k++) {
                    float a = (float) (k * Math.PI / 2);
                    m.add(box(Material.IRON_BLOCK, (float) Math.cos(a) * 0.22f, 0.1f, (float) Math.sin(a) * 0.22f, 0.4f, 0.04f, 0.16f, -a, true));
                }
            }
            case DEPLOYER -> {
                m.add(box(Material.POLISHED_ANDESITE, 0, -0.1f, 0, 0.94f, 0.8f, 0.94f, 0, false));
                m.add(box(Material.IRON_BLOCK, 0, 0.38f, 0, 0.3f, 0.24f, 0.3f, 0, false));
            }
            case DRILL -> {
                m.add(box(Material.POLISHED_ANDESITE, 0, -0.2f, 0, 0.94f, 0.6f, 0.94f, 0, false));
                m.add(box(Material.IRON_BLOCK, 0, 0.18f, 0, 0.5f, 0.2f, 0.5f, 0, true));
                m.add(box(Material.IRON_BLOCK, 0, 0.33f, 0, 0.32f, 0.16f, 0.32f, (float) (Math.PI / 4), true));
                m.add(box(Material.IRON_BLOCK, 0, 0.46f, 0, 0.14f, 0.14f, 0.14f, 0, true));
            }
            case BOILER -> {
            }
        }
        return m;
    }

    public static List<Kinetics.Elem> elemsFor(Kinetics.Part part, int facing) {
        return elemsFor(part, facing, model(part));
    }

    public static List<Kinetics.Elem> elemsFor(Kinetics.Part part, int facing, List<Kinetics.Elem> model) {
        List<Kinetics.Elem> out = new ArrayList<>();
        Vector3f up = part.directional ? Kinetics.dirOf(facing) : Kinetics.axisUnit(facing / 2);
        Quaternionf base = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), up);
        Vector3f spinAxis = Kinetics.axisUnit(facing / 2);
        for (Kinetics.Elem el : model) {
            Vector3f c = base.transform(new Vector3f(el.center()));
            Quaternionf r = new Quaternionf(base).mul(el.rot());
            out.add(new Kinetics.Elem(el.mat(), c, el.size(), r, el.spin(), spinAxis, 1f));
        }
        if (part == Kinetics.Part.BOILER) {
            out.add(new Kinetics.Elem(Material.WAXED_COPPER_BLOCK, new Vector3f(), new Vector3f(1), new Quaternionf(), false, spinAxis, 1f));
        }
        return out;
    }

    public static String modelName(Kinetics.Node n) {
        return "kinetic/" + n.part.name() + "/" + n.facing + (n.skin != null ? "/" + n.skin : "");
    }

    public static Models.Model modelNamed(String name) {
        if (name == null || !name.startsWith("kinetic/")) {
            return null;
        }
        String[] t = name.split("/");
        Kinetics.Part p;
        int facing;
        try {
            p = Kinetics.Part.valueOf(t[1]);
            facing = Integer.parseInt(t[2]);
        } catch (RuntimeException ex) {
            return null;
        }
        String skin = t.length > 3 ? t[3] : null;
        List<Kinetics.Elem> base = skin != null && Kinetics.skinner != null ? Kinetics.skinner.apply(p, skin) : null;
        Models.Model m = new Models.Model(name);
        m.facing = false;
        m.replace = true;
        for (Kinetics.Elem el : KineticModels.elemsFor(p, facing, base != null ? base : KineticModels.model(p))) {
            Models.PartDef d = new Models.PartDef();
            d.item = CraftItemStack.asNMSCopy(new ItemStack(el.mat()));
            Vector3f c = new Vector3f(el.center()).add(0.5f, 0.5f, 0.5f);
            Vector3f h = new Vector3f(el.size()).mul(0.5f);
            d.from = new Vector3f(c).sub(h);
            d.to = new Vector3f(c).add(h);
            d.rot = new Quaternionf(el.rot());
            d.origin = new Vector3f(c);
            if (el.spin()) {
                d.anim = Models.ANIM_SPIN;
                d.source = Models.SRC_KINETIC;
                d.axis = new Vector3f(el.axis());
                d.pivot = new Vector3f(0.5f, 0.5f, 0.5f);
                d.rate = el.mul();
            }
            m.parts.add(d);
        }
        if (base == null || skin == null || Kinetics.skinner != null) {
            Models.all.put(name, m);
        }
        return m;
    }
}
