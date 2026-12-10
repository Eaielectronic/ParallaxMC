package com.parallaxmc.engine.ui;

import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.model.Models;
import com.parallaxmc.engine.physics.Joints;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.physics.SimWorld;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;

public final class Showcase {
    final Commands commands;

    Showcase(Commands commands) {
        this.commands = commands;
    }

    Structure part(SimWorld sw, String name, int kind, int flags, List<int[]> cells, Material[] mats, double ox, double oy, double oz) {
        return part(sw, name, kind, flags, cells, mats, ox, oy, oz, false);
    }

    Structure part(SimWorld sw, String name, int kind, int flags, List<int[]> cells, Material[] mats, double ox, double oy, double oz, boolean rolling) {
        List<short[]> vox = new ArrayList<>();
        List<BlockState> st = new ArrayList<>();
        for (int[] c : cells) {
            vox.add(new short[] {(short) c[0], (short) c[1], (short) c[2]});
            st.add(c.length > 3 && c[3] >= 0 ? (c.length > 4 ? Shapes.seat(mats[c[3]]) : Models.state(mats[c[3]])) : Models.state(mats[0]));
        }
        Structure s = new Structure(commands.e().newId(), sw, name, kind, flags, vox, st);
        if (rolling) {
            s.angularDamping = 1.5f;
            s.linearDamping = 0.1f;
        }
        commands.e().add(s, ox, oy, oz, new Quaternionf());
        return s;
    }

    Structure many(Player p, Material mat, int count) {
        SimWorld sw = commands.e().world(p.getWorld());
        Location l = p.getLocation();
        Vector f = l.getDirection().setY(0);
        if (f.lengthSquared() < 1e-6) f = new Vector(0, 0, 1);
        f.normalize();
        int side = (int) Math.ceil(Math.sqrt(count));
        double ox = Math.floor(l.getX() + f.getX() * (side + 3) - side);
        double oz = Math.floor(l.getZ() + f.getZ() * (side + 3) - side);
        double oy = Math.floor(l.getY()) + 1;
        String name = mat.getKey().getKey();
        Structure first = null;
        for (int i = 0; i < count; i++) {
            int layer = i / (side * side), at = i % (side * side);
            Structure st = part(sw, name, Structure.DYNAMIC, Structure.F_BUOYANCY, List.<int[]>of(new int[] {0, 0, 0, 0}), new Material[] {mat}, ox + (at % side) * 2, oy + layer * 2, oz + (at / side) * 2);
            if (first == null) first = st;
        }
        return first;
    }

    Structure vehicle(SimWorld sw, String name, List<int[]> body, Material[] mats, double ox, double oy, double oz, int[][] wheels, int size, double axleY, float speed) {
        Structure chassis = part(sw, name, Structure.DYNAMIC, 0, body, mats, ox, oy, oz);
        if (name.equals("kart")) {
            chassis.attach.add(new Structure.Attach(body.size() - 1, "helm", Direction.SOUTH.get3DDataValue()));
            commands.e().render.restyled(chassis);
        }
        double r = size / 2.0;
        for (int[] w : wheels) {
            List<int[]> cells = new ArrayList<>();
            for (int y = 0; y < size; y++) for (int z = 0; z < size; z++) cells.add(new int[] {0, y, z, (y == size / 2 && z == size / 2 && size > 1) ? 1 : 0});
            double wy = oy + axleY - r;
            Structure wheel = part(sw, "wheel", Structure.DYNAMIC, Structure.F_ROUND, cells, new Material[] {Material.BLACK_CONCRETE, Material.LIGHT_GRAY_CONCRETE}, ox + w[0], wy, oz + w[1] - (size - 1) / 2.0);
            if (size == 1) {
                wheel.attach.add(new Structure.Attach(0, "wheel", Direction.EAST.get3DDataValue()));
                commands.e().render.restyled(wheel);
            }
            commands.e().joints.grid(wheel, chassis, Joints.HINGE, new double[] {0.5, r, r}, new double[] {w[0] + 0.5, axleY, w[1] + 0.5}, new float[] {1, 0, 0}, new float[] {1, 0, 0}, 0, speed, true);
        }
        return chassis;
    }

    public static final List<String> SHOWCASE = List.of("car", "windmill", "pendulum", "door", "truck", "kart", "bus", "tank", "monster", "ferris", "chainbridge", "seesaw", "bowling", "jenga", "stress", "rain");

