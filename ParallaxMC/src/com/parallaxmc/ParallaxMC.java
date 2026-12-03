package com.parallaxmc;

import com.parallaxmc.engine.EnginePlugin;
import com.parallaxmc.render.RenderModule;
import com.parallaxmc.vertex.VertexModule;
import org.bukkit.plugin.Plugin;

public final class ParallaxMC extends EnginePlugin {
    @Override
    protected Plugin nativeSource() {
        return this;
    }

    @Override
    protected void modules() {
        RenderModule.start(this, this);
        VertexModule.start(this, this);
    }
}
