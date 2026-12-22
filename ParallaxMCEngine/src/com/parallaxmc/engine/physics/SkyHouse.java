package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Structure;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.bukkit.Material;

final class SkyHouse {
    private static final int MID = 10;
    private static final int LEFT = 4;
    private static final int RIGHT = 16;
    private static final int UPPER = 5;
    private static final int ROOF = 10;
    private static final int HEIGHT = 8;
    private static final int BASE = 14;
    private static final int CORNER = 5;
    private static final int[] TAPER = {1, 1, 2, 2, 4, 4, 6, 6};

    private final Shapes.Built b;
    private final int length;
    private final int back = 6;
    private final int front;
    private final int middle;

    private SkyHouse(Shapes.Built b, int length) {
        this.b = b;
        this.length = length;
        this.front = length - 7;
        this.middle = length / 2;
    }

    static void build(Shapes.Built b, int length) {
        SkyHouse h = new SkyHouse(b, length);
        h.deck();
        h.walls();
        h.stairs();
        h.furniture();
        h.burners();
        h.envelope();
        h.engines();
        b.behavior = new Cruise(60, 6, 25);
    }

    private static BlockState facing(Material m, Direction d) {
        return Shapes.state(m).setValue(BlockStateProperties.HORIZONTAL_FACING, d);
    }

    private boolean free(int x, int y, int z) {
        return !b.cells.containsKey(Structure.key(x, y, z));
    }

    private void deck() {
        for (int x = LEFT - 2; x <= RIGHT + 2; x++) {
            for (int z = back - 2; z <= front + 2; z++) {
                boolean edge = x == LEFT - 2 || x == RIGHT + 2 || z == back - 2 || z == front + 2;
                b.set(x, 0, z, edge ? Material.BROWN_TERRACOTTA : Material.PACKED_MUD);
                boolean gate = Math.abs(z - middle) <= 1 || Math.abs(x - MID) <= 1 && z > middle;
                if (edge && !gate) {
                    b.set(x, 1, z, Material.DARK_OAK_FENCE);
                }
            }
        }
        for (int k = -1; k <= 1; k++) {
            b.set(LEFT - 3, 0, middle + k, facing(Material.SPRUCE_STAIRS, Direction.EAST));
            b.set(RIGHT + 3, 0, middle + k, facing(Material.SPRUCE_STAIRS, Direction.WEST));
            b.set(MID + k, 0, front + 3, facing(Material.SPRUCE_STAIRS, Direction.NORTH));
        }
    }

    private void walls() {
        for (int x = LEFT; x <= RIGHT; x++) {
            for (int z = back; z <= front; z++) {
                b.set(x, UPPER, z, Material.PACKED_MUD);
                b.set(x, ROOF, z, Material.BROWN_TERRACOTTA);
                boolean side = x == LEFT || x == RIGHT;
                boolean end = z == back || z == front;
                if (!side && !end) {
                    continue;
                }
                b.set(x, ROOF + 1, z, Material.DARK_OAK_FENCE);
                for (int y = 1; y < ROOF; y++) {
                    if (y == UPPER) {
                        continue;
                    }
                    int row = y % UPPER;
                    boolean door = y <= 3 && (side && Math.abs(z - middle) <= 1 || z == front && Math.abs(x - MID) <= 1);
                    boolean window = (row == 2 || row == 3) && !(side && end) && (side ? (z - middle) % 4 == 2 || (z - middle) % 4 == -2 : Math.abs(x - MID) == 3);
                    if (door) {
                        continue;
                    }
                    b.set(x, y, z, side && end ? Material.STRIPPED_SPRUCE_LOG : window ? Material.GLASS : Material.WHITE_TERRACOTTA);
                }
            }
        }
    }

    private void stairs() {
        for (int k = 0; k < UPPER; k++) {
            for (int x = LEFT + 1; x <= LEFT + 2; x++) {
                int z = back + 2 + k;
                b.set(x, 1 + k, z, facing(Material.OAK_STAIRS, Direction.SOUTH));
                for (int y = 1; y <= k; y++) {
                    b.set(x, y, z, Material.PACKED_MUD);
                }
                if (k < UPPER - 1) {
                    b.cells.remove(Structure.key(x, UPPER, z));
                }
            }
        }
        for (int z = back + 1; z <= back + 5; z++) {
            b.set(LEFT + 3, UPPER + 1, z, Material.OAK_FENCE);
        }
        for (int y = UPPER + 1; y <= ROOF; y++) {
            b.set(RIGHT - 1, y, front - 2, facing(Material.LADDER, Direction.WEST));
        }
    }

