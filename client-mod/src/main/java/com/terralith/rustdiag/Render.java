package com.terralith.rustdiag;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class Render {
    private static final double RADIUS = 10;
    private static final Map<String, EntityDataAccessor<?>> ACCESSORS = new HashMap<>();
    private static Path path;

    private Render() {
    }

    public static void dump(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return;
        }
        List<String> out = new ArrayList<>();
        Vec3 me = p.position();
        List<Entity> found = new ArrayList<>(mc.level.getEntities((Entity) null, p.getBoundingBox().inflate(RADIUS), e -> e != p && e.position().distanceTo(me) <= RADIUS));
        found.sort(Comparator.comparingDouble(e -> e.position().distanceToSqr(me)));
        List<String> blocks = blocks(mc, p);
        long ms = System.currentTimeMillis();
        out.add("RENDER dump ms=" + ms + " gt=" + mc.level.getGameTime() + " pos=" + Diag.v(me) + " rot=" + Diag.f(p.getYRot()) + "," + Diag.f(p.getXRot()) + " rayon=" + RADIUS + " entites=" + found.size() + " blocs=" + blocks.size() + " fps=" + mc.getFps());
        for (Entity e : found) {
            try {
                out.add(entity(mc, e, me));
            } catch (RuntimeException ex) {
                out.add("RENDER E id=" + e.getId() + " type=" + e.getType().toShortString() + " erreur=" + ex);
            }
        }
        out.addAll(blocks);
        out.add("RENDER " + Perf.configLine(mc));
        String perf = Perf.snapshot(mc);
        if (perf != null) {
            out.add("RENDER " + perf);
        }
        out.add("RENDER fin ms=" + ms);
        String where = write(out);
        p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Dump RENDER : " + found.size() + " entités, " + blocks.size() + " blocs (" + where + ")"));
    }

    private static String write(List<String> lines) {
        if (Diag.on()) {
            for (String l : lines) {
                Diag.line(l);
            }
            return Diag.path() == null ? "journal" : "journal " + Diag.path().getFileName();
        }
        try {
            if (path == null) {
                Path dir = FabricLoader.getInstance().getGameDir().resolve("rustdiag");
                Files.createDirectories(dir);
                path = dir.resolve("render-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".log");
            }
            Files.writeString(path, String.join("\n", lines) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return path.getFileName().toString();
        } catch (IOException e) {
            return "écriture impossible";
        }
    }

    private static List<String> blocks(Minecraft mc, LocalPlayer p) {
        List<String> out = new ArrayList<>();
        BlockPos c = p.blockPosition();
        int r = (int) RADIUS;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + y * y + z * z > RADIUS * RADIUS) {
                        continue;
                    }
                    m.set(c.getX() + x, c.getY() + y, c.getZ() + z);
                    BlockState st = mc.level.getBlockState(m);
                    if (watched(st)) {
                        out.add("RENDER B pos=" + m.getX() + "," + m.getY() + "," + m.getZ() + " state=" + st + light(mc, m));
                    }
                }
            }
        }
        return out;
    }

    private static boolean watched(BlockState st) {
        return st.is(Blocks.TARGET) || st.is(Blocks.BARRIER) || st.is(Blocks.LIGHT) || st.is(Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE) || st.is(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE)
            || st.is(Blocks.REDSTONE_WIRE) || st.is(Blocks.REDSTONE_BLOCK) || st.is(Blocks.REDSTONE_LAMP) || st.is(Blocks.REDSTONE_TORCH) || st.is(Blocks.REDSTONE_WALL_TORCH);
    }

    private static String light(Minecraft mc, BlockPos pos) {
        return " lumiere=bloc" + mc.level.getBrightness(LightLayer.BLOCK, pos) + "/ciel" + mc.level.getBrightness(LightLayer.SKY, pos);
    }

    private static String entity(Minecraft mc, Entity e, Vec3 me) {
        StringBuilder b = new StringBuilder("RENDER E id=").append(e.getId()).append(" type=").append(e.getType().toShortString());
        b.append(" d=").append(Diag.f(e.position().distanceTo(me)));
        b.append(" pos=").append(Diag.v(e.position()));
        b.append(" prev=").append(Diag.f(e.xo)).append(",").append(Diag.f(e.yo)).append(",").append(Diag.f(e.zo));
        b.append(" rot=").append(Diag.f(e.getYRot())).append(",").append(Diag.f(e.getXRot()));
        b.append(" rotPrev=").append(Diag.f(e.yRotO)).append(",").append(Diag.f(e.xRotO));
        b.append(" box=").append(Diag.box(e.getBoundingBox()));
        b.append(" vehicle=").append(e.getVehicle() == null ? -1 : e.getVehicle().getId());
        b.append(" passengers=");
        List<Entity> pass = e.getPassengers();
        for (int i = 0; i < pass.size(); i++) {
            b.append(i == 0 ? "" : ",").append(pass.get(i).getId());
        }
        if (pass.isEmpty()) {
            b.append('-');
        }
        BlockPos bp = e.blockPosition();
        b.append(" case=").append(bp.getX()).append(",").append(bp.getY()).append(",").append(bp.getZ());
        b.append(" sous=").append(mc.level.getBlockState(bp));
        b.append(light(mc, bp));
        if (e instanceof Display d) {
            display(b, d);
        }
        return b.toString();
    }

    private static void display(StringBuilder b, Display d) {
        b.append(" tr=").append(vec(read(Display.class, "DATA_TRANSLATION_ID", d)));
        b.append(" gauche=").append(quat(read(Display.class, "DATA_LEFT_ROTATION_ID", d)));
        b.append(" echelle=").append(vec(read(Display.class, "DATA_SCALE_ID", d)));
        b.append(" droite=").append(quat(read(Display.class, "DATA_RIGHT_ROTATION_ID", d)));
        b.append(" interp=").append(read(Display.class, "DATA_TRANSFORMATION_INTERPOLATION_DURATION_ID", d));
        b.append(" delai=").append(read(Display.class, "DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID", d));
        b.append(" tp=").append(read(Display.class, "DATA_POS_ROT_INTERPOLATION_DURATION_ID", d));
        b.append(" luminosite=").append(read(Display.class, "DATA_BRIGHTNESS_OVERRIDE_ID", d));
        b.append(" portee=").append(read(Display.class, "DATA_VIEW_RANGE_ID", d));
        b.append(" billboard=").append(read(Display.class, "DATA_BILLBOARD_RENDER_CONSTRAINTS_ID", d));
        b.append(" lueur=").append(read(Display.class, "DATA_GLOW_COLOR_OVERRIDE_ID", d));
        b.append(" ombre=").append(read(Display.class, "DATA_SHADOW_RADIUS_ID", d));
        b.append(" w=").append(read(Display.class, "DATA_WIDTH_ID", d)).append(" h=").append(read(Display.class, "DATA_HEIGHT_ID", d));
        Display.RenderState rs = d.renderState();
        if (rs != null) {
            com.mojang.math.Transformation t = rs.transformation().get(1.0f);
            b.append(" rendu=[tr=").append(vec(t.translation())).append(" gauche=").append(quat(t.leftRotation())).append(" echelle=").append(vec(t.scale())).append(" droite=").append(quat(t.rightRotation()))
                .append(" lum=").append(rs.brightnessOverride()).append("]");
        }
        if (d instanceof Display.BlockDisplay) {
            b.append(" bloc=").append(read(Display.BlockDisplay.class, "DATA_BLOCK_STATE_ID", d));
        } else if (d instanceof Display.ItemDisplay) {
            b.append(" objet=").append(read(Display.ItemDisplay.class, "DATA_ITEM_STACK_ID", d)).append(" mode=").append(read(Display.ItemDisplay.class, "DATA_ITEM_DISPLAY_ID", d));
        } else if (d instanceof Display.TextDisplay) {
            b.append(" texte=").append(read(Display.TextDisplay.class, "DATA_TEXT_ID", d));
        }
    }

    private static Object read(Class<?> owner, String field, Entity e) {
        String key = owner.getName() + "#" + field;
        EntityDataAccessor<?> acc = ACCESSORS.get(key);
        if (acc == null) {
            try {
                Field f = owner.getDeclaredField(field);
                f.setAccessible(true);
                acc = (EntityDataAccessor<?>) f.get(null);
                ACCESSORS.put(key, acc);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return "?";
            }
        }
        return e.getEntityData().get(acc);
    }

    private static String vec(Object o) {
        if (o instanceof org.joml.Vector3fc v) {
            return String.format(Locale.ROOT, "%.4f,%.4f,%.4f", v.x(), v.y(), v.z());
        }
        return String.valueOf(o);
    }

    private static String quat(Object o) {
        if (o instanceof org.joml.Quaternionfc q) {
            return String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", q.x(), q.y(), q.z(), q.w());
        }
        return String.valueOf(o);
    }
}
