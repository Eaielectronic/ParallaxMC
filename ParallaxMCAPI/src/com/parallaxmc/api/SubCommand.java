package com.parallaxmc.api;

import java.util.List;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public interface SubCommand {
    boolean run(CommandSender sender, Player player, String[] args);

    default List<String> complete(CommandSender sender, String[] args) {
        return List.of();
    }
}
