package com.parallaxmc.vertex;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.VertexHooks;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class VertexPlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        Plugin core = getServer().getPluginManager().getPlugin("ParallaxMC");
        if (!(core instanceof Host host) || host.engine == null) {
            getLogger().severe(Lang.t("vertex.vertexplugin.parallaxmc_core_missing_failed_start"));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Lang.module(VertexPlugin.class.getClassLoader(), "vertex");
        if (host.engine.vertex != VertexHooks.NONE) {
            getLogger().severe(Lang.t("vertex.vertexplugin.player_collisions_are_already_provided"));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        VertexModule.start(host, this);
        getLogger().info(Lang.t("vertex.vertexplugin.parallaxmc_vertex_enabled"));
    }

    @Override
    public void onDisable() {
        Plugin core = getServer().getPluginManager().getPlugin("ParallaxMC");
        if (core instanceof Host host && host.engine != null && VertexModule.of(host.engine) != null && VertexModule.of(host.engine).plugin == this) {
            host.engine.vertex.shutdown();
            host.engine.vertex = VertexHooks.NONE;
        }
    }
}
