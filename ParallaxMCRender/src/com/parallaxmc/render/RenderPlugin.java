package com.parallaxmc.render;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.RenderHooks;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class RenderPlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        Plugin core = getServer().getPluginManager().getPlugin("ParallaxMC");
        if (!(core instanceof Host host) || host.engine == null) {
            getLogger().severe(Lang.t("render.renderplugin.parallaxmc_core_missing_failed_start"));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Lang.module(RenderPlugin.class.getClassLoader(), "render");
        if (host.engine.render != RenderHooks.NONE) {
            getLogger().severe(Lang.t("render.renderplugin.rendering_already_provided_parallaxmc_bundle"));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        RenderModule.start(host, this);
        getLogger().info(Lang.t("render.renderplugin.parallaxmc_render_enabled"));
    }

    @Override
    public void onDisable() {
        Plugin core = getServer().getPluginManager().getPlugin("ParallaxMC");
        if (core instanceof Host host && host.engine != null && RenderModule.of(host.engine) != null && RenderModule.of(host.engine).owner == this) {
            host.engine.render.shutdown();
            host.engine.render = RenderHooks.NONE;
        }
    }
}
