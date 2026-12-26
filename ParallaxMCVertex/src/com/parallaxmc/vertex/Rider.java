package com.parallaxmc.vertex;

import com.parallaxmc.engine.nms.Kinds;
import com.parallaxmc.engine.Structure;
import com.parallaxmc.engine.diag.DiagLog;
import com.parallaxmc.engine.player.Session;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;

public final class Rider implements Session.Part {
    public final Session s;
    public int[] vehicle;
    public int[] shulker;
    public boolean[] slotSpawned;
    public int[] slotBody;
    public float[] slotSize;
    public Vec3[] slotAt;
    public float[] gotSize;
    public VecDeltaCodec[] slotCodec = new VecDeltaCodec[0];
    public boolean resetBoxes;
    public boolean arrived;
    public boolean carrying;
    public boolean moving;
    public boolean knocked;
    public boolean handed;
    public int carrier = -1;
    public double prevDx;
    public double prevDz;
    public float prevF;
    public boolean prevSupported;
    public double prevDy;
    public float prevFriction = 0.546f;
    public double vertComp;
    public double gravitySent = -1;
    public int slideSent = -1;
    public int correctionCooldown;
    public final ArrayDeque<double[]> pending = new ArrayDeque<>();
    public double lastY = Double.NaN;
    public double liftY;
    public int liftUntil = -1;
    public boolean inPocket;
    public final Map<Structure, Long2ObjectOpenHashMap<BlockState>> pockets = new HashMap<>();
    public final Map<Structure, LongOpenHashSet> pocketsFrom = new IdentityHashMap<>();
    public long carriedTicks;
    public int hoverUntil = -1;

    private Rider(Session s, int slots) {
        this.s = s;
        resize(slots);
    }

    public static Rider of(Session s, int slots) {
        if (s.vertex instanceof Rider r) {
            return r;
        }
        Rider r = new Rider(s, slots);
        s.vertex = r;
        return r;
    }

    public static Rider peek(Session s) {
        return s != null && s.vertex instanceof Rider r ? r : null;
    }

    public void resize(int k) {
        vehicle = new int[k];
        shulker = new int[k];
        slotSpawned = new boolean[k];
        slotBody = new int[k];
        slotSize = new float[k];
        slotAt = new Vec3[k];
        gotSize = new float[k];
        slotCodec = new VecDeltaCodec[k];
        for (int i = 0; i < k; i++) {
            vehicle[i] = Kinds.nextId(s.world);
            shulker[i] = Kinds.nextId(s.world);
            slotBody[i] = -1;
            gotSize[i] = 1f;
        }
    }

    @Override
    public void forget() {
        DiagLog.line("RB tick=%d raison=forget", Bukkit.getCurrentTick());
        resetBoxes = true;
        for (int i = 0; i < slotSpawned.length; i++) {
            slotSpawned[i] = false;
            slotBody[i] = -1;
            gotSize[i] = 1f;
        }
        pockets.clear();
        pocketsFrom.clear();
        vertComp = 0;
        pending.clear();
        carrying = false;
        carrier = -1;
        prevDx = 0;
        prevDz = 0;
        prevF = 0;
    }
}
