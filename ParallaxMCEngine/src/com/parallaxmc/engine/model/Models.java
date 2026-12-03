package com.parallaxmc.engine.model;

import com.mojang.math.Transformation;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.physics.Shapes;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Models {
    public static final int ANIM_NONE = 0;
    public static final int ANIM_SPIN = 1;
    public static final int ANIM_SWING = 2;
    public static final int SRC_ALWAYS = 0;
    public static final int SRC_THRUST = 1;
    public static final int SRC_SPEED = 2;
    public static final int SRC_TURN = 3;
    public static final int SRC_KINETIC = 4;
    public static Function<String, Model> dynamic;

    public static final class PartDef {
        public BlockState block;
        public ItemStack item;
        public Vector3f from = new Vector3f();
        public Vector3f to = new Vector3f(1, 1, 1);
        public Quaternionf rot = new Quaternionf();
        public Vector3f origin = new Vector3f(0.5f, 0.5f, 0.5f);
        public int anim;
        public int source;
        public Vector3f axis = new Vector3f(0, 0, 1);
        public Vector3f pivot = new Vector3f(0.5f, 0.5f, 0.5f);
        public float rate = 0.5f;
        public Quaternionf rr = new Quaternionf();

        public PartDef copy() {
            PartDef p = new PartDef();
            p.block = block;
            p.item = item;
            p.from = new Vector3f(from);
            p.to = new Vector3f(to);
            p.rot = new Quaternionf(rot);
            p.origin = new Vector3f(origin);
            p.anim = anim;
            p.source = source;
            p.axis = new Vector3f(axis);
            p.pivot = new Vector3f(pivot);
            p.rate = rate;
            p.rr = new Quaternionf(rr);
            return p;
        }
    }

    public static final class Model {
        public final String name;
        public boolean replace = true;
        public float lift;
        public boolean facing = true;
        public int mini;
        public final List<PartDef> parts = new ArrayList<>();
        public final List<short[]> cells = new ArrayList<>();
        public final List<BlockState> cellStates = new ArrayList<>();

        public Model(String name) {
            this.name = name;
        }
    }

    public static final Map<String, Model> all = new LinkedHashMap<>();
    public static File dir;

    private Models() {
    }

    public static BlockState state(Material m) {
        return ((CraftBlockData) m.createBlockData()).getState();
    }

    private static PartDef box(Material m, float x0, float y0, float z0, float x1, float y1, float z1) {
        PartDef p = new PartDef();
        p.block = state(m);
        p.from.set(x0, y0, z0);
        p.to.set(x1, y1, z1);
        return p;
    }

    private static PartDef spin(PartDef p, float ax, float ay, float az, float px, float py, float pz, int source, float rate) {
        p.anim = ANIM_SPIN;
        p.axis.set(ax, ay, az).normalize();
        p.pivot.set(px, py, pz);
        p.source = source;
        p.rate = rate;
        return p;
    }

    private static PartDef swing(PartDef p, float ax, float ay, float az, float px, float py, float pz, int source, float rate) {
        spin(p, ax, ay, az, px, py, pz, source, rate);
        p.anim = ANIM_SWING;
        return p;
    }

    private static PartDef turned(PartDef p, Quaternionf q, float ox, float oy, float oz) {
        p.rot.set(q);
        p.origin.set(ox, oy, oz);
        return p;
    }

    public static void builtins() {
        Model prop = new Model("propeller");
        prop.parts.add(box(Material.BLACK_CONCRETE, 0.28f, 0.28f, 0f, 0.72f, 0.72f, 0.62f));
        prop.parts.add(box(Material.IRON_BLOCK, 0.44f, 0.44f, 0.62f, 0.56f, 0.56f, 0.9f));
        prop.parts.add(spin(box(Material.LIGHT_GRAY_CONCRETE, 0.38f, 0.38f, 0.84f, 0.62f, 0.62f, 1.0f), 0, 0, 1, 0.5f, 0.5f, 0.92f, SRC_THRUST, 0.9f));
        for (int k = 0; k < 3; k++) {
            PartDef b = box(Material.STRIPPED_OAK_WOOD, 0.45f, 0.5f, 0.88f, 0.55f, 1.55f, 0.96f);
            turned(b, new Quaternionf().rotateZ((float) (k * Math.PI * 2 / 3)), 0.5f, 0.5f, 0.92f);
            prop.parts.add(spin(b, 0, 0, 1, 0.5f, 0.5f, 0.92f, SRC_THRUST, 0.9f));
        }
        all.put(prop.name, prop);

        Model rudder = new Model("rudder");
        rudder.facing = false;
        rudder.parts.add(swing(box(Material.DARK_OAK_PLANKS, 0.45f, 0.02f, 0.05f, 0.55f, 0.98f, 0.95f), 0, 1, 0, 0.5f, 0.5f, 0.92f, SRC_TURN, -0.5f));
        rudder.parts.add(box(Material.IRON_BLOCK, 0.43f, 0f, 0.86f, 0.57f, 1f, 0.98f));
        all.put(rudder.name, rudder);

        Model rotor = new Model("rotor");
        rotor.facing = false;
        rotor.parts.add(box(Material.IRON_BLOCK, 0.4f, 0f, 0.4f, 0.6f, 0.6f, 0.6f));
        rotor.parts.add(spin(box(Material.GRAY_CONCRETE, 0.3f, 0.55f, 0.3f, 0.7f, 0.75f, 0.7f), 0, 1, 0, 0.5f, 0.65f, 0.5f, SRC_ALWAYS, 0.8f));
        for (int k = 0; k < 2; k++) {
            PartDef bl = box(Material.BLACK_CONCRETE, -3.5f, 0.62f, 0.42f, 4.5f, 0.7f, 0.58f);
            turned(bl, new Quaternionf().rotateY((float) (k * Math.PI / 2)), 0.5f, 0.65f, 0.5f);
            rotor.parts.add(spin(bl, 0, 1, 0, 0.5f, 0.65f, 0.5f, SRC_ALWAYS, 0.8f));
        }
        all.put(rotor.name, rotor);

        Model wheel = new Model("wheel");
        for (int k = 0; k < 4; k++) {
            PartDef t = box(Material.BLACK_CONCRETE, 0.12f, 0.12f, 0.3f, 0.88f, 0.88f, 0.7f);
            turned(t, new Quaternionf().rotateZ((float) (k * Math.PI / 8)), 0.5f, 0.5f, 0.5f);
            wheel.parts.add(t);
        }
        wheel.parts.add(box(Material.LIGHT_GRAY_CONCRETE, 0.35f, 0.35f, 0.22f, 0.65f, 0.65f, 0.78f));
        all.put(wheel.name, wheel);

        Model helm = new Model("helm");
        helm.parts.add(box(Material.SPRUCE_PLANKS, 0.42f, 0f, 0.42f, 0.58f, 0.7f, 0.58f));
        for (int k = 0; k < 4; k++) {
            PartDef sp = box(Material.STRIPPED_SPRUCE_WOOD, 0.47f, 0.25f, 0.6f, 0.53f, 1.15f, 0.66f);
            turned(sp, new Quaternionf().rotateZ((float) (k * Math.PI / 4)), 0.5f, 0.7f, 0.63f);
            helm.parts.add(swing(sp, 0, 0, 1, 0.5f, 0.7f, 0.63f, SRC_TURN, 1.6f));
        }
        all.put(helm.name, helm);

        Model cannon = new Model("cannon");
        cannon.parts.add(box(Material.BLACK_CONCRETE, 0.3f, 0.35f, -0.3f, 0.7f, 0.75f, 1.3f));
        cannon.parts.add(box(Material.GRAY_CONCRETE, 0.25f, 0.3f, -0.35f, 0.75f, 0.8f, 0.1f));
        cannon.parts.add(box(Material.SPRUCE_PLANKS, 0.15f, 0f, -0.1f, 0.85f, 0.35f, 0.9f));
        all.put(cannon.name, cannon);

        Model lantern = new Model("lantern");
        lantern.facing = false;
        PartDef l = new PartDef();
        l.item = CraftItemStack.asNMSCopy(new org.bukkit.inventory.ItemStack(Material.LANTERN));
        l.from.set(0.1f, 0.1f, 0.1f);
        l.to.set(0.9f, 0.9f, 0.9f);
        lantern.parts.add(l);
        all.put(lantern.name, lantern);

        Model balloon = new Model("balloon");
        balloon.facing = false;
        balloon.lift = 24f;
        balloon.parts.add(box(Material.WHITE_WOOL, -1f, 1f, -2f, 2f, 3.5f, 3f));
        balloon.parts.add(box(Material.RED_WOOL, -0.9f, 1.1f, -2.1f, 1.9f, 3.4f, 3.1f));
        balloon.parts.add(box(Material.OAK_FENCE, 0.4f, 0f, 0.4f, 0.6f, 1.1f, 0.6f));
        all.put(balloon.name, balloon);
    }

    public static void load(File folder) {
        dir = folder;
        all.clear();
        builtins();
        if (!folder.exists()) {
            folder.mkdirs();
            writeExample(new File(folder, "example.yml"));
        }
        File legacy = new File(folder, "exemple.yml");
        if (legacy.exists() && !new File(folder, "example.yml").exists()) {
            legacy.renameTo(new File(folder, "example.yml"));
        }
        File[] files = folder.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
            try {
                Model m = parse(name, YamlConfiguration.loadConfiguration(f));
                all.put(name, m);
            } catch (RuntimeException e) {
                Bukkit.getLogger().warning(Lang.t("engine.models.rustengine_modele_illisible", f.getName(), e.getMessage()));
            }
        }
    }

    private static Vector3f vec(ConfigurationSection c, String key, Vector3f def) {
        List<Double> l = c.getDoubleList(key);
        if (l.size() < 3) {
            return def;
        }
        return new Vector3f(l.get(0).floatValue(), l.get(1).floatValue(), l.get(2).floatValue());
    }

    private static Vector3f axis(String s) {
        return switch (s == null ? "z" : s.toLowerCase(Locale.ROOT)) {
            case "x" -> new Vector3f(1, 0, 0);
            case "y" -> new Vector3f(0, 1, 0);
            default -> new Vector3f(0, 0, 1);
        };
    }

    private static int source(String s) {
        return switch (s == null ? "always" : s.toLowerCase(Locale.ROOT)) {
            case "thrust", "moteur", "poussee", "poussée" -> SRC_THRUST;
            case "speed", "vitesse" -> SRC_SPEED;
            case "turn", "virage", "direction" -> SRC_TURN;
            default -> SRC_ALWAYS;
        };
    }

    public static Model parse(String name, YamlConfiguration y) {
        Model m = new Model(name);
        m.replace = y.getBoolean("replace", true);
        m.facing = y.getBoolean("facing", true);
        m.mini = y.getInt("mini", 0);
        m.lift = (float) y.getDouble("lift", 0);
        List<BlockState> palette = new ArrayList<>();
        for (String p : y.getStringList("palette")) {
            palette.add(((CraftBlockData) Bukkit.createBlockData(p)).getState());
        }
        if (m.mini > 0) {
            float k = 1f / m.mini;
            Map<Long, int[]> votes = new HashMap<>();
            for (String part : y.getString("blocks", "").split(";")) {
                if (part.isEmpty()) {
                    continue;
                }
                String[] t = part.split(",");
                int x = Integer.parseInt(t[0]);
                int yy = Integer.parseInt(t[1]);
                int z = Integer.parseInt(t[2]);
                int idx = Integer.parseInt(t[3]);
                boolean show = t.length < 5 || !t[4].equals("0");
                if (show) {
                    PartDef pd = new PartDef();
                    pd.block = palette.get(idx);
                    pd.from.set(x * k, yy * k, z * k);
                    pd.to.set((x + 1) * k, (yy + 1) * k, (z + 1) * k);
                    m.parts.add(pd);
                }
                long key = Structure.key(Math.floorDiv(x, m.mini), Math.floorDiv(yy, m.mini), Math.floorDiv(z, m.mini));
                int[] v = votes.computeIfAbsent(key, kk -> new int[palette.size() + 1]);
                v[idx]++;
                v[palette.size()]++;
            }
            int need = Math.max(1, m.mini * m.mini * m.mini / 8);
            for (Map.Entry<Long, int[]> en : votes.entrySet()) {
                int[] v = en.getValue();
                if (v[palette.size()] < need) {
                    continue;
                }
                int best = 0;
                for (int i = 1; i < palette.size(); i++) {
                    if (v[i] > v[best]) {
                        best = i;
                    }
                }
                long key = en.getKey();
                m.cells.add(new short[] {(short) Shapes.unX(key), (short) Shapes.unY(key), (short) Shapes.unZ(key)});
                m.cellStates.add(palette.get(best));
            }
            m.facing = false;
        }
        List<Map<?, ?>> parts = y.getMapList("parts");
        for (Map<?, ?> raw : parts) {
            YamlConfiguration c = new YamlConfiguration();
            for (Map.Entry<?, ?> e : raw.entrySet()) {
                c.set(String.valueOf(e.getKey()), e.getValue());
            }
            PartDef p = new PartDef();
            if (c.contains("item")) {
                Material mat = Material.matchMaterial(c.getString("item"));
                if (mat == null) {
                    throw new IllegalArgumentException("objet inconnu " + c.getString("item"));
                }
                p.item = CraftItemStack.asNMSCopy(new org.bukkit.inventory.ItemStack(mat));
            } else {
                p.block = ((CraftBlockData) Bukkit.createBlockData(c.getString("block", "minecraft:stone"))).getState();
            }
            p.from = vec(c, "from", p.from);
            p.to = vec(c, "to", p.to);
            List<?> mx = c.getList("matrix");
            if (mx != null && mx.size() == 16) {
                float[] f = new float[16];
                for (int i = 0; i < 16; i++) {
                    f[i] = ((Number) mx.get(i)).floatValue();
                }
                applyMatrix(p, f);
            }
            ConfigurationSection r = c.getConfigurationSection("rotate");
            if (r != null) {
                Vector3f ax = axis(r.getString("axis"));
                p.rot = new Quaternionf().rotateAxis((float) Math.toRadians(r.getDouble("angle", 0)), ax);
                p.origin = vec(r, "origin", p.origin);
            }
            ConfigurationSection a = c.getConfigurationSection("anim");
            if (a != null) {
                p.anim = "swing".equalsIgnoreCase(a.getString("type", "spin")) || "balance".equalsIgnoreCase(a.getString("type", "spin")) ? ANIM_SWING : ANIM_SPIN;
                p.axis = axis(a.getString("axis"));
                p.pivot = vec(a, "pivot", p.pivot);
                p.source = source(a.getString("source"));
                p.rate = (float) a.getDouble("rate", 0.5);
            }
            m.parts.add(p);
        }
        return m;
    }

    public static void applyMatrix(PartDef p, float[] m) {
        Matrix4f mat = new Matrix4f(m[0], m[4], m[8], m[12], m[1], m[5], m[9], m[13], m[2], m[6], m[10], m[14], m[3], m[7], m[11], m[15]);
        Transformation tr = new Transformation(mat);
        Vector3f t = new Vector3f(tr.translation());
        Vector3f s = new Vector3f(tr.scale());
        p.from = new Vector3f(t);
        p.origin = new Vector3f(t);
        p.rot = new Quaternionf(tr.leftRotation());
        p.to = new Vector3f(t).add(s);
        p.rr = new Quaternionf(tr.rightRotation());
    }

    public static Model importDisplays(String name, String text, float scale) {
        Model m = new Model(name);
        m.facing = false;
        Matcher ent = Pattern.compile("id:\\s*\"?(?:minecraft:)?(block_display|item_display)\"?").matcher(text);
        List<Integer> starts = new ArrayList<>();
        List<String> kinds = new ArrayList<>();
        while (ent.find()) {
            starts.add(ent.start());
            kinds.add(ent.group(1));
        }
        Pattern blockP = Pattern.compile("block_state:\\s*\\{\\s*Name:\\s*\"([^\"]+)\"(?:\\s*,\\s*Properties:\\s*\\{([^}]*)\\})?");
        Pattern itemP = Pattern.compile("item:\\s*\\{\\s*id:\\s*\"([^\"]+)\"");
        Pattern trP = Pattern.compile("transformation:\\s*\\[([^\\]]+)\\]");
        List<Map<String, Object>> yaml = new ArrayList<>();
        for (int k = 0; k < starts.size(); k++) {
            String region = text.substring(starts.get(k), k + 1 < starts.size() ? starts.get(k + 1) : text.length());
            Matcher tm = trP.matcher(region);
            if (!tm.find()) {
                continue;
            }
            String[] nums = tm.group(1).split(",");
            if (nums.length != 16) {
                continue;
            }
            float[] f = new float[16];
            for (int i = 0; i < 16; i++) {
                f[i] = Float.parseFloat(nums[i].trim().replace("f", "").replace("F", ""));
            }
            for (int i : new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}) {
                f[i] *= scale;
            }
            PartDef p = new PartDef();
            Map<String, Object> row = new LinkedHashMap<>();
            if (kinds.get(k).equals("block_display")) {
                Matcher bm = blockP.matcher(region);
                if (!bm.find()) {
                    continue;
                }
                String id = bm.group(1);
                String props = bm.group(2);
                String full = props == null || props.isBlank() ? id : id + "[" + props.replace("\"", "").replace(":", "=").replace(" ", "") + "]";
                try {
                    p.block = ((CraftBlockData) Bukkit.createBlockData(full)).getState();
                } catch (IllegalArgumentException ex) {
                    p.block = ((CraftBlockData) Bukkit.createBlockData(id)).getState();
                    full = id;
                }
                if (p.block.isAir()) {
                    continue;
                }
                row.put("block", full);
            } else {
                Matcher im = itemP.matcher(region);
                if (!im.find()) {
                    continue;
                }
                Material mat = Material.matchMaterial(im.group(1));
                if (mat == null || mat.isAir()) {
                    continue;
                }
                p.item = CraftItemStack.asNMSCopy(new org.bukkit.inventory.ItemStack(mat));
                row.put("item", mat.getKey().toString());
            }
            applyMatrix(p, f);
            m.parts.add(p);
            List<Float> fl = new ArrayList<>();
            for (float v : f) {
                fl.add(v);
            }
            row.put("matrix", fl);
            yaml.add(row);
        }
        if (m.parts.isEmpty()) {
            return null;
        }
        all.put(name, m);
        if (dir != null) {
            YamlConfiguration y = new YamlConfiguration();
            y.options().setHeader(List.of(Lang.raw("engine.models.importe_depuis_editeur_display_entities")));
            y.set("replace", true);
            y.set("facing", false);
            y.set("parts", yaml);
            try {
                y.save(new File(dir, name + ".yml"));
            } catch (IOException ex) {
                Bukkit.getLogger().warning(Lang.t("engine.models.modele", name, ex.getMessage()));
            }
        }
        return m;
    }

    private static void writeExample(File f) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of(
            Lang.raw("engine.models.modele_rustengine_chaque_piece_est"),
            Lang.raw("engine.models.model_attach_nom_visant_bloc"),
            Lang.raw("engine.models.block_item_from_coins_boite"),
            Lang.raw("engine.models.source_always_thrust_helice_speed")));
        y.set("replace", true);
        y.set("facing", true);
        List<Map<String, Object>> parts = new ArrayList<>();
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("block", "minecraft:copper_block");
        base.put("from", List.of(0.2, 0.0, 0.2));
        base.put("to", List.of(0.8, 0.5, 0.8));
        parts.add(base);
        Map<String, Object> mast = new LinkedHashMap<>();
        mast.put("block", "minecraft:lightning_rod");
        mast.put("from", List.of(0.3, 0.5, 0.3));
        mast.put("to", List.of(0.7, 1.4, 0.7));
        Map<String, Object> anim = new LinkedHashMap<>();
        anim.put("type", "spin");
        anim.put("axis", "y");
        anim.put("pivot", List.of(0.5, 0.5, 0.5));
        anim.put("source", "always");
        anim.put("rate", 0.2);
        mast.put("anim", anim);
        parts.add(mast);
        y.set("parts", parts);
        try {
            y.save(f);
        } catch (Exception ignored) {
        }
    }

    public static boolean saveMini(String name, World w, int x0, int y0, int z0, int x1, int y1, int z1, int mini) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("mini", mini);
        Map<BlockState, Integer> pal = new HashMap<>();
        List<String> palette = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        Set<Long> solid = new HashSet<>();
        for (int x = x0; x <= x1; x++) for (int yy = y0; yy <= y1; yy++) for (int z = z0; z <= z1; z++) {
            if (!w.getBlockAt(x, yy, z).getType().isAir()) {
                solid.add(Structure.key(x - x0, yy - y0, z - z0));
            }
        }
        int count = 0;
        for (int x = x0; x <= x1; x++) for (int yy = y0; yy <= y1; yy++) for (int z = z0; z <= z1; z++) {
            Block b = w.getBlockAt(x, yy, z);
            Material m = b.getType();
            if (m.isAir() || m == Material.WATER || m == Material.LAVA) {
                continue;
            }
            int lx = x - x0;
            int ly = yy - y0;
            int lz = z - z0;
            boolean shown = !solid.contains(Structure.key(lx + 1, ly, lz)) || !solid.contains(Structure.key(lx - 1, ly, lz)) || !solid.contains(Structure.key(lx, ly + 1, lz))
                || !solid.contains(Structure.key(lx, ly - 1, lz)) || !solid.contains(Structure.key(lx, ly, lz + 1)) || !solid.contains(Structure.key(lx, ly, lz - 1));
            BlockState st = ((CraftBlockData) b.getBlockData()).getState();
            Integer idx = pal.get(st);
            if (idx == null) {
                idx = palette.size();
                pal.put(st, idx);
                palette.add(CraftBlockData.createData(st).getAsString());
            }
            sb.append(lx).append(',').append(ly).append(',').append(lz).append(',').append(idx).append(shown ? "" : ",0").append(';');
            count++;
        }
        if (count == 0) {
            return false;
        }
        y.set("palette", palette);
        y.set("blocks", sb.toString());
        try {
            y.save(new File(dir, name + ".yml"));
        } catch (Exception e) {
            return false;
        }
        all.put(name, parse(name, y));
        return true;
    }

    public static Quaternionf facing(BlockState st) {
        Direction d = null;
        if (st.hasProperty(BlockStateProperties.FACING)) {
            d = st.getValue(BlockStateProperties.FACING);
        } else if (st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            d = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
        }
        return facing(d);
    }

    public static Quaternionf facing(Direction d) {
        if (d == null) {
            return new Quaternionf();
        }
        return switch (d) {
            case NORTH -> new Quaternionf().rotateY((float) Math.PI);
            case EAST -> new Quaternionf().rotateY((float) (Math.PI / 2));
            case WEST -> new Quaternionf().rotateY((float) (-Math.PI / 2));
            case UP -> new Quaternionf().rotateX((float) (-Math.PI / 2));
            case DOWN -> new Quaternionf().rotateX((float) (Math.PI / 2));
            default -> new Quaternionf();
        };
    }
}