    Structure showcase(Player p, String kind, int size) {
        SimWorld sw = commands.e().world(p.getWorld());
        Location l = p.getLocation();
        Vector f = l.getDirection().setY(0);
        if (f.lengthSquared() < 1e-6) f = new Vector(0, 0, 1);
        f.normalize().multiply(5);
        double ox = Math.floor(l.getX() + f.getX());
        double oy = Math.floor(l.getY());
        double oz = Math.floor(l.getZ() + f.getZ());
        Joints jt = commands.e().joints;
        switch (kind) {
            case "car" -> {
                List<int[]> body = new ArrayList<>();
                for (int x = 0; x < 5; x++) for (int z = 0; z < 8; z++) body.add(new int[] {x, 0, z, (x == 0 || x == 4 || z == 0 || z == 7) ? 1 : 0});
                for (int x = 1; x < 4; x++) body.add(new int[] {x, 1, 7, 2});
                for (int x = 0; x < 5; x += 4) for (int z = 0; z < 8; z += 7) body.add(new int[] {x, 1, z, 1});
                body.add(new int[] {2, 1, 3, 3, 1});
                body.add(new int[] {1, 1, 1, 3, 1});
                body.add(new int[] {3, 1, 1, 3, 1});
                return vehicle(sw, "voiture", body, new Material[] {Material.RED_CONCRETE, Material.BLACK_CONCRETE, Material.GLASS, Material.SPRUCE_STAIRS}, ox, oy + 1, oz, new int[][] {{-1, 1}, {-1, 6}, {5, 1}, {5, 6}}, 3, 0.5, 8f);
            }
            case "truck" -> {
                List<int[]> body = new ArrayList<>();
                for (int x = 0; x < 5; x++) for (int z = 0; z < 13; z++) body.add(new int[] {x, 0, z, z >= 9 ? 0 : 1});
                for (int x = 0; x < 5; x++) for (int z = 9; z < 13; z++) for (int y = 1; y <= 3; y++) {
                    boolean wall = x == 0 || x == 4 || z == 9 || z == 12 || y == 3;
                    if (!wall) continue;
                    body.add(new int[] {x, y, z, (z == 12 && y == 2 && x > 0 && x < 4) || ((x == 0 || x == 4) && y == 2 && z > 9) ? 2 : 0});
                }
                body.add(new int[] {2, 1, 11, 3, 1});
                body.add(new int[] {1, 1, 10, 3, 1});
                body.add(new int[] {3, 1, 10, 3, 1});
                for (int z = 0; z < 9; z++) {
                    body.add(new int[] {0, 1, z, 4});
                    body.add(new int[] {4, 1, z, 4});
                }
                for (int x = 1; x < 4; x++) body.add(new int[] {x, 1, 0, 4});
                body.removeIf(c -> c[1] == 1 && c[2] == 10 && c[0] == 2 && c.length == 4);
                return vehicle(sw, "camion", body, new Material[] {Material.BLUE_CONCRETE, Material.GRAY_CONCRETE, Material.LIGHT_BLUE_STAINED_GLASS, Material.SPRUCE_STAIRS, Material.OAK_FENCE}, ox, oy + 1, oz, new int[][] {{-1, 1}, {-1, 5}, {-1, 10}, {5, 1}, {5, 5}, {5, 10}}, 3, 0.5, 7f);
            }
            case "kart" -> {
                List<int[]> body = new ArrayList<>();
                for (int x = 0; x < 3; x++) for (int z = 0; z < 5; z++) body.add(new int[] {x, 0, z, (z == 4 || z == 0) ? 1 : 0});
                body.add(new int[] {1, 1, 1, 3, 1});
                body.add(new int[] {1, 1, 3, 2});
                return vehicle(sw, "kart", body, new Material[] {Material.LIME_CONCRETE, Material.BLACK_CONCRETE, Material.IRON_BLOCK, Material.BIRCH_STAIRS}, ox, oy + 0.3, oz, new int[][] {{-1, 0}, {-1, 4}, {3, 0}, {3, 4}}, 1, 0.2, 26f);
            }
            case "bus" -> {
                List<int[]> body = new ArrayList<>();
                for (int x = 0; x < 5; x++) for (int z = 0; z < 15; z++) body.add(new int[] {x, 0, z, 1});
                for (int z = 0; z < 15; z++) for (int y = 1; y <= 3; y++) {
                    int m = y == 2 && z % 3 != 0 ? 2 : 0;
                    body.add(new int[] {0, y, z, m});
                    body.add(new int[] {4, y, z, m});
                }
                for (int x = 1; x < 4; x++) for (int y = 1; y <= 3; y++) {
                    body.add(new int[] {x, y, 14, y == 2 ? 2 : 0});
                    body.add(new int[] {x, y, 0, 0});
                }
                for (int x = 0; x < 5; x++) for (int z = 0; z < 15; z++) body.add(new int[] {x, 4, z, 0});
                body.add(new int[] {2, 1, 12, 3, 1});
                for (int z = 2; z <= 10; z += 2) {
                    body.add(new int[] {1, 1, z, 3, 1});
                    body.add(new int[] {3, 1, z, 3, 1});
                }
                return vehicle(sw, "bus", body, new Material[] {Material.YELLOW_CONCRETE, Material.GRAY_CONCRETE, Material.GLASS, Material.SPRUCE_STAIRS}, ox, oy + 1, oz, new int[][] {{-1, 2}, {-1, 7}, {-1, 12}, {5, 2}, {5, 7}, {5, 12}}, 3, 0.5, 7f);
            }
            case "tank" -> {
                List<int[]> body = new ArrayList<>();
                for (int x = 0; x < 5; x++) for (int z = 0; z < 9; z++) for (int y = 0; y < 2; y++) if (y == 0 || x == 0 || x == 4 || z == 0 || z == 8) body.add(new int[] {x, y, z, 0});
                for (int x = 1; x < 4; x++) for (int z = 3; z < 6; z++) body.add(new int[] {x, 2, z, 1});
                body.add(new int[] {2, 2, 6, 1});
                body.add(new int[] {2, 3, 4, 3, 1});
                Structure t = vehicle(sw, "tank", body, new Material[] {Material.GREEN_CONCRETE, Material.MOSS_BLOCK, Material.IRON_BLOCK, Material.DARK_OAK_STAIRS}, ox, oy + 1, oz, new int[][] {{-1, 1}, {-1, 4}, {-1, 7}, {5, 1}, {5, 4}, {5, 7}}, 3, 0.5, 6f);
                t.attach.add(new Structure.Attach(body.size() - 2, "cannon", Direction.SOUTH.get3DDataValue()));
                commands.e().render.restyled(t);
                return t;
            }
            case "monster" -> {
                List<int[]> body = new ArrayList<>();
                for (int x = 0; x < 5; x++) for (int z = 0; z < 9; z++) body.add(new int[] {x, 0, z, (x == 0 || x == 4) ? 1 : 0});
                for (int x = 1; x < 4; x++) for (int y = 1; y <= 2; y++) body.add(new int[] {x, y, 6, y == 2 ? 2 : 0});
                body.add(new int[] {2, 1, 4, 3, 1});
                return vehicle(sw, "monster", body, new Material[] {Material.ORANGE_CONCRETE, Material.BLACK_CONCRETE, Material.GLASS, Material.ACACIA_STAIRS}, ox, oy + 3, oz, new int[][] {{-1, 1}, {-1, 7}, {5, 1}, {5, 7}}, 5, 0.5, 6f);
            }
            case "ferris" -> {
                int cx = (int) ox + 7;
                int cy = (int) oy + 9;
                int cz = (int) oz + 4;
                List<int[]> frame = new ArrayList<>();
                for (int y = 0; y < 9; y++) {
                    frame.add(new int[] {0, y, 0, 0});
                    frame.add(new int[] {0, y, 6, 0});
                }
                frame.add(new int[] {0, 9, 0, 1});
                frame.add(new int[] {0, 9, 1, 1});
                frame.add(new int[] {0, 9, 5, 1});
                frame.add(new int[] {0, 9, 6, 1});
                part(sw, "support", Structure.FIXED, 0, frame, new Material[] {Material.WHITE_CONCRETE, Material.IRON_BLOCK}, cx, oy, cz - 3);
                List<int[]> ring = new ArrayList<>();
                Set<Long> seen = new HashSet<>();
                for (int k = 0; k < 160; k++) {
                    double a = k * Math.PI * 2 / 160;
                    int x = (int) Math.round(Math.cos(a) * 6);
                    int y = (int) Math.round(Math.sin(a) * 6);
                    if (seen.add(Structure.key(x, y, 0))) ring.add(new int[] {x, y, 0, k % 20 < 10 ? 0 : 1});
                }
                for (int k = 0; k < 3; k++) for (int r = -5; r <= 5; r++) {
                    double a = k * Math.PI / 3;
                    int x = (int) Math.round(Math.cos(a) * r);
                    int y = (int) Math.round(Math.sin(a) * r);
                    if (seen.add(Structure.key(x, y, 0))) ring.add(new int[] {x, y, 0, 2});
                }
                Structure wheel = part(sw, "ferris wheel", Structure.DYNAMIC, 0, ring, new Material[] {Material.RED_CONCRETE, Material.WHITE_CONCRETE, Material.IRON_BLOCK}, cx, cy, cz);
                jt.grid(wheel, null, Joints.HINGE, new double[] {0.5, 0.5, 0.5}, new double[] {cx + 0.5, cy + 0.5, cz + 0.5}, new float[] {0, 0, 1}, new float[] {0, 0, 1}, 0, 0.25f, false);
                for (int k = 0; k < 6; k++) {
                    double a = k * Math.PI / 3 + Math.PI / 6;
                    double rx = 0.5 + Math.cos(a) * 6;
                    double ry = 0.5 + Math.sin(a) * 6;
                    List<int[]> g = new ArrayList<>();
                    for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) g.add(new int[] {x, 0, z, 0});
                    g.add(new int[] {1, 1, 1, 1, 1});
                    Structure gd = part(sw, "gondola", Structure.DYNAMIC, 0, g, new Material[] {Material.LIGHT_BLUE_CONCRETE, Material.QUARTZ_STAIRS}, cx + rx - 1.5, cy + ry - 2.6, cz + 0.5 - 1.5);
                    jt.grid(gd, wheel, Joints.BALL, new double[] {1.5, 2.6, 1.5}, new double[] {rx, ry, 0.5}, new float[] {0, 1, 0}, new float[] {0, 1, 0}, 0, 0, false);
                }
                return wheel;
            }
            case "chainbridge" -> {
                int n = size > 0 ? Math.max(4, Math.min(30, size)) : 12;
                List<int[]> post = new ArrayList<>();
                for (int y = 0; y < 4; y++) for (int z = 0; z < 3; z++) post.add(new int[] {0, y, z, 0});
                part(sw, "pillar", Structure.FIXED, 0, post, new Material[] {Material.STONE_BRICKS}, ox - 1, oy, oz);
                part(sw, "pillar", Structure.FIXED, 0, post, new Material[] {Material.STONE_BRICKS}, ox + n + 2, oy, oz);
                Structure prev = null;
                Structure first = null;
                for (int i = 0; i < n; i++) {
                    List<int[]> pl = new ArrayList<>();
                    for (int z = 0; z < 3; z++) pl.add(new int[] {0, 0, z, i % 2});
                    Structure plank = part(sw, "plank", Structure.DYNAMIC, 0, pl, new Material[] {Material.SPRUCE_PLANKS, Material.OAK_PLANKS}, ox + 1 + i, oy + 3, oz);
                    if (prev == null) {
                        jt.grid(plank, null, Joints.HINGE, new double[] {0, 0.5, 1.5}, new double[] {ox + 1, oy + 3.5, oz + 1.5}, new float[] {0, 0, 1}, new float[] {0, 0, 1}, 0, 0, false);
                        first = plank;
                    } else {
                        jt.grid(plank, prev, Joints.HINGE, new double[] {0, 0.5, 1.5}, new double[] {1, 0.5, 1.5}, new float[] {0, 0, 1}, new float[] {0, 0, 1}, 0, 0, false);
                    }
                    prev = plank;
                }
                jt.grid(prev, null, Joints.HINGE, new double[] {1, 0.5, 1.5}, new double[] {ox + 1 + n, oy + 3.5, oz + 1.5}, new float[] {0, 0, 1}, new float[] {0, 0, 1}, 0, 0, false);
                return first;
            }
            case "seesaw" -> {
                List<int[]> plank = new ArrayList<>();
                for (int z = 0; z < 11; z++) for (int x = 0; x < 2; x++) plank.add(new int[] {x, 0, z, z == 0 || z == 10 ? 1 : 0});
                Structure sp = part(sw, "seesaw", Structure.DYNAMIC, 0, plank, new Material[] {Material.OAK_PLANKS, Material.RED_CONCRETE}, ox, oy + 2, oz);
                jt.grid(sp, null, Joints.HINGE, new double[] {1, 0.5, 5.5}, new double[] {ox + 1, oy + 2.5, oz + 5.5}, new float[] {1, 0, 0}, new float[] {1, 0, 0}, 0, 0, false);
                return sp;
            }
            case "bowling" -> {
                List<int[]> lane = new ArrayList<>();
                for (int x = 0; x < 7; x++) for (int z = 0; z < 28; z++) lane.add(new int[] {x, 0, z, (x == 0 || x == 6) ? 1 : 0});
                Structure ln = part(sw, "lane", Structure.FIXED, 0, lane, new Material[] {Material.SMOOTH_QUARTZ, Material.DARK_OAK_PLANKS}, ox - 3, oy - 1, oz);
                int[][] pins = {{0, 0}, {-1, 2}, {1, 2}, {-2, 4}, {0, 4}, {2, 4}, {-3, 6}, {-1, 6}, {1, 6}, {3, 6}};
                for (int[] pn : pins) {
                    part(sw, "pin", Structure.DYNAMIC, 0, List.of(new int[] {0, 0, 0, 0}, new int[] {0, 1, 0, 1}), new Material[] {Material.WHITE_CONCRETE, Material.RED_CONCRETE}, ox + pn[0] * 0.75, oy, oz + 20 + pn[1] * 0.7);
                }
                List<int[]> ball = new ArrayList<>();
                for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) ball.add(new int[] {x, y, z, 0});
                part(sw, "ball", Structure.DYNAMIC, Structure.F_ROUND, ball, new Material[] {Material.BLUE_CONCRETE}, ox - 0.5, oy, oz + 2, true);
                return ln;
            }
            case "jenga" -> {
                int layers = size > 0 ? Math.max(3, Math.min(30, size)) : 12;
                Structure first = null;
                for (int ly = 0; ly < layers; ly++) {
                    for (int k = 0; k < 3; k++) {
                        List<int[]> blk = new ArrayList<>();
                        for (int t = 0; t < 3; t++) blk.add(ly % 2 == 0 ? new int[] {t, 0, k, 0} : new int[] {k, 0, t, 0});
                        Structure b = part(sw, "jenga", Structure.DYNAMIC, 0, blk, new Material[] {(ly + k) % 2 == 0 ? Material.BIRCH_PLANKS : Material.OAK_PLANKS}, ox, oy + ly, oz);
                        if (first == null) first = b;
                    }
                }
                return first;
            }
            case "stress", "rain" -> {
                int count = size > 0 ? Math.max(1, Math.min(500, size)) : 60;
                Random rnd = new Random();
                Structure first = null;
                int side = (int) Math.ceil(Math.sqrt(count));
                for (int i = 0; i < count; i++) {
                    int type = kind.equals("rain") ? (rnd.nextInt(4) == 0 ? 1 : 0) : rnd.nextInt(5);
                    List<int[]> cells = new ArrayList<>();
                    int flags = Structure.F_BUOYANCY;
                    Material mat = List.of(Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.YELLOW_CONCRETE, Material.LIME_CONCRETE, Material.OAK_PLANKS, Material.STONE_BRICKS).get(rnd.nextInt(6));
                    switch (type) {
                        case 0 -> { for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) cells.add(new int[] {x, y, z, 0}); }
                        case 1 -> { for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) for (int z = 0; z < 3; z++) if (Math.abs(x - 1) + Math.abs(y - 1) + Math.abs(z - 1) < 3) cells.add(new int[] {x, y, z, 0}); flags |= Structure.F_ROUND; }
                        case 2 -> { for (int y = 0; y < 5; y++) cells.add(new int[] {0, y, 0, 0}); }
                        case 3 -> { for (int x = 0; x < 4; x++) cells.add(new int[] {x, 0, 0, 0}); }
                        default -> { cells.add(new int[] {0, 0, 0, 0}); cells.add(new int[] {1, 0, 0, 0}); cells.add(new int[] {0, 1, 0, 0}); cells.add(new int[] {0, 0, 1, 0}); }
                    }
                    double px, py, pz;
                    if (kind.equals("rain")) {
                        px = l.getX() + rnd.nextGaussian() * 6;
                        py = l.getY() + 15 + rnd.nextInt(25);
                        pz = l.getZ() + rnd.nextGaussian() * 6;
                    } else {
                        px = ox + (i % side) * 4;
                        py = oy + 3 + rnd.nextInt(8);
                        pz = oz + (i / side) * 4;
                    }
                    Structure st = part(sw, kind.equals("rain") ? "goutte" : "objet", Structure.DYNAMIC, flags, cells, new Material[] {mat}, Math.floor(px), Math.floor(py), Math.floor(pz), (flags & Structure.F_ROUND) != 0);
                    if (first == null) first = st;
                }
                return first;
            }
            case "windmill" -> {
                List<int[]> tower = new ArrayList<>();
                for (int y = 0; y < 9; y++) for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) tower.add(new int[] {x, y, z, y == 8 ? 1 : 0});
                Structure t = part(sw, "windmill", Structure.FIXED, 0, tower, new Material[] {Material.STONE_BRICKS, Material.SPRUCE_PLANKS}, ox, oy, oz);
                List<int[]> rotor = new ArrayList<>();
                rotor.add(new int[] {0, 0, 0, 1});
                for (int k = 1; k <= 4; k++) {
                    rotor.add(new int[] {k, 0, 0, 0});
                    rotor.add(new int[] {-k, 0, 0, 0});
                    rotor.add(new int[] {0, k, 0, 0});
                    rotor.add(new int[] {0, -k, 0, 0});
                    if (k > 1) {
                        rotor.add(new int[] {k, 1, 0, 2});
                        rotor.add(new int[] {-k, -1, 0, 2});
                        rotor.add(new int[] {-1, k, 0, 2});
                        rotor.add(new int[] {1, -k, 0, 2});
                    }
                }
                Structure r = part(sw, "rotor", Structure.DYNAMIC, 0, rotor, new Material[] {Material.SPRUCE_PLANKS, Material.SPRUCE_LOG, Material.WHITE_WOOL}, ox + 1, oy + 7, oz - 2);
                jt.grid(r, null, Joints.HINGE, new double[] {0.5, 0.5, 0.5}, new double[] {ox + 1.5, oy + 7.5, oz - 1.5}, new float[] {0, 0, 1}, new float[] {0, 0, 1}, 0, 0.8f, false);
                return t;
            }
            case "pendulum" -> {
                List<int[]> frame = new ArrayList<>();
                for (int y = 0; y < 10; y++) {
                    frame.add(new int[] {0, y, 0, 0});
                    frame.add(new int[] {8, y, 0, 0});
                }
                for (int x = 1; x < 8; x++) frame.add(new int[] {x, 9, 0, 1});
                Structure fr = part(sw, "frame", Structure.FIXED, 0, frame, new Material[] {Material.DARK_OAK_LOG, Material.STRIPPED_DARK_OAK_LOG}, ox, oy, oz);
                List<int[]> ball = new ArrayList<>();
                for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) if (Math.abs(x) + Math.abs(y) + Math.abs(z) < 3) ball.add(new int[] {x + 1, y + 1, z + 1, 0});
                Structure b = part(sw, "ball", Structure.DYNAMIC, Structure.F_ROUND, ball, new Material[] {Material.POLISHED_BLACKSTONE}, ox + 3, oy + 3, oz + 3);
                jt.grid(b, null, Joints.ROPE, new double[] {1.5, 2.5, 1.5}, new double[] {ox + 4.5, oy + 9, oz + 0.5}, new float[] {0, 1, 0}, new float[] {0, 1, 0}, 5.6f, 0, false);
                return fr;
            }
            default -> {
                List<int[]> door = new ArrayList<>();
                for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) door.add(new int[] {x, y, 0, (x + y) % 2});
                Structure d = part(sw, "door", Structure.DYNAMIC, 0, door, new Material[] {Material.OAK_PLANKS, Material.STRIPPED_OAK_LOG}, ox, oy + 1, oz);
                jt.grid(d, null, Joints.HINGE, new double[] {0, 1.5, 0.5}, new double[] {ox, oy + 2.5, oz + 0.5}, new float[] {0, 1, 0}, new float[] {0, 1, 0}, 0, 0, false);
                return d;
            }
        }
    }

    void model(Player p, String[] args) {
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (sub) {
            case "list" -> {
                p.sendMessage(Lang.t("engine.commands.modeles", String.join(", ", Models.all.keySet())));
                p.sendMessage(Lang.t("engine.commands.model_attach_nom_vise_bloc"));
            }
            case "reload" -> {
                Models.load(Models.dir);
                for (SimWorld sw : commands.e().worlds.values()) for (Structure s : sw.bodies.values()) commands.e().render.restyled(s);
                p.sendMessage(Lang.t("engine.commands.modele_charge", Models.all.size()));
            }
            case "attach", "detach" -> {
                SimWorld sw = commands.e().worlds.get(p.getWorld());
                Location eye = p.getEyeLocation();
                Vector d = eye.getDirection().normalize();
                Pick.Hit h = sw == null ? null : Pick.structures(sw, eye.getX(), eye.getY(), eye.getZ(), d.getX(), d.getY(), d.getZ(), 16);
                if (h == null) {
                    p.sendMessage(Lang.t("engine.commands.vise_bloc_une_structure"));
                    return;
                }
                int vox = h.voxel;
                h.s.attach.removeIf(a -> a.voxel() == vox);
                if (sub.equals("attach")) {
                    if (args.length < 3 || !Models.all.containsKey(args[2].toLowerCase(Locale.ROOT))) {
                        p.sendMessage(Lang.t("engine.commands.modele_inconnu_model_list"));
                        return;
                    }
                    Direction dir = Direction.getApproximateNearest(h.normal[0], h.normal[1], h.normal[2]);
                    h.s.attach.add(new Structure.Attach(vox, args[2].toLowerCase(Locale.ROOT), dir.get3DDataValue()));
                }
                commands.e().render.restyled(h.s);
                p.sendMessage(Lang.t("engine.commands.sur", (sub.equals("attach") ? Lang.t("engine.commands.modele_pose", args[2]) : Lang.t("engine.commands.modele_retire")), h.s.id));
            }
            case "make" -> {
                Location a = commands.plugin.pos1.get(p.getUniqueId());
                Location b = commands.plugin.pos2.get(p.getUniqueId());
                if (args.length < 3 || a == null || b == null || a.getWorld() != b.getWorld()) {
                    p.sendMessage(Lang.t("engine.commands.model_make_nom_echelle_apres"));
                    return;
                }
                String name = args[2].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
                int k = args.length > 3 ? Math.max(2, Math.min(16, commands.parseInt(args[3], 4))) : 4;
                long vol = (long) (Math.abs(a.getBlockX() - b.getBlockX()) + 1) * (Math.abs(a.getBlockY() - b.getBlockY()) + 1) * (Math.abs(a.getBlockZ() - b.getBlockZ()) + 1);
                if (name.isEmpty() || vol > 65536) {
                    p.sendMessage(Lang.t("engine.commands.nom_invalide_zone_trop_grande"));
                    return;
                }
                boolean ok = Models.saveMini(name, a.getWorld(), Math.min(a.getBlockX(), b.getBlockX()), Math.min(a.getBlockY(), b.getBlockY()), Math.min(a.getBlockZ(), b.getBlockZ()),
                    Math.max(a.getBlockX(), b.getBlockX()), Math.max(a.getBlockY(), b.getBlockY()), Math.max(a.getBlockZ(), b.getBlockZ()), k);
                if (!ok) {
                    p.sendMessage(Lang.t("engine.commands.zone_vide_ecriture_impossible"));
                    return;
                }
                Models.Model m = Models.all.get(name);
                p.sendMessage(Lang.t("engine.commands.modele_cree_piece_visibles_bloc", name, m.parts.size(), m.cells.size(), k, name));
            }
            case "spawn" -> {
                Models.Model m = args.length > 2 ? Models.all.get(args[2].toLowerCase(Locale.ROOT)) : null;
                if (m == null) {
                    p.sendMessage(Lang.t("engine.commands.modele_inconnu_model_list"));
                    return;
                }
                Structure s = spawnModel(p, m);
                if (s == null) {
                    p.sendMessage(Lang.t("engine.commands.modele_vide"));
                    return;
                }
                p.sendMessage(Lang.t("engine.commands.objet_bloc_collision_display", s.id, m.name, s.n, s.parts.length));
            }
            case "import" -> {
                if (args.length < 3) {
                    p.sendMessage(Lang.t("engine.commands.model_import_nom_echelle_colle"));
                    return;
                }
                String name = args[2].toLowerCase(Locale.ROOT);
                File f = new File(Models.dir, name + ".txt");
                if (!f.exists()) {
                    p.sendMessage(Lang.t("engine.commands.fichier_introuvable_plugins_rustengine_models", name));
                    return;
                }
                float sc = 1f;
                try {
                    sc = args.length > 3 ? Float.parseFloat(args[3]) : 1f;
                } catch (NumberFormatException ignored) {
                }
                try {
                    String text = Files.readString(f.toPath());
                    Models.Model mo = Models.importDisplays(name, text, sc);
                    if (mo == null) {
                        p.sendMessage(Lang.t("engine.commands.aucun_block_display_item_display", f.getName()));
                    } else {
                        p.sendMessage(Lang.t("engine.commands.modele_importe_piece_pose_avec", name, mo.parts.size(), name));
                    }
                } catch (Exception ex) {
                    p.sendMessage(Lang.t("engine.commands.import_impossible", ex.getMessage()));
                }
            }
            default -> p.sendMessage(Lang.t("engine.commands.model_list_attach_detach_make"));
        }
    }

    public Structure spawnModel(Player p, Models.Model m) {
        List<short[]> vox = new ArrayList<>();
        List<BlockState> st = new ArrayList<>();
        if (m.mini > 0) {
            vox.addAll(m.cells);
            st.addAll(m.cellStates);
        } else {
            Map<Long, BlockState> cells = new LinkedHashMap<>();
            for (Models.PartDef d : m.parts) {
                int ax = (int) Math.floor(Math.min(d.from.x, d.to.x) + 0.01f), bx = (int) Math.ceil(Math.max(d.from.x, d.to.x) - 0.01f);
                int ay = (int) Math.floor(Math.min(d.from.y, d.to.y) + 0.01f), by = (int) Math.ceil(Math.max(d.from.y, d.to.y) - 0.01f);
                int az = (int) Math.floor(Math.min(d.from.z, d.to.z) + 0.01f), bz = (int) Math.ceil(Math.max(d.from.z, d.to.z) - 0.01f);
                BlockState bs = d.block != null ? d.block : Models.state(Material.OAK_PLANKS);
                for (int x = ax; x < Math.max(ax + 1, bx); x++) for (int y = ay; y < Math.max(ay + 1, by); y++) for (int z = az; z < Math.max(az + 1, bz); z++) cells.putIfAbsent(Structure.key(x, y, z), bs);
            }
            for (Map.Entry<Long, BlockState> en : cells.entrySet()) {
                long k = en.getKey();
                vox.add(new short[] {(short) Shapes.unX(k), (short) Shapes.unY(k), (short) Shapes.unZ(k)});
                st.add(en.getValue());
            }
        }
        if (vox.isEmpty()) return null;
        Engine e = commands.e();
        Location l = p.getLocation();
        Vector f = l.getDirection().setY(0);
        if (f.lengthSquared() < 1e-6) f = new Vector(0, 0, 1);
        f.normalize().multiply(3);
        Structure s = new Structure(e.newId(), e.world(p.getWorld()), m.name, Structure.DYNAMIC, Structure.F_BUOYANCY, vox, st, List.of(new Structure.Attach(-1, m.name, -1)));
        e.add(s, Math.floor(l.getX() + f.getX()), Math.floor(l.getY()) + 1, Math.floor(l.getZ() + f.getZ()), new Quaternionf());
        return s;
    }

    void lab(Player p, int size) {
        World w = p.getWorld();
        int x0 = p.getLocation().getBlockX() + 3;
        int y0 = p.getLocation().getBlockY();
        int z0 = p.getLocation().getBlockZ() - size / 2;
        int depth = 5;
        for (int x = x0 - 1; x <= x0 + size; x++) {
            for (int z = z0 - 1; z <= z0 + size; z++) {
                boolean wall = x == x0 - 1 || z == z0 - 1 || x == x0 + size || z == z0 + size;
                w.getBlockAt(x, y0 - 1, z).setType(Material.SMOOTH_STONE, false);
                for (int y = y0; y < y0 + depth + 8; y++) {
                    Material m;
                    if (wall) {
                        m = y < y0 + depth - 1 ? Material.STONE_BRICKS : y == y0 + depth - 1 ? Material.GLASS : Material.AIR;
                    } else {
                        m = y < y0 + depth - 1 ? Material.WATER : Material.AIR;
                    }
                    w.getBlockAt(x, y, z).setType(m, false);
                }
            }
        }
        for (int x = x0 - 12; x < x0 - 2; x++) {
            for (int z = z0; z < z0 + size; z++) {
                w.getBlockAt(x, y0 - 1, z).setType((x + z) % 2 == 0 ? Material.WHITE_CONCRETE : Material.LIGHT_GRAY_CONCRETE, false);
            }
        }
        for (int i = 0; i < 4; i++) {
            for (int z = z0 + 2; z < z0 + 6; z++) {
                w.getBlockAt(x0 - 6 + i, y0 + i, z).setType(Material.OAK_PLANKS, false);
            }
        }
        commands.e().markDirty(w, x0 - 13, y0 - 1, z0 - 1, x0 + size, y0 + depth + 8, z0 + size);
        p.teleport(new Location(w, x0 - 8, y0, z0 + size / 2.0, -90f, 0f));
        p.sendMessage(Lang.t("engine.commands.labo_pret_bassin_eau_profondeur", size, size, (depth - 1)));
        p.sendMessage(Lang.t("engine.commands.idees_spawn_raft_boat_ship"));
    }

}
