package com.parallaxmc.engine.physics;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

public final class Cmd {
    public static final int CONFIG = 1;
    public static final int MATERIAL = 2;
    public static final int BODY_CREATE = 3;
    public static final int BODY_REMOVE = 4;
    public static final int BODY_TELEPORT = 5;
    public static final int BODY_VEL = 6;
    public static final int BODY_IMPULSE = 7;
    public static final int BODY_FORCE = 8;
    public static final int SECTION = 9;
    public static final int SECTION_DROP = 10;
    public static final int PLAYERS = 11;
    public static final int BODY_DAMPING = 12;
    public static final int BODY_GRAVITY = 13;
    public static final int BODY_WAKE = 14;
    public static final int BODY_KIND = 15;
    public static final int BODY_LOAD = 28;
    public static final int SHAPE_DEF = 40;
    public static final int BODY_SHAPES = 41;
    public static final int PLAYER_LAG = 42;
    public static final int PLAYER_INPUT = 43;
    public static final int SLIDE = 44;
    public static final int HOLD = 46;
    public static final int STEEP = 47;
    public static final int GUARD = 45;
    public static final int HAND_OVER = 48;

    private MemorySegment seg;
    private long pos;

    public Cmd(long capacity) {
        seg = Arena.ofAuto().allocate(capacity, 16);
    }

    public MemorySegment segment() {
        return seg;
    }

    public long size() {
        return pos;
    }

    public void reset() {
        pos = 0;
    }

    private void ensure(long n) {
        if (pos + n <= seg.byteSize()) {
            return;
        }
        long cap = seg.byteSize();
        while (cap < pos + n) {
            cap *= 2;
        }
        MemorySegment next = Arena.ofAuto().allocate(cap, 16);
        MemorySegment.copy(seg, 0, next, 0, pos);
        seg = next;
    }

    public Cmd u8(int v) {
        ensure(1);
        seg.set(ValueLayout.JAVA_BYTE, pos, (byte) v);
        pos += 1;
        return this;
    }

    public Cmd u16(int v) {
        ensure(2);
        seg.set(ValueLayout.JAVA_SHORT_UNALIGNED, pos, (short) v);
        pos += 2;
        return this;
    }

    public Cmd i32(int v) {
        ensure(4);
        seg.set(ValueLayout.JAVA_INT_UNALIGNED, pos, v);
        pos += 4;
        return this;
    }

    public Cmd f32(float v) {
        ensure(4);
        seg.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos, v);
        pos += 4;
        return this;
    }

    public Cmd f64(double v) {
        ensure(8);
        seg.set(ValueLayout.JAVA_DOUBLE_UNALIGNED, pos, v);
        pos += 8;
        return this;
    }

    public Cmd bytes(byte[] b) {
        ensure(b.length);
        MemorySegment.copy(b, 0, seg, ValueLayout.JAVA_BYTE, pos, b.length);
        pos += b.length;
        return this;
    }

    public Cmd body(int op, int id) {
        return u8(op).i32(id);
    }
}
