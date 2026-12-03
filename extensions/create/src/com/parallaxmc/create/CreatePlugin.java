package com.parallaxmc.create;

import com.parallaxmc.engine.Host;
import com.parallaxmc.engine.Lang;
import com.parallaxmc.engine.RenderHooks;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class CreatePlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        Plugin core = getServer().getPluginManager().getPlugin("ParallaxMC");
        if (!(core instanceof Host host) || host.engine == null) {
            getLogger().severe(Lang.t("create.createplugin.parallaxmc_core_missing_parallaxmc_create"));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Lang.module(CreatePlugin.class.getClassLoader(), "create");
        if (host.engine.render == RenderHooks.NONE) {
            getLogger().severe(Lang.t("create.createplugin.render_missing"));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        CreateModule.start(host, this);
        getLogger().info(Lang.t("create.createplugin.parallaxmc_create_enabled"));
    }
}
