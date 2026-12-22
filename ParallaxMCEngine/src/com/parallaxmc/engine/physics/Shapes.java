package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Structure;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Material;
import org.bukkit.craftbukkit.block.data.CraftBlockData;

public final class Shapes {
    public static final class Built {
        public final Map<Long, BlockState> cells = new LinkedHashMap<>();
        public final Map<Long, String> models = new HashMap<>();
        public final Map<Long, Integer> modelDirs = new HashMap<>();
        public final Map<Long, Byte> orients = new HashMap<>();

        public void model(int x, int y, int z, Material m, String model, int dir) {
            set(x, y, z, m);
            models.put(Structure.key(x, y, z), model);
            modelDirs.put(Structure.key(x, y, z), dir);
        }

        public List<Structure.Attach> attachments() {
            List<Structure.Attach> out = new ArrayList<>();
            int i = 0;
            for (long k : cells.keySet()) {
                String m = models.get(k);
                if (m != null) {
                    out.add(new Structure.Attach(i, m, modelDirs.getOrDefault(k, -1)));
                }
                i++;
            }
            return out;
        }
        public int kind = Structure.DYNAMIC;
        public int flags = Structure.F_BUOYANCY;
        public float gravity = 1f;
        public float linearDamping;
        public float angularDamping;
        public Behavior behavior;
        public String name;
        public float pitch;
        public float yaw;

        public void set(int x, int y, int z, Material m) {
            cells.put(Structure.key(x, y, z), state(m));
        }

        public void set(int x, int y, int z, BlockState s) {
            cells.put(Structure.key(x, y, z), s);
        }

        public List<short[]> voxels() {
            List<short[]> l = new ArrayList<>(cells.size());
            for (long k : cells.keySet()) {
                Byte o = orients.get(k);
                l.add(o == null || o == 0 ? new short[] {(short) unX(k), (short) unY(k), (short) unZ(k)} : new short[] {(short) unX(k), (short) unY(k), (short) unZ(k), o});
            }
            return l;
        }

        public List<BlockState> states() {
            return new ArrayList<>(cells.values());
        }

        public int[] size() {
            int mx = 0;
            int my = 0;
            int mz = 0;
            for (long k : cells.keySet()) {
                mx = Math.max(mx, unX(k) + 1);
                my = Math.max(my, unY(k) + 1);
                mz = Math.max(mz, unZ(k) + 1);
            }
            return new int[] {mx, my, mz};
        }
    }

    private static final int[][] HOLDS = {{0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}};

    public static boolean flame(BlockState st) {
        return st.getBlock() instanceof BaseFireBlock;
    }

