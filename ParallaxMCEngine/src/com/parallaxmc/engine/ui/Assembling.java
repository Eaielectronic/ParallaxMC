package com.parallaxmc.engine.ui;

import com.parallaxmc.api.event.AssembleRequestEvent;
import com.parallaxmc.api.event.StructureAssembledEvent;
import com.parallaxmc.engine.BlockShapes;
import com.parallaxmc.engine.Engine;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.Registry;
import com.parallaxmc.engine.RenderHooks;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.api.Handle;
import com.parallaxmc.engine.machines.Assembly;
import com.parallaxmc.engine.machines.BlockRules;
import com.parallaxmc.engine.machines.Yard;
import com.parallaxmc.engine.physics.Flex;
import com.parallaxmc.engine.physics.Pick;
import com.parallaxmc.engine.physics.Shapes;
import com.parallaxmc.engine.physics.SimWorld;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Assembling {
    final Commands commands;

    Assembling(Commands commands) {
        this.commands = commands;
    }

    public Structure spawnBuilt(Player p, Shapes.Built b, String name) {
        Engine e = commands.e();
        SimWorld sw = e.world(p.getWorld());
        int[] size = b.size();
        Location l = p.getLocation();
        Vector f = l.getDirection().setY(0);
        if (f.lengthSquared() < 1e-6) f = new Vector(0, 0, 1);
        f.normalize();
        double dist = Math.max(size[0], size[2]) * 0.5 + 3;
        double cx = l.getX() + f.getX() * dist;
        double cz = l.getZ() + f.getZ() * dist;
        double oy = Math.floor(l.getY()) + (b.kind == Structure.DYNAMIC ? 2 : 0);
        if (name.equals("airship")) oy += 3;
        double ox = Math.floor(cx - size[0] / 2.0);
        double oz = Math.floor(cz - size[2] / 2.0);
        Structure first = null;
        for (Shapes.Built part : Shapes.split(b)) {
            Structure s = new Structure(e.newId(), sw, part.name, part.kind, part.flags, part.voxels(), part.states(), part.attachments());
            s.gravityScale = part.gravity;
            s.linearDamping = part.linearDamping;
            s.angularDamping = part.angularDamping;
            s.behavior = part.behavior;
            e.add(s, ox, oy, oz, new Quaternionf().rotateY(part.yaw).rotateX(-part.pitch));
            if (first == null) {
                first = s;
            }
        }
        return first;
    }

    public final Map<UUID, Object[]> previews = new HashMap<>();

    public void preview(Player p, Block start) {
        if (Assembly.natural(start.getType()) && start.getType() != Material.STONE && start.getType() != Material.SAND && start.getType() != Material.DIRT) {
            p.sendMessage(Lang.t("engine.commands.est_terrain_naturel_vise_bloc"));
            return;
        }
        List<Block> blocks = Assembly.flood(start, false, 8192, commands.plugin.glue);
        boolean trimmed = false;
        if (blocks == null) {
            blocks = Assembly.flood(start, true, 8192, commands.plugin.glue);
            trimmed = true;
        }
        if (blocks == null) {
            p.sendMessage(Lang.t("engine.commands.plus_blocs_relies_delimite_une"));
            return;
        }
        int engines = 0, rudders = 0, wings = 0, seats = 0, fluids = 0;
        for (Block b : blocks) {
            BlockState st = ((CraftBlockData) b.getBlockData()).getState();
            if (st.is(Blocks.OBSERVER) || st.is(Blocks.BLAST_FURNACE)) engines++;
            else if (st.getBlock() instanceof TrapDoorBlock) rudders++;
            else if (st.getBlock() instanceof SlabBlock) wings++;
            else if (BlockShapes.isSeat(st)) seats++;
        }
        previews.put(p.getUniqueId(), new Object[] {start, System.currentTimeMillis()});
        String kind = engines > 0 ? (wings > 0 ? "avion" : Lang.raw("engine.commands.engin_moteur")) : seats > 0 ? Lang.raw("engine.commands.structure_avec_sieges") : "structure";
        if (commands.e().render != RenderHooks.NONE) {
            commands.e().render.preview(p, blocks, String.format(Lang.raw("engine.commands.apercu_blocs_moteur_gouverne_aile"), blocks.size(), kind, engines, rudders, wings, seats));
        } else {
            final List<Block> shown = blocks;
            for (int k = 0; k < 8; k++) {
                Bukkit.getScheduler().runTaskLater(commands.plugin, () -> {
                    Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(80, 255, 120), 1.0f);
                    int step = Math.max(1, shown.size() / 500);
                    for (int i = 0; i < shown.size(); i += step) {
                        Block b = shown.get(i);
                        p.spawnParticle(Particle.DUST, b.getX() + 0.5, b.getY() + 1.02, b.getZ() + 0.5, 1, 0.2, 0, 0.2, 0, dust);
                    }
                }, k * 10L);
            }
        }
        p.sendMessage(Lang.t("engine.commands.apercu_blocs_relies_moteur_gouvernail", blocks.size(), kind, engines, rudders, wings, seats, (trimmed ? Lang.t("engine.commands.sol_naturel_est_exclu") : "")));
        if (engines > 0 && seats == 0) p.sendMessage(Lang.t("engine.commands.astuce_ajoute_escalier_pose_endroit"));
        Component bar = Component.text(Lang.t("engine.commands.assembler"), NamedTextColor.GOLD)
            .clickEvent(ClickEvent.runCommand("/re assemble"))
            .append(Component.text("  "))
            .append(Component.text(Lang.t("engine.commands.volant"), NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/re assemble volant")))
            .append(Component.text("  "))
            .append(Component.text(Lang.t("engine.commands.roue"), NamedTextColor.GRAY).clickEvent(ClickEvent.runCommand("/parallax assemble wheel")))
            .append(Component.text("  "))
            .append(Component.text(Lang.t("engine.commands.souple"), NamedTextColor.LIGHT_PURPLE).clickEvent(ClickEvent.runCommand("/re assemble souple")))
            .append(Component.text("  "))
            .append(Component.text(Lang.t("engine.commands.fixe"), NamedTextColor.WHITE).clickEvent(ClickEvent.runCommand("/re assemble fixed")));
        p.sendMessage(bar);
    }

    void assembleConnected(Player p, String mode) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        RayTraceResult rt = p.getWorld().rayTraceBlocks(eye, dir, 32, FluidCollisionMode.NEVER, true);
        SimWorld sw = commands.e().worlds.get(p.getWorld());
        Pick.Hit h = sw == null ? null : Pick.structures(sw, eye.getX(), eye.getY(), eye.getZ(), dir.getX(), dir.getY(), dir.getZ(), 32);
        if (h != null && (rt == null || rt.getHitPosition().distance(eye.toVector()) > h.dist)) {
            p.sendMessage(Lang.t("engine.commands.est_deja_une_structure_physique", h.s.id, h.s.name, h.s.id));
            return;
        }
        Block start = rt == null ? null : rt.getHitBlock();
        Object[] pv = previews.get(p.getUniqueId());
        if (pv != null && System.currentTimeMillis() - (Long) pv[1] < 60000 && ((Block) pv[0]).getWorld() == p.getWorld() && !((Block) pv[0]).getType().isAir()) {
            start = (Block) pv[0];
            previews.remove(p.getUniqueId());
        }
        if (start == null) {
            p.sendMessage(Lang.t("engine.commands.vise_bloc_construction_moins_blocs"));
            return;
        }
        List<Block> blocks = Assembly.flood(start, false, 8192, commands.plugin.glue);
        boolean trimmed = false;
        if (blocks == null) {
            blocks = Assembly.flood(start, true, 8192, commands.plugin.glue);
            trimmed = true;
            if (blocks == null) {
                p.sendMessage(Lang.t("engine.commands.plus_blocs_relies_construction_touche"));
                return;
            }
        }
        if (trimmed) {
            p.sendMessage(Lang.t("engine.commands.construction_touchait_sol_terrain_naturel"));
        }
        fromBlocks(p, blocks, mode);
    }

    public List<Structure> assembleQuiet(List<Block> blocks, String mode) {
        return blocks.isEmpty() ? List.of() : fromBlocks(null, blocks, mode);
    }

    void assemble(Player p, String mode) {
        Location a = commands.plugin.pos1.get(p.getUniqueId());
        Location b = commands.plugin.pos2.get(p.getUniqueId());
        if (mode.equals("connected") || mode.equals("auto") || mode.startsWith("relie") || a == null || b == null || a.getWorld() != b.getWorld()) {
            String m = mode.equals("connected") || mode.equals("auto") || mode.startsWith("relie") ? "dynamic" : mode;
            assembleConnected(p, m);
            return;
        }
        int x0 = Math.min(a.getBlockX(), b.getBlockX());
        int y0 = Math.min(a.getBlockY(), b.getBlockY());
        int z0 = Math.min(a.getBlockZ(), b.getBlockZ());
        int x1 = Math.max(a.getBlockX(), b.getBlockX());
        int y1 = Math.max(a.getBlockY(), b.getBlockY());
        int z1 = Math.max(a.getBlockZ(), b.getBlockZ());
        long vol = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (vol > 200_000) {
            p.sendMessage(Lang.t("engine.commands.zone_trop_grande_blocs", vol));
            return;
        }
        World w = a.getWorld();
        Shapes.Built built = new Shapes.Built();
        built.name = "assembled";
        List<Block> blocks = new ArrayList<>();
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
            Block bl = w.getBlockAt(x, y, z);
            Material m = bl.getType();
            if (m.isAir() || m == Material.WATER || m == Material.LAVA || m == Material.BEDROCK) continue;
            built.set(x - x0, y - y0, z - z0, ((CraftBlockData) bl.getBlockData()).getState());
            blocks.add(bl);
        }
        if (built.cells.isEmpty()) {
            p.sendMessage(Lang.t("engine.commands.aucun_bloc_dans_zone"));
            return;
        }
        if (commands.plugin.glue != null) {
            List<Block> more = commands.plugin.glue.expand(new ArrayList<>(blocks), 8192);
            if (more.size() > blocks.size()) {
                assembleBlocks(p, more, mode);
                commands.plugin.pos1.remove(p.getUniqueId());
                commands.plugin.pos2.remove(p.getUniqueId());
                return;
            }
        }
        commands.plugin.pos1.remove(p.getUniqueId());
        commands.plugin.pos2.remove(p.getUniqueId());
        finishAssemble(p, w, built, blocks, x0, y0, z0, mode);
    }

    public void assembleBlocks(Player p, List<Block> blocks, String mode) {
        if (!blocks.isEmpty()) {
            fromBlocks(p, blocks, mode);
        }
    }

    private List<Structure> fromBlocks(Player p, List<Block> blocks, String mode) {
        World w = blocks.get(0).getWorld();
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE;
        for (Block b : blocks) {
            x0 = Math.min(x0, b.getX());
            y0 = Math.min(y0, b.getY());
            z0 = Math.min(z0, b.getZ());
        }
        Shapes.Built built = new Shapes.Built();
        built.name = "assembled";
        for (Block b : blocks) {
            built.set(b.getX() - x0, b.getY() - y0, b.getZ() - z0, ((CraftBlockData) b.getBlockData()).getState());
        }
        return finishAssemble(p, w, built, blocks, x0, y0, z0, mode);
    }

    public List<Structure> finishAssemble(Player p, World w, Shapes.Built built, List<Block> blocks, int x0, int y0, int z0, String mode) {
        List<Structure> made = new ArrayList<>();
        if (p != null) {
            AssembleRequestEvent req = new AssembleRequestEvent(p, blocks);
            Bukkit.getPluginManager().callEvent(req);
            if (req.isCancelled()) {
                return made;
            }
        }
        if (commands.e().yard != null) {
            List<Block> pools = BlockRules.pools(blocks);
            if (!pools.isEmpty()) {
                blocks = new ArrayList<>(blocks);
                for (Block b : pools) {
                    built.set(b.getX() - x0, b.getY() - y0, b.getZ() - z0, ((CraftBlockData) b.getBlockData()).getState());
                    blocks.add(b);
                }
            }
        }
        if (built.cells.size() > 8192) {
            commands.tell(p, Lang.t("engine.commands.trop_blocs", built.cells.size()));
            return made;
        }
        built.kind = switch (mode) {
            case "kinematic", "cinematique" -> Structure.KINEMATIC;
            case "fixed", "fixe" -> Structure.FIXED;
            default -> Structure.DYNAMIC;
        };
        built.flags = built.kind == Structure.DYNAMIC ? Structure.F_BUOYANCY : 0;
        boolean flying = mode.equals("volant") || mode.equals("flying");
        if (flying) {
            built.flags = 0;
            built.gravity = 0f;
            built.linearDamping = 0.6f;
            built.angularDamping = 1.5f;
        }
        if (mode.equals("roue") || mode.equals("wheel")) {
            built.flags |= Structure.F_ROUND;
        }
        {
            List<int[]> cells = new ArrayList<>(blocks.size());
            for (Block bl : blocks) {
                cells.add(new int[] {bl.getX(), bl.getY(), bl.getZ()});
            }
            if (p != null) commands.e().render.clearPreview(p);
            commands.e().render.flash(w, cells, 0x55FFFF);
        }
        boolean souple0 = mode.equals("souple") || mode.equals("soft") || mode.equals("flex") || mode.equals("pont");
        Map<Long, org.bukkit.block.BlockState> snaps = commands.e().yard != null && !Flex.needed(built, souple0) ? Yard.snapshot(blocks) : null;
        if (snaps != null) {
            BlockRules.emptyContainers(blocks);
        }
        if (commands.plugin.glue != null) {
            for (Block b : blocks) {
                if (((CraftBlockData) b.getBlockData()).getState().getBlock() instanceof Fallable && commands.plugin.glue.regionAt(b) != null) {
                    built.orients.put(Structure.key(b.getX() - x0, b.getY() - y0, b.getZ() - z0), (byte) Structure.ANCHOR);
                }
            }
        }
        ServerLevel lvl = ((CraftWorld) w).getHandle();
        List<BlockPos> veiled = new ArrayList<>(blocks.size());
        List<BlockPos> vacated = new ArrayList<>(blocks.size());
        for (int i = blocks.size() - 1; i >= 0; i--) {
            Block b = blocks.get(i);
            BlockPos bp = new BlockPos(b.getX(), b.getY(), b.getZ());
            vacated.add(bp);
            if (lvl.getBlockEntity(bp) != null) {
                b.setType(Material.AIR, false);
            } else {
                lvl.setBlock(bp, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE | net.minecraft.world.level.block.Block.UPDATE_SUPPRESS_DROPS);
                veiled.add(bp);
            }
            commands.e().markDirty(w, b.getX(), b.getY(), b.getZ());
        }
        commands.e().cuts.add(w, vacated, false);
        if (!veiled.isEmpty()) {
            Bukkit.getScheduler().runTaskLater(commands.plugin, () -> {
                LongOpenHashSet drawn = new LongOpenHashSet();
                SimWorld sw = commands.e().worlds.get(w);
                if (sw != null) {
                    for (Structure s : sw.bodies.values()) {
                        if (s.solid) {
                            drawn.addAll(LongArrayList.wrap(s.solidPos));
                        }
                    }
                }
                for (BlockPos bp : veiled) {
                    if (!drawn.contains(bp.asLong())) {
                        lvl.getChunkSource().blockChanged(bp);
                    }
                }
            }, commands.REVEAL_TICKS);
        }
        Engine e = commands.e();
        boolean whole = commands.plugin.glue != null && commands.plugin.glue.anyGlued(blocks);
        if (whole) {
            commands.plugin.glue.drop(blocks);
        }
        boolean souple = mode.equals("souple") || mode.equals("soft") || mode.equals("flex") || mode.equals("pont");
        if (Flex.needed(built, souple)) {
            Flex.Result fr = Flex.build(e, w, built, x0, y0, z0, souple);
            StringBuilder what = new StringBuilder();
            if (fr.chains() > 0) what.append(fr.chains()).append(Lang.raw("engine.commands.maillon_chaine"));
            if (fr.springs() > 0) what.append(Lang.f("engine.commands.count_springs", fr.springs()));
            if (fr.dampers() > 0) what.append(Lang.f("engine.commands.count_dampers", fr.dampers()));
            if (fr.slices() > 0) what.append(fr.slices()).append(Lang.raw("engine.commands.troncon_souples"));
            commands.tell(p, Lang.t("engine.commands.assemblage_articule_piece_liaison", fr.parts().size(), what, fr.joints(), (fr.anchors() > 0 ? Lang.t("engine.commands.accroche_decor", fr.anchors()) : "")));
            for (Structure s : fr.parts()) {
                if (s.vehicle != null || s.seatCount() > 0) {
                    commands.tell(p, Lang.t("engine.commands.siege_clic_droit_dessus_pour", s.id, (s.vehicle != null ? Lang.t("engine.commands.moteur", s.vehicle.props.length) : ""), s.seatCount()));
                }
            }
            return made;
        }
        List<Shapes.Built> parts = whole ? List.of(built) : Shapes.split(built);
        int total = 0;
        StringBuilder ids = new StringBuilder();
        for (Shapes.Built part : parts) {
            Structure s = new Structure(e.newId(), e.world(w), built.name, built.kind, built.flags, part.voxels(), part.states());
            s.gravityScale = built.gravity;
            s.linearDamping = built.linearDamping;
            s.angularDamping = built.angularDamping;
            e.add(s, x0, y0, z0, new Quaternionf());
            if (snaps != null && BlockRules.wants(s)) {
                e.yard.adopt(s, snaps, x0, y0, z0);
            }
            for (Registry.Assembly h : commands.e().registry.assembly) {
                String note = h.assembled(s, w, x0, y0, z0);
                if (note != null) {
                    commands.tell(p, note);
                }
            }
            total += s.n;
            if (s.vehicle != null || s.seatCount() > 0) {
                commands.tell(p, Lang.t("engine.commands.siege_clic_droit_dessus_pour", s.id, (s.vehicle != null ? Lang.t("engine.commands.moteur_gouvernail_aile", s.vehicle.props.length, s.vehicle.rudders.length, s.vehicle.wings.length) : ""), s.seatCount()));
            }
            ids.append(ids.length() == 0 ? "#" : ", #").append(s.id);
            made.add(s);
            Bukkit.getPluginManager().callEvent(new StructureAssembledEvent(Handle.of(s), p));
        }
        commands.tell(p, Lang.t("engine.commands.structure_assemblee_blocs", parts.size(), total, ids));
        return made;
    }

    public int disassemble(Player p, Structure s, boolean force) {
        if (!s.hasInfo) return -1;
        Quaternionf q = s.quat();
        Vector3f e = q.getEulerAnglesYXZ(new Vector3f());
        double yaw = Math.toDegrees(e.y);
        int quarter = (int) Math.round(yaw / 90.0);
        double off = Math.abs(yaw - quarter * 90.0);
        double tilt = Math.max(Math.abs(Math.toDegrees(e.x)), Math.abs(Math.toDegrees(e.z)));
        if (!force && (off > 12 || tilt > 12)) {
            commands.tell(p, Lang.t("engine.commands.structure_trop_inclinee_disassemble_force", String.format("%.0f° / %.0f°", off, tilt), s.id));
            return -1;
        }
        Quaternionf snap = new Quaternionf().rotateY((float) Math.toRadians(quarter * 90.0));
        Rotation rot = switch (Math.floorMod(-quarter, 4)) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
        World w = s.world.world;
        double[] c = new double[3];
        int placed = 0;
        List<int[]> cells = new ArrayList<>();
        for (int i = 0; i < s.n; i++) {
            Structure.localToWorld(s.vx[i] + 0.5f - s.comX, s.vy[i] + 0.5f - s.comY, s.vz[i] + 0.5f - s.comZ, s.px, s.py, s.pz, snap.x, snap.y, snap.z, snap.w, c);
            Block bl = w.getBlockAt((int) Math.floor(c[0]), (int) Math.floor(c[1]), (int) Math.floor(c[2]));
            if (!bl.getType().isAir() && bl.getType() != Material.WATER) continue;
            BlockState st = s.states[i].rotate(rot);
            for (Registry.Assembly h : commands.e().registry.assembly) {
                h.disassembled(s, i, bl, Math.floorMod(-quarter, 4));
            }
            if (commands.e().yard == null || !commands.e().yard.restore(s, i, bl, st)) {
                bl.setBlockData(CraftBlockData.createData(st), false);
            }
            commands.e().markDirty(w, bl.getX(), bl.getY(), bl.getZ());
            cells.add(new int[] {bl.getX(), bl.getY(), bl.getZ()});
            placed++;
        }
        commands.e().remove(s);
        commands.e().render.flash(w, cells, 0x55FF55);
        commands.tell(p, Lang.t("engine.commands.structure_posee_vrais_blocs", s.id, placed, s.n));
        return placed;
    }

}
