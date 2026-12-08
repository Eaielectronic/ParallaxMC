package com.parallaxmc.vertex.deck;

public interface Space {
    double collide(int axis, double[] box, double dist);

    boolean free(double[] box);

    boolean climbable(double x, double y, double z);
}