    public static List<Built> split(Built b) {
        List<Built> out = new ArrayList<>();
        Set<Long> left = new HashSet<>();
        List<Long> flames = new ArrayList<>();
        for (Map.Entry<Long, BlockState> en : b.cells.entrySet()) {
            if (flame(en.getValue())) {
                flames.add(en.getKey());
            } else {
                left.add(en.getKey());
            }
        }
        if (left.isEmpty()) {
            left.addAll(flames);
            flames.clear();
        }
        Map<Long, Built> owner = new HashMap<>();
        while (!left.isEmpty()) {
            long start = left.iterator().next();
            left.remove(start);
            Built c = new Built();
            c.kind = b.kind;
            c.flags = b.flags;
            c.gravity = b.gravity;
            c.linearDamping = b.linearDamping;
            c.angularDamping = b.angularDamping;
            c.name = b.name;
            c.pitch = b.pitch;
            c.yaw = b.yaw;
            c.behavior = out.isEmpty() ? b.behavior : null;
            c.models.putAll(b.models);
            c.modelDirs.putAll(b.modelDirs);
            ArrayDeque<Long> q = new ArrayDeque<>();
            q.add(start);
            while (!q.isEmpty()) {
                long k = q.poll();
                take(b, c, k);
                owner.put(k, c);
                int x = unX(k);
                int y = unY(k);
                int z = unZ(k);
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    int t = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (t == 0 || t == 3) continue;
                    long nk = Structure.key(x + dx, y + dy, z + dz);
                    if (left.remove(nk)) {
                        q.add(nk);
                    }
                }
            }
            out.add(c);
        }
        for (long k : flames) {
            int x = unX(k);
            int y = unY(k);
            int z = unZ(k);
            for (int[] d : HOLDS) {
                Built c = owner.get(Structure.key(x + d[0], y + d[1], z + d[2]));
                if (c != null) {
                    take(b, c, k);
                    break;
                }
            }
        }
        return out;
    }

    private static void take(Built from, Built to, long k) {
        to.cells.put(k, from.cells.get(k));
        Byte ko = from.orients.get(k);
        if (ko != null) {
            to.orients.put(k, ko);
        }
    }

    public static int unX(long k) {
        return (int) (k >> 42) << 11 >> 11;
    }

    public static int unY(long k) {
        return (int) ((k >> 21) & 0x1FFFFF) << 11 >> 11;
    }

    public static int unZ(long k) {
        return (int) (k & 0x1FFFFF) << 11 >> 11;
    }

    public static BlockState state(Material m) {
        return ((CraftBlockData) m.createBlockData()).getState();
    }

    private Shapes() {
    }

    public static final List<String> NAMES = List.of("cube", "raft", "boat", "ship", "airship", "platform", "elevator", "carousel", "tower", "dominos", "ball", "ramp", "wall", "steps", "plane", "speedboat", "house", "bridge", "stairs", "barge", "car", "windmill", "pendulum", "door", "truck", "kart", "helico", "sub", "bus", "tank", "monster", "drone", "rocket", "ferris", "chainbridge", "seesaw", "bowling", "jenga", "stress", "rain", "balloon", "skiff", "glider", "skyhouse");

    public static Built build(String type, int size) {
        Built b = new Built();
        b.name = type;
        switch (type) {
            case "cube" -> {
                int n = clamp(size, 1, 12, 3);
                for (int x = 0; x < n; x++) for (int y = 0; y < n; y++) for (int z = 0; z < n; z++) b.set(x, y, z, (x + y + z) % 2 == 0 ? Material.STONE_BRICKS : Material.POLISHED_ANDESITE);
            }
            case "ball" -> {
                int r = clamp(size, 1, 8, 3);
                for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) {
                    if (x * x + y * y + z * z <= r * r + r) b.set(x + r, y + r, z + r, (x + z) % 2 == 0 ? Material.ORANGE_WOOL : Material.WHITE_WOOL);
                }
            }
            case "raft" -> {
                int w = clamp(size, 3, 16, 5);
                for (int x = 0; x < w; x++) for (int z = 0; z < w + 2; z++) {
                    boolean edge = x == 0 || x == w - 1;
                    b.set(x, 0, z, edge ? Material.STRIPPED_SPRUCE_LOG : Material.SPRUCE_PLANKS);
                }
            }
            case "boat", "ship", "airship" -> {
                int len = type.equals("boat") ? clamp(size, 7, 25, 9) : clamp(size, 11, 41, 17);
                int half = type.equals("boat") ? 2 : 3;
                hull(b, len, half, type.equals("boat") ? 1 : 2);
                if (type.equals("boat")) {
                    b.set(half, 1, 2, seat(Material.SPRUCE_STAIRS));
                }
                if (!type.equals("boat")) {
                    int mast = len / 2;
                    for (int y = 1; y <= 7; y++) b.set(half, y, mast, Material.SPRUCE_LOG);
                    for (int y = 3; y <= 6; y++) for (int x = 1; x <= half * 2 - 1; x++) if (x != half) b.set(x, y, mast, Material.WHITE_WOOL);
                    b.set(half, 1, len - 3, Material.LODESTONE);
                    b.set(half, 1, 1, state(Material.OBSERVER).setValue(BlockStateProperties.FACING, Direction.SOUTH));
                    b.set(half, 0, -1, state(Material.DARK_OAK_TRAPDOOR).setValue(BlockStateProperties.OPEN, true));
                    b.set(half, 1, 3, seat(Material.SPRUCE_STAIRS));
                    b.set(half - 1, 1, 5, seat(Material.SPRUCE_STAIRS));
                    b.set(half + 1, 1, 5, seat(Material.SPRUCE_STAIRS));
                }
                if (type.equals("airship")) {
                    int mast = len / 2;
                    for (int y = 1; y <= 7; y++) for (int x = 0; x <= half * 2; x++) b.cells.remove(Structure.key(x, y, mast));
                    int x0 = -1, x1 = half * 2 + 1, z0 = 1, z1 = len - 2, y0 = 5, y1 = 11;
                    for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
                        boolean shell = x == x0 || x == x1 || y == y0 || y == y1 || z == z0 || z == z1;
                        boolean mouth = y == y0 && Math.abs(x - half) <= 1 && Math.abs(z - mast) <= 1;
                        if (shell && !mouth) b.set(x, y, z, (z % 4 == 0 && y > y0) ? Material.RED_WOOL : Material.WHITE_WOOL);
                    }
                    for (int[] c : new int[][] {{0, 2}, {half * 2, 2}, {0, len - 3}, {half * 2, len - 3}}) for (int y = 3; y < y0; y++) b.set(c[0], y, c[1], Material.SPRUCE_FENCE);
                    b.set(half, 1, mast, Material.CAMPFIRE);
                    b.set(half - 1, 1, mast, Material.CAMPFIRE);
                    b.set(half + 1, 1, mast, Material.CAMPFIRE);
                }
            }
            case "balloon", "montgolfiere" -> {
                int r = clamp(size, 3, 7, 4);
                int cy = r + 6;
                for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) {
                    double dd = Math.sqrt(x * x + y * y * 0.8 + z * z);
                    boolean mouth = y < -r + 2 && Math.abs(x) <= 1 && Math.abs(z) <= 1;
                    if (dd <= r + 0.5 && dd > r - 0.6 && !mouth) b.set(x + r, y + cy, z + r, (Math.abs(x) + Math.abs(z)) % 3 == 0 ? Material.ORANGE_WOOL : Material.YELLOW_WOOL);
                }
                for (int x = r - 1; x <= r + 1; x++) for (int z = r - 1; z <= r + 1; z++) b.set(x, 0, z, Material.SPRUCE_PLANKS);
                for (int x = r - 1; x <= r + 1; x++) for (int z = r - 1; z <= r + 1; z++) if (x != r || z != r) b.set(x, 1, z, x == r && z == r - 1 ? seat(Material.SPRUCE_STAIRS) : state(Material.SPRUCE_FENCE));
                b.set(r, 1, r, Material.CAMPFIRE);
                int top = cy - r;
                for (int[] c : new int[][] {{r - 1, r - 1}, {r + 1, r - 1}, {r - 1, r + 1}, {r + 1, r + 1}}) for (int y = 2; y <= top + 1; y++) if (!b.cells.containsKey(Structure.key(c[0], y, c[1]))) b.set(c[0], y, c[1], Material.SPRUCE_FENCE);
            }
            case "skyhouse", "maison-volante" -> SkyHouse.build(b, clamp(size, 33, 61, 41) | 1);
            case "skiff", "levitite" -> {
                int len = clamp(size, 7, 21, 11);
                for (int z = 0; z < len; z++) for (int x = 0; x < 5; x++) b.set(x, 1, z, (x == 0 || x == 4) ? Material.DARK_OAK_PLANKS : Material.SPRUCE_PLANKS);
                for (int z = 0; z < len; z++) {
                    b.set(0, 2, z, Material.DARK_OAK_FENCE);
                    b.set(4, 2, z, Material.DARK_OAK_FENCE);
                }
                for (int z = 1; z < len - 1; z += 2) for (int x = 1; x <= 3; x += 2) b.set(x, 0, z, Material.END_STONE_BRICKS);
                b.set(2, 1, len - 1, Material.LODESTONE);
                b.set(2, 2, 0, state(Material.OBSERVER).setValue(BlockStateProperties.FACING, Direction.SOUTH));
                b.set(2, 1, -1, state(Material.DARK_OAK_TRAPDOOR).setValue(BlockStateProperties.OPEN, true));
                b.set(2, 2, 2, seat(Material.DARK_OAK_STAIRS));
                b.set(1, 2, 5, seat(Material.DARK_OAK_STAIRS));
                b.set(3, 2, 5, seat(Material.DARK_OAK_STAIRS));
            }
            case "glider", "planeur" -> {
                for (int z = 0; z <= 7; z++) b.set(4, 0, z, Material.BIRCH_PLANKS);
                for (int x = 0; x <= 8; x++) for (int z = 4; z <= 5; z++) if (x != 4) b.set(x, 0, z, Material.BIRCH_SLAB);
                for (int x = 2; x <= 6; x++) if (x != 4) b.set(x, 0, 0, state(Material.BIRCH_TRAPDOOR));
                b.set(4, 1, 0, state(Material.BIRCH_TRAPDOOR).setValue(BlockStateProperties.OPEN, true).setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
                b.set(4, 1, 5, seat(Material.BIRCH_STAIRS));
                b.set(4, 0, 8, state(Material.OBSERVER).setValue(BlockStateProperties.FACING, Direction.SOUTH));
            }
            case "platform" -> {
                int w = clamp(size, 3, 16, 5);
                for (int x = 0; x < w; x++) for (int z = 0; z < w; z++) b.set(x, 0, z, (x == 0 || z == 0 || x == w - 1 || z == w - 1) ? Material.POLISHED_DEEPSLATE : Material.SMOOTH_STONE);
                b.kind = Structure.KINEMATIC;
                b.flags = 0;
                b.behavior = new Behavior.Shuttle(12, 0, 0, 2.0, 40);
            }
            case "elevator" -> {
                int w = clamp(size, 2, 12, 3);
                for (int x = 0; x < w; x++) for (int z = 0; z < w; z++) b.set(x, 0, z, (x + z) % 2 == 0 ? Material.IRON_BLOCK : Material.SMOOTH_STONE);
                b.kind = Structure.KINEMATIC;
                b.flags = 0;
                b.behavior = new Behavior.Shuttle(0, 10, 0, 2.0, 40);
            }
            case "carousel" -> {
                int r = clamp(size, 2, 15, 6);
                for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
                    if (x * x + z * z > r * r) continue;
                    double a = Math.atan2(z, x);
                    int sector = (int) Math.floor((a + Math.PI) / (Math.PI / 4));
                    b.set(x + r, 0, z + r, sector % 2 == 0 ? Material.YELLOW_CONCRETE : Material.BLUE_CONCRETE);
                }
                for (int y = 1; y <= 3; y++) b.set(r, y, r, Material.OAK_FENCE);
                b.set(r, 4, r, Material.GLOWSTONE);
                b.kind = Structure.KINEMATIC;
                b.flags = 0;
                b.behavior = new Behavior.Spin(0.5f);
            }
            case "tower" -> {
                int h = clamp(size, 4, 30, 10);
                for (int y = 0; y < h; y++) for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) b.set(x, y, z, y % 2 == 0 ? Material.BRICKS : Material.STONE_BRICKS);
                b.flags = 0;
            }
            case "dominos" -> {
                int n = clamp(size, 2, 20, 8);
                for (int i = 0; i < n; i++) for (int y = 0; y < 4; y++) for (int x = 0; x < 2; x++) b.set(x, y, i * 3, i % 2 == 0 ? Material.WHITE_CONCRETE : Material.BLACK_CONCRETE);
                b.flags = 0;
            }
            case "ramp" -> {
                int a = clamp(size, 5, 60, 20);
                for (int x = 0; x < 4; x++) for (int z = 0; z < 12; z++) b.set(x, 0, z, (x + z) % 2 == 0 ? Material.OAK_PLANKS : Material.BIRCH_PLANKS);
                b.kind = Structure.FIXED;
                b.flags = 0;
                b.pitch = (float) Math.toRadians(a);
            }
            case "wall" -> {
                int a = clamp(size, 5, 90, 30);
                for (int x = 0; x < 10; x++) for (int y = 0; y < 3; y++) b.set(x, y, 0, y == 2 ? Material.STONE_BRICKS : Material.MOSSY_STONE_BRICKS);
                b.kind = Structure.FIXED;
                b.flags = 0;
                b.yaw = (float) Math.toRadians(a);
            }
            case "steps" -> {
                int a = clamp(size, 5, 90, 30);
                for (int y = 0; y < 4; y++) for (int x = y; x < 9 - y; x++) for (int z = y; z < 9 - y; z++) b.set(x, y, z, (x + z) % 2 == 0 ? Material.WHITE_WOOL : Material.ORANGE_WOOL);
                b.kind = Structure.FIXED;
                b.flags = 0;
                b.yaw = (float) Math.toRadians(a);
            }
            case "plane" -> {
                BlockState prop = state(Material.OBSERVER).setValue(BlockStateProperties.FACING, Direction.SOUTH);
                BlockState rudder = state(Material.SPRUCE_TRAPDOOR).setValue(BlockStateProperties.OPEN, true);
                for (int z = 0; z <= 9; z++) for (int x = 3; x <= 5; x++) b.set(x, 0, z, x == 4 ? Material.SPRUCE_PLANKS : Material.BIRCH_PLANKS);
                for (int z = 5; z <= 6; z++) for (int x = 0; x <= 8; x++) if (x < 3 || x > 5) b.set(x, 0, z, Material.BIRCH_SLAB);
                for (int x = 1; x <= 7; x++) if (x < 3 || x > 5) b.set(x, 0, 1, Material.BIRCH_SLAB);
                b.set(4, 1, 1, Material.SPRUCE_PLANKS);
                b.set(4, 2, 1, Material.SPRUCE_PLANKS);
                b.set(4, 1, 0, rudder);
                b.set(4, 2, 0, rudder);
                for (int x = 3; x <= 5; x++) b.set(x, 1, 8, Material.GLASS);
                b.set(4, 1, 7, seat(Material.BIRCH_STAIRS));
                b.set(4, 0, 10, prop);
            }
            case "helico" -> {
                for (int x = 0; x <= 4; x++) for (int z = 0; z <= 7; z++) b.set(x, 0, z, Material.WHITE_CONCRETE);
                for (int y = 1; y <= 2; y++) for (int z = 0; z <= 7; z++) {
                    boolean window = z >= 4 || y == 2;
                    b.set(0, y, z, window ? Material.LIGHT_BLUE_STAINED_GLASS : Material.RED_CONCRETE);
                    b.set(4, y, z, window ? Material.LIGHT_BLUE_STAINED_GLASS : Material.RED_CONCRETE);
                }
                for (int y = 1; y <= 2; y++) for (int x = 1; x <= 3; x++) {
                    b.set(x, y, 7, Material.LIGHT_BLUE_STAINED_GLASS);
                    b.set(x, y, 0, Material.RED_CONCRETE);
                }
                for (int x = 0; x <= 4; x++) for (int z = 0; z <= 7; z++) b.set(x, 3, z, Material.WHITE_CONCRETE);
                for (int z = -6; z <= -1; z++) b.set(2, 2, z, Material.RED_CONCRETE);
                b.set(2, 3, -6, Material.RED_CONCRETE);
                b.set(2, 4, -6, Material.RED_CONCRETE);
                b.model(3, 3, -6, Material.IRON_BLOCK, "propeller", Direction.EAST.get3DDataValue());
                b.set(2, 2, -7, state(Material.DARK_OAK_TRAPDOOR).setValue(BlockStateProperties.OPEN, true));
                b.model(2, 4, 3, Material.IRON_BLOCK, "rotor", -1);
                b.set(2, 1, 1, state(Material.BLAST_FURNACE).setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                b.set(2, 1, 5, seat(Material.QUARTZ_STAIRS));
                b.set(1, 1, 3, seat(Material.QUARTZ_STAIRS));
                b.set(3, 1, 3, seat(Material.QUARTZ_STAIRS));
                for (int z = 0; z <= 7; z++) {
                    b.set(0, -1, z, z == 1 || z == 6 ? Material.BLACK_CONCRETE : Material.AIR);
                    b.set(4, -1, z, z == 1 || z == 6 ? Material.BLACK_CONCRETE : Material.AIR);
                }
                b.cells.values().removeIf(st -> st.isAir());
                b.gravity = 0f;
                b.linearDamping = 0.8f;
                b.angularDamping = 2f;
                b.flags = 0;
            }
            case "drone" -> {
                for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) b.set(x, 0, z, Material.GRAY_CONCRETE);
                for (int[] c : new int[][] {{-1, -1}, {3, -1}, {-1, 3}, {3, 3}}) {
                    b.set(c[0] < 0 ? 0 : 2, 0, c[1] < 0 ? -1 : 3, Material.BLACK_CONCRETE);
                    b.model(c[0], 0, c[1], Material.IRON_BLOCK, "rotor", -1);
                }
                b.set(1, 1, 1, seat(Material.POLISHED_BLACKSTONE_STAIRS));
                b.set(1, 0, -1, state(Material.BLAST_FURNACE).setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                b.set(1, 0, 3, Material.GLASS);
                b.gravity = 0f;
                b.linearDamping = 1.0f;
                b.angularDamping = 2f;
                b.flags = 0;
            }
            case "rocket" -> {
                for (int y = 0; y < 12; y++) for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) {
                    boolean shell = x != 1 || z != 1 || y == 0;
                    if (!shell) continue;
                    if (y >= 10 && (x != 1 && z != 1)) continue;
                    b.set(x, y, z, y >= 9 ? Material.RED_CONCRETE : (y % 4 == 0 ? Material.BLACK_CONCRETE : Material.WHITE_CONCRETE));
                }
                b.set(1, 12, 1, Material.RED_CONCRETE);
                b.set(1, 1, 1, seat(Material.QUARTZ_STAIRS));
                b.set(1, 0, 1, state(Material.DISPENSER).setValue(BlockStateProperties.FACING, Direction.UP));
                for (int[] f : new int[][] {{-1, 1}, {3, 1}, {1, -1}, {1, 3}}) {
                    b.set(f[0], 0, f[1], Material.RED_CONCRETE);
                    b.set(f[0], 1, f[1], Material.RED_CONCRETE);
                }
                b.set(1, 2, 0, Material.GLASS);
                b.flags = 0;
            }
            case "sub" -> {
                for (int z = 0; z <= 11; z++) for (int x = 0; x <= 4; x++) for (int y = 0; y <= 3; y++) {
                    boolean shell = x == 0 || x == 4 || y == 0 || y == 3 || z == 0 || z == 11;
                    boolean nose = (z >= 10 || z <= 0) && (x == 0 || x == 4) && (y == 0 || y == 3);
                    if (!shell || nose) continue;
                    boolean port = (x == 0 || x == 4) && y == 2 && z % 3 == 1;
                    b.set(x, y, z, port || (z == 11 && y >= 1 && y <= 2) ? Material.GLASS : (y == 3 ? Material.YELLOW_CONCRETE : Material.ORANGE_CONCRETE));
                }
                for (int z = 5; z <= 7; z++) for (int y = 4; y <= 5; y++) b.set(2, y, z, Material.YELLOW_CONCRETE);
                b.set(2, 5, 8, Material.GLASS);
                b.model(2, 1, -1, Material.IRON_BLOCK, "propeller", Direction.NORTH.get3DDataValue());
                b.set(2, 2, -1, state(Material.DARK_OAK_TRAPDOOR).setValue(BlockStateProperties.OPEN, true));
                b.set(2, 1, 1, state(Material.BLAST_FURNACE).setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                b.set(2, 1, 8, seat(Material.SMOOTH_QUARTZ_STAIRS));
                b.set(1, 1, 5, seat(Material.SMOOTH_QUARTZ_STAIRS));
                b.set(3, 1, 5, seat(Material.SMOOTH_QUARTZ_STAIRS));
                b.model(2, 2, 10, Material.LANTERN, "lantern", -1);
                b.gravity = 0f;
                b.linearDamping = 1.2f;
                b.angularDamping = 2f;
                b.flags = 0;
            }
            case "speedboat" -> {
                hull(b, clamp(size, 7, 25, 9), 2, 1);
                b.set(2, 1, 1, state(Material.OBSERVER).setValue(BlockStateProperties.FACING, Direction.SOUTH));
                b.set(2, 0, -1, state(Material.DARK_OAK_TRAPDOOR).setValue(BlockStateProperties.OPEN, true));
                b.set(2, 1, 3, seat(Material.DARK_OAK_STAIRS));
                b.set(1, 1, 5, seat(Material.DARK_OAK_STAIRS));
                b.set(3, 1, 5, seat(Material.DARK_OAK_STAIRS));
            }
            case "barge" -> {
                int w = clamp(size, 5, 21, 9);
                for (int x = 0; x < w; x++) for (int z = 0; z < w + 4; z++) {
                    b.set(x, 0, z, (x + z) % 2 == 0 ? Material.OAK_PLANKS : Material.STRIPPED_OAK_LOG);
                    if (x == 0 || x == w - 1 || z == 0 || z == w + 3) b.set(x, 1, z, Material.OAK_PLANKS);
                }
            }
            case "house" -> {
                int a = clamp(size, 0, 90, 20);
                for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) {
                    b.set(x, 0, z, Material.SPRUCE_PLANKS);
                    b.set(x, 4, z, Material.DARK_OAK_PLANKS);
                    boolean edge = x == 0 || z == 0 || x == 6 || z == 6;
                    for (int y = 1; y <= 3 && edge; y++) {
                        boolean door = z == 0 && x == 3 && y <= 2;
                        boolean window = y == 2 && (x == 0 || x == 6) && (z == 2 || z == 4);
                        if (door || window) continue;
                        b.set(x, y, z, (x == 0 || x == 6) && (z == 0 || z == 6) ? Material.STRIPPED_SPRUCE_LOG : Material.WHITE_TERRACOTTA);
                    }
                }
                b.kind = Structure.FIXED;
                b.flags = 0;
                b.yaw = (float) Math.toRadians(a);
            }
            case "bridge" -> {
                int a = clamp(size, 0, 90, 15);
                int len = 17;
                for (int z = 0; z < len; z++) {
                    int halves = Math.min(Math.min(z, len - 1 - z), 6);
                    int full = halves / 2;
                    boolean slab = halves % 2 == 1;
                    for (int x = 0; x < 5; x++) {
                        if (x == 0 || x == 4) {
                            for (int y = 0; y < full + (slab ? 1 : 0); y++) b.set(x, y, z, Material.STRIPPED_SPRUCE_LOG);
                            b.set(x, full + (slab ? 1 : 0), z, Material.SPRUCE_FENCE);
                            continue;
                        }
                        for (int y = 0; y < full; y++) b.set(x, y, z, Material.SPRUCE_PLANKS);
                        if (slab) b.set(x, full, z, Material.SPRUCE_SLAB);
                    }
                }
                b.cells.values().removeIf(st -> st.isAir());
                b.kind = Structure.FIXED;
                b.flags = 0;
                b.yaw = (float) Math.toRadians(a);
            }
            case "stairs" -> {
                int a = clamp(size, 0, 90, 25);
                for (int z = 0; z < 6; z++) for (int x = 0; x < 3; x++) {
                    for (int y = 0; y < z; y++) b.set(x, y, z, Material.STONE_BRICKS);
                    b.set(x, z, z, state(Material.STONE_BRICK_STAIRS).setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                }
                b.kind = Structure.FIXED;
                b.flags = 0;
                b.yaw = (float) Math.toRadians(a);
            }
            default -> {
                return null;
            }
        }
        return b;
    }

    public static BlockState seat(Material m) {
        return state(m).setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
    }

    private static void hull(Built b, int len, int half, int walls) {
        int width = half * 2 + 1;
        for (int z = 0; z < len; z++) {
            int taper = Math.max(0, Math.max(2 - z, z - (len - 3)));
            int lo = Math.min(half, taper);
            int hi = width - 1 - lo;
            for (int x = lo; x <= hi; x++) {
                b.set(x, 0, z, Material.SPRUCE_PLANKS);
            }
            for (int y = 1; y <= walls; y++) {
                b.set(lo, y, z, y == walls ? Material.STRIPPED_DARK_OAK_LOG : Material.DARK_OAK_PLANKS);
                b.set(hi, y, z, y == walls ? Material.STRIPPED_DARK_OAK_LOG : Material.DARK_OAK_PLANKS);
            }
        }
        for (int x = 0; x < width; x++) {
            for (int y = 1; y <= walls; y++) {
                if (b.cells.containsKey(Structure.key(x, 0, 0))) b.set(x, y, 0, Material.DARK_OAK_PLANKS);
                if (b.cells.containsKey(Structure.key(x, 0, len - 1))) b.set(x, y, len - 1, Material.DARK_OAK_PLANKS);
            }
        }
    }

    private static int clamp(int v, int lo, int hi, int def) {
        if (v <= 0) {
            return def;
        }
        return Math.max(lo, Math.min(hi, v));
    }
}