    private void furniture() {
        BlockState lamp = Shapes.state(Material.LANTERN).setValue(BlockStateProperties.HANGING, true);
        for (int z = back + 3; z < front; z += 5) {
            b.set(MID, UPPER - 1, z, lamp);
            b.set(MID, ROOF - 1, z, lamp);
        }
        for (int z = back + 1; z <= back + 3; z++) {
            b.set(RIGHT - 1, 1, z, Material.BOOKSHELF);
            b.set(RIGHT - 1, 2, z, Material.BOOKSHELF);
        }
        b.set(RIGHT - 1, 1, front - 1, Material.CRAFTING_TABLE);
        b.set(RIGHT - 2, 1, front - 1, Material.BARREL);
        for (int x = MID - 1; x <= MID + 1; x++) {
            b.set(x, UPPER + 1, middle, Material.SPRUCE_PLANKS);
        }
        for (int x = LEFT + 2; x <= LEFT + 4; x++) {
            b.set(x, UPPER + 1, front - 1, facing(Material.BIRCH_STAIRS, Direction.SOUTH));
        }
        b.set(MID, 1, front - 3, Shapes.seat(Material.DARK_OAK_STAIRS));
    }

    private void burners() {
        for (int x = MID - 2; x <= MID + 2; x++) {
            for (int z = middle - 2; z <= middle + 2; z++) {
                boolean ring = Math.abs(x - MID) == 2 || Math.abs(z - middle) == 2;
                b.set(x, ROOF + 1, z, ring ? Material.DARK_OAK_FENCE : Material.SOUL_CAMPFIRE);
            }
        }
    }

    private boolean inside(int x, int y, int z) {
        int past = Math.abs(z - middle) - (middle - TAPER.length);
        if (past > TAPER.length) {
            return false;
        }
        int less = past <= 0 ? 0 : TAPER[past - 1];
        int wide = MID - less;
        int tall = HEIGHT - less;
        int dx = Math.abs(x - MID);
        int dy = Math.abs(y - BASE - HEIGHT);
        return dx <= wide && dy <= tall && dx + dy <= wide + tall - CORNER;
    }

    private void envelope() {
        for (int x = 0; x <= MID * 2; x++) {
            for (int y = BASE; y <= BASE + HEIGHT * 2; y++) {
                for (int z = 0; z < length; z++) {
                    boolean mouth = y == BASE && Math.abs(x - MID) <= 1 && Math.abs(z - middle) <= 1;
                    if (!inside(x, y, z) || mouth) {
                        continue;
                    }
                    if (!inside(x - 1, y, z) || !inside(x + 1, y, z) || !inside(x, y - 1, z) || !inside(x, y + 1, z) || !inside(x, y, z - 1) || !inside(x, y, z + 1)) {
                        boolean red = Math.abs(z - middle) <= 3 || Math.abs(z - middle) > middle - TAPER.length;
                        b.set(x, y, z, red ? Material.RED_TERRACOTTA : Material.SNOW_BLOCK);
                    }
                }
            }
        }
        for (int x : new int[] {LEFT + 2, RIGHT - 2}) {
            for (int z : new int[] {middle - 8, middle, middle + 8}) {
                for (int y = ROOF + 1; y < BASE + HEIGHT && free(x, y, z); y++) {
                    b.set(x, y, z, Material.SPRUCE_LOG);
                }
            }
        }
    }

    private void engines() {
        for (int x : new int[] {MID - 5, MID + 5}) {
            b.set(x, 1, back - 2, Shapes.state(Material.OBSERVER).setValue(BlockStateProperties.FACING, Direction.SOUTH));
        }
        BlockState rudder = facing(Material.DARK_OAK_TRAPDOOR, Direction.EAST).setValue(BlockStateProperties.OPEN, true);
        b.set(MID, 1, back - 2, rudder);
        b.set(MID, 0, back - 3, rudder);
    }
}
