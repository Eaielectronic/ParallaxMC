package com.parallaxmc.create;

import com.parallaxmc.create.Kinetics;
import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.nms.Frame;
import com.parallaxmc.engine.nms.Meta;
import com.parallaxmc.engine.nms.Net;
import com.parallaxmc.render.Editor;
import com.parallaxmc.render.Scene;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Ponder implements Listener {
    public static final float S = 0.5f;
    public static final double DISTANCE = 3.4;
    public static final double VIEW_ANGLE = 0.7;
    public static final int PUT = 0;
    public static final int BLOCK = 1;
    public static final int RPM = 2;
    public static final int MARK = 3;
    public static final int GONE = 4;
    public static final int FX = 5;
    public static final int SAILS = 6;
    public static final int FX_WIND = 0;
    public static final int FX_SUCK = 1;
    public static final int FX_SMOKE = 2;
    public static final int FX_WATER = 3;
    public static final int FX_BREAK = 4;
    public static final int FX_STEAM = 5;
    public static final int W = 0;
    public static final int E = 1;
    public static final int U = 3;
    public static final int N = 4;
    public static final int SO = 5;
    public static final int GOLD = 0xFFAA00;
    public static final int RED = 0xFF5555;
    public static final int CYAN = 0x55FFFF;
    public static final Material WATER = Material.LIGHT_BLUE_STAINED_GLASS;

    public record Op(int type, String tag, Kinetics.Part part, Material mat, int x, int y, int z, int face, float value) {
    }

    public static final class Step {
        public final int ticks;
        public final String text;
        public final List<Op> ops = new ArrayList<>();

        public Step(int ticks, String text) {
            this.ticks = ticks;
            this.text = text;
        }

        public Step put(String tag, Kinetics.Part p, int x, int y, int z, int face) {
            ops.add(new Op(PUT, tag, p, null, x, y, z, face, 0));
            return this;
        }

        public Step block(String tag, Material m, int x, int y, int z) {
            ops.add(new Op(BLOCK, tag, null, m, x, y, z, 0, 0));
            return this;
        }

        public Step sails(String tag, int x, int y, int z, int face) {
            ops.add(new Op(SAILS, tag, null, null, x, y, z, face, 0));
            return this;
        }

        public Step rpm(float v, String... tags) {
            for (String t : tags) {
                ops.add(new Op(RPM, t, null, null, 0, 0, 0, 0, v));
            }
            return this;
        }

        public Step mark(int x, int y, int z, int glow) {
            ops.add(new Op(MARK, null, null, null, x, y, z, glow, 0));
            return this;
        }

        public Step gone(String... tags) {
            for (String t : tags) {
                ops.add(new Op(GONE, t, null, null, 0, 0, 0, 0, 0));
            }
            return this;
        }

        public Step fx(String tag, int kind, int x, int y, int z, int face) {
            ops.add(new Op(FX, tag, null, null, x, y, z, face, kind));
            return this;
        }
    }

    public static final class Scene {
        public final String key;
        public final String title;
        public final List<Step> steps = new ArrayList<>();

        public Scene(String key, String title) {
            this.key = key;
            this.title = title;
        }

        public Step step(int ticks, String text) {
            Step s = new Step(ticks, text);
            steps.add(s);
            return s;
        }
    }

    public static final class Piece {
        public List<Kinetics.Elem> elems;
        public int x;
        public int y;
        public int z;
        public int[] ids;
        public float rpm;
        public double angle;
        public int age;
    }

    public static final class Session {
        public Scene scene;
        public World world;
        public double ox;
        public double oy;
        public double oz;
        public Quaternionf yaw;
        public int step = -1;
        public int t;
        public int age;
        public final Map<String, Piece> pieces = new LinkedHashMap<>();
        public final Map<String, Op> fx = new LinkedHashMap<>();
        public int[] marks = new int[0];
        public int[] floor = new int[0];
        public int caption;
    }

    public static final Map<String, Scene> SCENES = new LinkedHashMap<>();

    static {
        Scene s = scene("transmission", "Transmission");
        s.step(80, Lang.t("create.ponder.moteur_produit_rotation_clic_droit")).put("m", Kinetics.Part.MOTOR, -2, 0, 0, E).rpm(32, "m").mark(-2, 0, 0, GOLD);
        s.step(70, Lang.t("create.ponder.les_arbres_transmettent_rotation_ligne")).put("a", Kinetics.Part.SHAFT, -1, 0, 0, E).rpm(32, "a").mark(-1, 0, 0, GOLD);
        s.step(90, Lang.t("create.ponder.deux_roues_dentees_voisines_engrenent")).put("c1", Kinetics.Part.COG, 0, 0, 0, E).put("c2", Kinetics.Part.COG, 0, 1, 0, E).rpm(32, "c1").rpm(-32, "c2").mark(0, 1, 0, GOLD);
        s.step(90, Lang.t("create.ponder.une_grande_roue_dentee_diagonale")).put("L", Kinetics.Part.LARGE_COG, 0, 2, -1, E).rpm(16, "L").mark(0, 2, -1, GOLD);
        s.step(90, Lang.t("create.ponder.bout_chaine_une_machine_consomme")).put("b", Kinetics.Part.SHAFT, 1, 0, 0, E).put("f", Kinetics.Part.FAN, 2, 0, 0, E).rpm(32, "b", "f").fx("w", FX_WIND, 2, 0, 0, E).mark(2, 0, 0, GOLD);
        s.step(110, Lang.t("create.ponder.avec_les_lunettes_ingenieur_sur")).mark(-2, 0, 0, CYAN).mark(0, 0, 0, CYAN).mark(2, 0, 0, CYAN);

        s = scene("boite", Lang.t("create.ponder.boite_engrenages"));
        s.step(70, Lang.t("create.ponder.moteur_entraine_arbre_jusqu_boite")).put("m", Kinetics.Part.MOTOR, -2, 0, 0, E).put("a", Kinetics.Part.SHAFT, -1, 0, 0, E).rpm(32, "m", "a");
        s.step(80, Lang.t("create.ponder.boite_engrenages_renvoie_rotation")).put("g", Kinetics.Part.GEARBOX, 0, 0, 0, E).mark(0, 0, 0, GOLD);
        s.step(100, Lang.t("create.ponder.vers_haut_sur_les_cotes")).put("u", Kinetics.Part.SHAFT, 0, 1, 0, U).put("c", Kinetics.Part.COG, 0, 2, 0, U).put("v", Kinetics.Part.SHAFT, 0, 0, 1, SO).rpm(32, "u", "c").rpm(-32, "v").mark(0, 1, 0, CYAN).mark(0, 0, 1, CYAN);

        s = scene("moteur", Lang.raw("create.ponder.motor_title"));
        s.step(80, Lang.t("create.ponder.moteur_tourne_seul_sans_carburant")).put("m", Kinetics.Part.MOTOR, -1, 0, 0, E).put("a", Kinetics.Part.SHAFT, 0, 0, 0, E).put("c", Kinetics.Part.COG, 1, 0, 0, E).rpm(32, "m", "a", "c").mark(-1, 0, 0, GOLD);
        s.step(80, Lang.t("create.ponder.cle_molette_clic_droit_min")).rpm(64, "m", "a", "c").mark(-1, 0, 0, GOLD);
        s.step(80, Lang.t("create.ponder.clic_droit_main_vide_sens")).rpm(-64, "m", "a", "c").mark(-1, 0, 0, GOLD);
        s.step(100, Lang.t("create.ponder.capacite_les_machines_demandent_plus"));

        s = scene("manivelle", "Manivelle");
        s.step(80, Lang.t("create.ponder.manivelle_entraine_qui_est_relie")).put("c", Kinetics.Part.COG, 0, 0, 0, U).put("d", Kinetics.Part.COG, 1, 0, 0, U).put("k", Kinetics.Part.CRANK, 0, 1, 0, U).mark(0, 1, 0, GOLD);
        s.step(90, Lang.t("create.ponder.clic_droit_pour_tourner_rotation")).rpm(32, "k", "c").rpm(-32, "d");
        s.step(90, Lang.t("create.ponder.lachez_tout_arrete_capacite_faible")).rpm(0, "k", "c", "d");

        s = scene("roue", Lang.t("create.ponder.roue_eau"));
        s.step(80, Lang.t("create.ponder.roue_eau_place_dans_courant")).put("w", Kinetics.Part.WATER_WHEEL, 0, 1, 0, SO).mark(0, 1, 0, GOLD);
        s.step(90, Lang.t("create.ponder.eau_qui_tombe_coule_sur")).block("e1", WATER, -2, 3, 0).block("e2", WATER, -1, 3, 0).fx("f", FX_WATER, -1, 3, 0, 0).rpm(16, "w");
        s.step(100, Lang.t("create.ponder.arbre_recupere_rotation_plus_courant")).put("a", Kinetics.Part.SHAFT, 0, 1, 1, SO).put("c", Kinetics.Part.COG, 0, 1, 2, SO).rpm(16, "a", "c").mark(0, 1, 1, CYAN);

        s = scene("vapeur", Lang.t("create.ponder.moteur_vapeur"));
        s.step(80, Lang.t("create.ponder.chaudiere_est_bloc_cuivre_cire")).put("b1", Kinetics.Part.BOILER, 0, 1, 0, 0).mark(0, 1, 0, GOLD);
        s.step(90, Lang.t("create.ponder.chaleur_feu_camp_feu_des")).block("f", Material.CAMPFIRE, 0, 0, 0).fx("s", FX_SMOKE, 0, 0, 0, 0).mark(0, 0, 0, GOLD);
        s.step(80, Lang.t("create.ponder.ajoutez_eau_contre_chaudiere")).block("e", WATER, -1, 1, 0).mark(-1, 1, 0, CYAN);
        s.step(100, Lang.t("create.ponder.moteur_vapeur_colle_chaudiere_tourne")).put("E", Kinetics.Part.ENGINE, 1, 1, 0, E).put("a", Kinetics.Part.SHAFT, 2, 1, 0, E).rpm(16, "E", "a").fx("v", FX_STEAM, 1, 1, 0, 0).mark(1, 1, 0, GOLD);
        s.step(110, Lang.t("create.ponder.empilez_jusqu_chaudieres_plus_chaleur")).put("b2", Kinetics.Part.BOILER, 0, 2, 0, 0).rpm(32, "E", "a").mark(0, 2, 0, GOLD);

        s = scene("roulement", Lang.t("create.ponder.roulement_mecanique"));
        s.step(80, Lang.t("create.ponder.roulement_mecanique_fait_tourner_qui")).block("p1", Material.POLISHED_ANDESITE, 0, 0, -2).block("p2", Material.POLISHED_ANDESITE, 0, 1, -2).put("m", Kinetics.Part.MOTOR, 0, 2, -2, SO).put("b", Kinetics.Part.BEARING, 0, 2, -1, SO).rpm(16, "m").mark(0, 2, -1, GOLD);
        s.step(80, Lang.t("create.ponder.construisez_devant_lui_ici_des")).sails("v", 0, 2, 0, SO);
        s.step(90, Lang.t("create.ponder.cle_molette_sur_roulement_construction")).rpm(16, "b", "v");
        s.step(110, Lang.t("create.ponder.sans_moteur_avec_moins_blocs")).gone("m").rpm(8, "b", "v").fx("w", FX_WIND, -2, 4, 0, E);

        s = scene("ventilateur", "Ventilateur");
        s.step(80, Lang.t("create.ponder.ventilateur_souffle_dans_direction_regarde")).put("m", Kinetics.Part.MOTOR, -2, 0, 0, E).put("a", Kinetics.Part.SHAFT, -1, 0, 0, E).put("f", Kinetics.Part.FAN, 0, 0, 0, E).rpm(32, "m", "a", "f").fx("w", FX_WIND, 0, 0, 0, E).mark(0, 0, 0, GOLD);
        s.step(80, Lang.t("create.ponder.pousse_joueurs_objets_meme_les")).mark(1, 0, 0, CYAN).mark(2, 0, 0, CYAN);
        s.step(90, Lang.t("create.ponder.moteur_inverse_aspire")).rpm(-32, "m", "a", "f").gone("w").fx("w", FX_SUCK, 0, 0, 0, E);

        s = scene("poseur", Lang.t("create.ponder.poseur_blocs"));
        s.step(80, Lang.t("create.ponder.poseur_blocs_pose_devant_lui")).put("m", Kinetics.Part.MOTOR, -1, 0, 0, E).put("d", Kinetics.Part.DEPLOYER, 0, 0, 0, E).rpm(32, "m", "d").mark(0, 0, 0, GOLD);
        s.step(80, Lang.t("create.ponder.clic_droit_avec_bloc_pour"));
        s.step(90, Lang.t("create.ponder.chaque_cycle_pose_bloc_place")).block("s", Material.STONE, 1, 0, 0).mark(1, 0, 0, CYAN);

        s = scene("perceuse", "Perceuse");
        s.step(70, Lang.t("create.ponder.perceuse_casse_bloc_devant_elle")).put("m", Kinetics.Part.MOTOR, -1, 0, 0, E).put("d", Kinetics.Part.DRILL, 0, 0, 0, E).block("c", Material.COBBLESTONE, 1, 0, 0).rpm(32, "m", "d").mark(0, 0, 0, GOLD);
        s.step(50, Lang.t("create.ponder.plus_elle_tourne_vite_plus")).fx("x", FX_BREAK, 1, 0, 0, 0).mark(1, 0, 0, RED);
        s.step(90, Lang.t("create.ponder.bloc_tombe_objet_elle_ignore")).gone("c", "x");

        s = scene("contrainte", "Contrainte");
        s.step(90, Lang.t("create.ponder.chaque_source_une_capacite_manivelle")).put("k", Kinetics.Part.CRANK, -2, 0, 0, E).put("a", Kinetics.Part.SHAFT, -1, 0, 0, E).put("d", Kinetics.Part.DRILL, 0, 0, 0, E).rpm(32, "k", "a", "d").mark(-2, 0, 0, GOLD);
        s.step(90, Lang.t("create.ponder.chaque_machine_impact_perceuse_min")).mark(0, 0, 0, GOLD);
        s.step(100, Lang.t("create.ponder.min_surcharge_tout_reseau_arrete")).rpm(0, "k", "a", "d").mark(-2, 0, 0, RED).mark(-1, 0, 0, RED).mark(0, 0, 0, RED);
        s.step(100, Lang.t("create.ponder.ajoutez_des_sources_ralentissez_les"));
    }

    private static Scene scene(String key, String title) {
        Scene s = new Scene(key, title);
        SCENES.put(key, s);
        return s;
    }

    public static String topic(Kinetics.Part p) {
        return switch (p) {
            case SHAFT, COG, LARGE_COG -> "transmission";
            case GEARBOX -> "boite";
            case MOTOR -> "moteur";
            case CRANK -> "manivelle";
            case WATER_WHEEL -> "roue";
            case ENGINE, BOILER -> "vapeur";
            case BEARING -> "roulement";
            case FAN -> "ventilateur";
            case DEPLOYER -> "poseur";
            case DRILL -> "perceuse";
        };
    }

    private final Host plugin;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public Ponder(Host plugin) {
        this.plugin = plugin;
    }

    private static BlockState state(Material m) {
        return ((CraftBlockData) m.createBlockData()).getState();
    }

    public String topicFor(ItemStack it) {
        if (CreateModule.current == null || it == null) {
            return null;
        }
        Kinetics.Part p = CreateModule.current.kinetics.partOf(it);
        if (p != null) {
            return topic(p);
        }
        if (Kinetics.isWrench(it)) {
            return "transmission";
        }
        return null;
    }

    public boolean open(Player p, String key) {
        Scene sc = SCENES.get(key);
        if (sc == null) {
            return false;
        }
        close(p);
        Session s = new Session();
        s.scene = sc;
        s.world = p.getWorld();
        float yawDeg = Math.round(p.getLocation().getYaw() / 90f) * 90f;
        double rad = Math.toRadians(yawDeg);
        s.ox = p.getLocation().getX() - Math.sin(rad) * DISTANCE;
        s.oy = p.getLocation().getY() + 0.3;
        s.oz = p.getLocation().getZ() + Math.cos(rad) * DISTANCE;
        s.yaw = new Quaternionf().rotationY((float) (Math.PI - rad + VIEW_ANGLE));
        sessions.put(p.getUniqueId(), s);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 1.6f);
        return true;
    }

    public void close(Player p) {
        Session s = sessions.remove(p.getUniqueId());
        if (s == null) {
            return;
        }
        List<Integer> ids = new ArrayList<>();
        for (Piece pc : s.pieces.values()) {
            for (int id : pc.ids) {
                ids.add(id);
            }
        }
        for (int id : s.marks) {
            ids.add(id);
        }
        for (int id : s.floor) {
            ids.add(id);
        }
        if (s.caption != 0) {
            ids.add(s.caption);
        }
        if (!ids.isEmpty() && p.isOnline()) {
            Net.send(Net.handle(p), List.of(Net.remove(ids.stream().mapToInt(Integer::intValue).toArray())));
        }
    }

    public boolean active(Player p) {
        return sessions.containsKey(p.getUniqueId());
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent ev) {
        Player p = ev.getPlayer();
        if (!p.isSneaking()) {
            return;
        }
        String t = topicFor(p.getInventory().getItemInMainHand());
        if (t == null) {
            return;
        }
        ev.setCancelled(true);
        open(p, t);
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent ev) {
        if (!ev.isSneaking()) {
            return;
        }
        Session s = sessions.get(ev.getPlayer().getUniqueId());
        if (s == null || s.step < 0) {
            return;
        }
        if (s.step >= s.scene.steps.size() - 1) {
            close(ev.getPlayer());
            return;
        }
        s.t = Integer.MAX_VALUE / 2;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent ev) {
        sessions.remove(ev.getPlayer().getUniqueId());
    }

    public void tick(int tick) {
        if (sessions.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, Session>> it = sessions.entrySet().iterator();
        List<Player> ended = new ArrayList<>();
        while (it.hasNext()) {
            Map.Entry<UUID, Session> en = it.next();
            Player p = Bukkit.getPlayer(en.getKey());
            Session s = en.getValue();
            if (p == null) {
                it.remove();
                continue;
            }
            double dx = p.getLocation().getX() - s.ox, dz = p.getLocation().getZ() - s.oz;
            if (p.getWorld() != s.world || dx * dx + dz * dz > 14 * 14) {
                ended.add(p);
                continue;
            }
            Frame out = new Frame();
            if (s.step < 0) {
                floor(s, out);
                enter(p, s, 0, out);
            } else {
                s.t++;
                Step cur = s.scene.steps.get(s.step);
                boolean last = s.step == s.scene.steps.size() - 1;
                if (!last && s.t >= cur.ticks) {
                    enter(p, s, s.step + 1, out);
                } else if (last && s.t >= cur.ticks + 100) {
                    ended.add(p);
                    if (!out.isEmpty()) {
                        Net.send(Net.handle(p), out);
                    }
                    continue;
                }
            }
            s.age++;
            animate(s, out);
            if (s.age % 3 == 0) {
                effects(p, s);
            }
            if (!out.isEmpty()) {
                Net.send(Net.handle(p), out);
            }
        }
        for (Player p : ended) {
            close(p);
            p.sendActionBar(Component.text(Lang.t("create.ponder.schema_termine_schema_pour_revoir"), NamedTextColor.GRAY));
        }
    }

    private Vector3f local(Session s, Vector3f v) {
        return s.yaw.transform(new Vector3f(v).sub(0.5f, 0f, 0.5f).mul(S));
    }

    private double[] world(Session s, double x, double y, double z) {
        Vector3f v = local(s, new Vector3f((float) x, (float) y, (float) z));
        return new double[] {s.ox + v.x, s.oy + v.y, s.oz + v.z};
    }

    private void box(Session s, Frame out, int id, BlockState st, Vector3f corner, Quaternionf rot, Vector3f size, int glow) {
        out.add(Net.spawn(id, EntityTypes.BLOCK_DISPLAY, s.ox, s.oy, s.oz));
        Meta v = new Meta();
        v.put(Net.BLOCK, st);
        v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
        v.put(Net.VIEW_RANGE, 1f);
        v.put(Net.TRANSLATION, local(s, corner));
        v.put(Net.LEFT_ROT, new Quaternionf(s.yaw).mul(rot));
        v.put(Net.SCALE, new Vector3f(size).mul(S));
        if (glow != 0) {
            v.put(Net.FLAGS, (byte) 0x40);
            v.put(Net.GLOW, glow);
        }
        out.add(Net.data(id, v));
    }

    private int newId(Session s) {
        return Bukkit.getUnsafe().nextEntityId(s.world);
    }

    private void floor(Session s, Frame out) {
        BlockState a = state(Material.WHITE_CONCRETE);
        BlockState b = state(Material.LIGHT_GRAY_CONCRETE);
        BlockState rim = state(Material.GRAY_CONCRETE);
        List<Integer> ids = new ArrayList<>();
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                int id = newId(s);
                ids.add(id);
                box(s, out, id, ((x + z) & 1) == 0 ? a : b, new Vector3f(x, -0.12f, z), new Quaternionf(), new Vector3f(1f, 0.12f, 1f), 0);
            }
        }
        int id = newId(s);
        ids.add(id);
        box(s, out, id, rim, new Vector3f(-2.08f, -0.2f, -2.08f), new Quaternionf(), new Vector3f(5.16f, 0.1f, 5.16f), 0);
        s.floor = ids.stream().mapToInt(Integer::intValue).toArray();
        s.caption = newId(s);
        double[] c = world(s, 0.5, 5.2, 0.5);
        out.add(Net.spawn(s.caption, EntityTypes.TEXT_DISPLAY, c[0], c[1], c[2]));
        Meta v = new Meta();
        v.put(Net.BILLBOARD, (byte) 3);
        v.put(Net.TEXT_BG, 0xD0141420);
        v.put(Net.LINE_WIDTH, 230);
        v.put(Net.BRIGHTNESS, Editor.FULL_LIGHT);
        v.put(Net.SCALE, new Vector3f(0.6f));
        out.add(Net.data(s.caption, v));
    }

    private void enter(Player p, Session s, int index, Frame out) {
        s.step = index;
        s.t = 0;
        if (s.marks.length > 0) {
            out.add(Net.remove(s.marks));
        }
        List<Integer> marks = new ArrayList<>();
        Step st = s.scene.steps.get(index);
        boolean placed = false;
        for (Op op : st.ops) {
            switch (op.type()) {
                case PUT, BLOCK, SAILS -> {
                    Piece old = s.pieces.remove(op.tag());
                    if (old != null) {
                        out.add(Net.remove(old.ids));
                    }
                    Piece pc = new Piece();
                    pc.x = op.x();
                    pc.y = op.y();
                    pc.z = op.z();
                    pc.elems = op.type() == PUT ? KineticModels.elemsFor(op.part(), op.face()) : op.type() == SAILS ? sails(op.face()) : List.of(new Kinetics.Elem(op.mat(), new Vector3f(), new Vector3f(1), new Quaternionf(), false, new Vector3f(0, 1, 0), 1f));
                    pc.ids = new int[pc.elems.size()];
                    for (int i = 0; i < pc.ids.length; i++) {
                        pc.ids[i] = newId(s);
                    }
                    s.pieces.put(op.tag(), pc);
                    show(s, pc, out, true, 1.4f, 0);
                    placed = true;
                }
                case RPM -> {
                    Piece pc = s.pieces.get(op.tag());
                    if (pc != null) {
                        pc.rpm = op.value();
                    }
                }
                case MARK -> {
                    int id = newId(s);
                    marks.add(id);
                    box(s, out, id, state(Material.WHITE_STAINED_GLASS), new Vector3f(op.x() - 0.04f, op.y() - 0.04f, op.z() - 0.04f), new Quaternionf(), new Vector3f(1.08f), op.face());
                }
                case GONE -> {
                    Piece pc = s.pieces.remove(op.tag());
                    if (pc != null) {
                        out.add(Net.remove(pc.ids));
                    }
                    s.fx.remove(op.tag());
                }
                case FX -> s.fx.put(op.tag(), op);
                default -> {
                }
            }
        }
        s.marks = marks.stream().mapToInt(Integer::intValue).toArray();
        out.add(Net.data(s.caption, new Meta().put(Net.TEXT, Net.text(caption(s)))));
        p.playSound(p.getLocation(), placed ? Sound.BLOCK_WOOD_PLACE : Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, placed ? 1.2f : 1.8f);
    }

    private static String caption(Session s) {
        StringBuilder sb = new StringBuilder();
        sb.append("§6§l⚙ ").append(s.scene.title).append("\n\n§f").append(s.scene.steps.get(s.step).text).append("\n\n");
        for (int i = 0; i < s.scene.steps.size(); i++) {
            sb.append(i < s.step ? "§6" : i == s.step ? "§e" : "§8").append(i == s.step ? "◆ " : "◇ ");
        }
        sb.append(Lang.raw("create.ponder.shift_etape_suivante"));
        return sb.toString();
    }

    private static List<Kinetics.Elem> sails(int face) {
        Vector3f ax = Kinetics.axisUnit(face / 2);
        Vector3f u = face / 2 == 0 ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
        Vector3f v = face / 2 == 2 ? new Vector3f(0, 1, 0) : new Vector3f(0, 0, 1);
        List<Kinetics.Elem> out = new ArrayList<>();
        out.add(new Kinetics.Elem(Material.STRIPPED_SPRUCE_LOG, new Vector3f(), new Vector3f(0.5f, 0.5f, 0.5f), new Quaternionf(), true, ax, 1f));
        Quaternionf base = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), ax);
        for (int k = 0; k < 4; k++) {
            float ca = (float) Math.cos(k * Math.PI / 2), sa = (float) Math.sin(k * Math.PI / 2);
            Vector3f d = new Vector3f(u).mul(ca).add(new Vector3f(v).mul(sa));
            Vector3f n = new Vector3f(u).mul(-sa).add(new Vector3f(v).mul(ca));
            Vector3f bar = base.transformInverse(new Vector3f(d)).absolute().mul(2.2f).add(base.transformInverse(new Vector3f(n)).absolute().mul(0.22f)).add(0, 0.22f, 0);
            out.add(new Kinetics.Elem(Material.STRIPPED_SPRUCE_LOG, new Vector3f(d).mul(1.6f), bar, new Quaternionf(base), true, ax, 1f));
            Vector3f cloth = base.transformInverse(new Vector3f(d)).absolute().mul(2.0f).add(base.transformInverse(new Vector3f(n)).absolute().mul(0.9f)).add(0, 0.08f, 0);
            out.add(new Kinetics.Elem(Material.WHITE_WOOL, new Vector3f(d).mul(1.65f).add(new Vector3f(n).mul(0.55f)).add(new Vector3f(ax).mul(-0.05f)), cloth, new Quaternionf(base), true, ax, 1f));
        }
        return out;
    }

    private void show(Session s, Piece pc, Frame out, boolean spawn, float lift, int interp) {
        for (int i = 0; i < pc.elems.size(); i++) {
            Kinetics.Elem el = pc.elems.get(i);
            if (!spawn && !el.spin() && lift == 0 && interp <= 2) {
                continue;
            }
            Quaternionf spin = el.spin() ? new Quaternionf().fromAxisAngleRad(el.axis(), (float) pc.angle) : new Quaternionf();
            Quaternionf r = new Quaternionf(spin).mul(el.rot());
            Vector3f c = spin.transform(new Vector3f(el.center()));
            Vector3f corner = new Vector3f(pc.x + 0.5f, pc.y + 0.5f + lift, pc.z + 0.5f).add(c).add(r.transform(new Vector3f(el.size()).mul(-0.5f)));
            if (spawn) {
                box(s, out, pc.ids[i], state(el.mat()), corner, r, el.size(), 0);
                continue;
            }
            Meta v = new Meta();
            v.put(Net.INTERP_START, 0);
            v.put(Net.INTERP_DURATION, interp);
            v.put(Net.TRANSLATION, local(s, corner));
            v.put(Net.LEFT_ROT, new Quaternionf(s.yaw).mul(r));
            out.add(Net.data(pc.ids[i], v));
        }
    }

    private void animate(Session s, Frame out) {
        for (Piece pc : s.pieces.values()) {
            pc.age++;
            if (pc.age == 2) {
                show(s, pc, out, false, 0f, 6);
                continue;
            }
            if (pc.age < 9 || pc.rpm == 0 || pc.age % 2 != 0) {
                continue;
            }
            pc.angle = (pc.angle + pc.rpm * Math.PI * 2 / 60.0 * 0.1) % (Math.PI * 2);
            show(s, pc, out, false, 0f, 2);
        }
    }

    private void effects(Player p, Session s) {
        for (Op op : s.fx.values()) {
            double cx = op.x() + 0.5, cy = op.y() + 0.5, cz = op.z() + 0.5;
            Vector3f d = s.yaw.transform(new Vector3f(Kinetics.dirOf(op.face())));
            switch ((int) op.value()) {
                case FX_WIND -> {
                    double[] a = world(s, cx + Kinetics.dirOf(op.face()).x * 0.6, cy + (Math.random() - 0.5) * 0.7, cz + (Math.random() - 0.5) * 0.7);
                    p.spawnParticle(Particle.CLOUD, a[0], a[1], a[2], 0, d.x, d.y, d.z, 0.12);
                }
                case FX_SUCK -> {
                    Vector3f f = Kinetics.dirOf(op.face());
                    double[] a = world(s, cx + f.x * 2.6, cy + (Math.random() - 0.5) * 0.7, cz + (Math.random() - 0.5) * 0.7);
                    p.spawnParticle(Particle.CLOUD, a[0], a[1], a[2], 0, -d.x, -d.y, -d.z, 0.1);
                }
                case FX_SMOKE -> {
                    double[] a = world(s, cx, op.y() + 0.6, cz);
                    p.spawnParticle(Particle.SMOKE, a[0], a[1], a[2], 2, 0.05, 0.02, 0.05, 0.01);
                    p.spawnParticle(Particle.FLAME, a[0], a[1] - 0.1, a[2], 1, 0.05, 0.02, 0.05, 0.0);
                }
                case FX_WATER -> {
                    double[] a = world(s, cx + 0.3, op.y(), cz);
                    p.spawnParticle(Particle.FALLING_WATER, a[0], a[1], a[2], 4, 0.12, 0.02, 0.12, 0);
                    p.spawnParticle(Particle.SPLASH, a[0], a[1] - 0.6, a[2], 3, 0.1, 0.05, 0.1, 0);
                }
                case FX_BREAK -> {
                    double[] a = world(s, cx, cy, cz);
                    p.spawnParticle(Particle.BLOCK, a[0], a[1], a[2], 6, 0.15, 0.15, 0.15, 0, Material.COBBLESTONE.createBlockData());
                }
                case FX_STEAM -> {
                    double[] a = world(s, cx, op.y() + 1.0, cz);
                    p.spawnParticle(Particle.CLOUD, a[0], a[1], a[2], 1, 0.05, 0.02, 0.05, 0.02);
                }
                default -> {
                }
            }
        }
    }

    public void list(Player p) {
        Component line = Component.text(Lang.t("create.ponder.schemas"), NamedTextColor.GOLD);
        for (Scene sc : SCENES.values()) {
            line = line.append(Component.text("[" + sc.title + "] ", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/re schema " + sc.key)));
        }
        p.sendMessage(line);
        p.sendMessage(Component.text(Lang.t("create.ponder.astuce_shift_avec_une_piece"), NamedTextColor.GRAY));
    }

    public void shutdown() {
        for (UUID u : new ArrayList<>(sessions.keySet())) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                close(p);
            }
        }
        sessions.clear();
    }
}
