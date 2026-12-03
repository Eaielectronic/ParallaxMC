package com.parallaxmc.vertex.deck;

public interface Space {
    double collide(int axis, double[] box, double dist);

    boolean free(double[] box);
}
