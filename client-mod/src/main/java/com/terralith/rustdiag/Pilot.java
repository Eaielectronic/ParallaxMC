package com.terralith.rustdiag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Input;

public final class Pilot {
    private static final String PLAYER = "FBLRJSX";
    private static final String REMOTE = "fblrudqe";

    private record Step(Input keys, int remote, int ticks, Float yaw, Float pitch, String note) {
    }

    private static final List<Step> steps = new ArrayList<>();
    private static int index;
    private static int left;
    private static Float yaw;
    private static Float pitch;
    private static boolean active;
    private static String pending;

    private Pilot() {
    }

    public static boolean active() {
        return active;
    }

    public static synchronized void receive(String script) {
        pending = script;
    }

    public static void stop(Minecraft mc, String why) {
        if (active) {
            Diag.line("PILOT fin raison=" + why + " etape=" + index + "/" + steps.size() + " t=" + Ride.t(System.nanoTime()));
            if (mc.player != null) {
                mc.player.sendOverlayMessage(Component.literal("§ePilote automatique terminé (" + why + ")"));
            }
        }
        active = false;
        steps.clear();
        index = 0;
        left = 0;
        yaw = null;
        pitch = null;
    }

    private static void start(Minecraft mc, String script) {
        stop(mc, "remplace");
        String s = script.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("stop")) {
            stop(mc, "stop");
            return;
        }
        Float y = null;
        Float x = null;
        String note = null;
        for (String tok : s.split("\\s+")) {
            if (tok.startsWith("y") && tok.length() > 1 && isNumber(tok.substring(1))) {
                y = Float.parseFloat(tok.substring(1));
                continue;
            }
            if (tok.startsWith("p") && tok.length() > 1 && isNumber(tok.substring(1))) {
                x = Float.parseFloat(tok.substring(1));
                continue;
            }
            if (tok.startsWith("!")) {
                note = tok.substring(1);
                continue;
            }
            int cut = 0;
            while (cut < tok.length() && !Character.isDigit(tok.charAt(cut))) {
                cut++;
            }
            if (cut == tok.length() || !isNumber(tok.substring(cut))) {
                continue;
            }
            String keys = tok.substring(0, cut);
            String mine = keys;
            String remote = "";
            int slash = keys.indexOf('/');
            if (slash >= 0) {
                mine = keys.substring(0, slash);
                remote = keys.substring(slash + 1);
            }
            int mask = 0;
            for (char c : remote.toCharArray()) {
                int i = REMOTE.indexOf(c);
                if (i >= 0) {
                    mask |= 1 << i;
                }
            }
            Input in = new Input(mine.indexOf('F') >= 0, mine.indexOf('B') >= 0, mine.indexOf('L') >= 0, mine.indexOf('R') >= 0, mine.indexOf('J') >= 0, mine.indexOf('S') >= 0, mine.indexOf('X') >= 0);
            steps.add(new Step(in, mask, Math.max(1, Integer.parseInt(tok.substring(cut))), y, x, note));
            y = null;
            x = null;
            note = null;
        }
        if (steps.isEmpty()) {
            Diag.line("PILOT erreur script=" + s.replace(' ', '_'));
            return;
        }
        active = true;
        index = 0;
        left = steps.getFirst().ticks();
        Diag.line("PILOT debut etapes=" + steps.size() + " script=" + s.replace(' ', '_') + " t=" + Ride.t(System.nanoTime()));
        enter(mc);
    }

    private static boolean isNumber(String s) {
        try {
            Float.parseFloat(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static void enter(Minecraft mc) {
        Step st = steps.get(index);
        if (st.yaw() != null) {
            yaw = st.yaw();
        }
        if (st.pitch() != null) {
            pitch = st.pitch();
        }
        Diag.line("PILOT etape=" + (index + 1) + "/" + steps.size() + " touches=" + st.keys() + " tele=" + st.remote() + " ticks=" + st.ticks() + " yaw=" + yaw + " pitch=" + pitch + " t=" + Ride.t(System.nanoTime()));
        if (st.note() != null) {
            Diag.flag(mc, "robot:" + st.note(), "robot");
        }
        if (mc.player != null) {
            mc.player.sendOverlayMessage(Component.literal(String.format(Locale.ROOT, "§bPilote automatique : étape %d/%d", index + 1, steps.size())));
        }
    }

    public static void tickStart(Minecraft mc) {
        String s;
        synchronized (Pilot.class) {
            s = pending;
            pending = null;
        }
        if (s != null && Screens.command(mc, s)) {
            s = null;
        }
        if (s != null) {
            start(mc, s);
        }
        if (!active) {
            return;
        }
        if (mc.player == null) {
            stop(mc, "deconnexion");
            return;
        }
        if (yaw != null) {
            mc.player.setYRot(yaw);
            mc.player.setYHeadRot(yaw);
        }
        if (pitch != null) {
            mc.player.setXRot(pitch);
        }
    }

    public static void tickEnd(Minecraft mc) {
        if (!active) {
            return;
        }
        left--;
        if (left > 0) {
            return;
        }
        index++;
        if (index >= steps.size()) {
            stop(mc, "fini");
            return;
        }
        left = steps.get(index).ticks();
        enter(mc);
    }

    public static Input keys() {
        return active && index < steps.size() ? steps.get(index).keys() : Input.EMPTY;
    }

    public static int remote() {
        return active && index < steps.size() ? steps.get(index).remote() : 0;
    }
}
