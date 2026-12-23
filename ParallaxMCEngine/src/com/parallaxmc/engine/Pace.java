package com.parallaxmc.engine;

public final class Pace {
    private static final int STEADY = 10;
    private float ax;
    private float ay;
    private float az;
    private float lx;
    private float ly;
    private float lz;
    private int calm;

    public boolean same(Structure s) {
        return ax == s.ax && ay == s.ay && az == s.az && lx == s.lx && ly == s.ly && lz == s.lz;
    }

    public float turned(Structure s) {
        return length(s.ax - ax, s.ay - ay, s.az - az);
    }

    public float pushed(Structure s) {
        return length(s.lx - lx, s.ly - ly, s.lz - lz);
    }

    public void mark(Structure s) {
        ax = s.ax;
        ay = s.ay;
        az = s.az;
        lx = s.lx;
        ly = s.ly;
        lz = s.lz;
    }

    public boolean settle(int now, int wanted) {
        calm = wanted > now ? calm + 1 : 0;
        if (wanted >= now && calm < STEADY) {
            return false;
        }
        calm = 0;
        return true;
    }

    private static float length(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
