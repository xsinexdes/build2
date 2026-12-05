package com.aetheria.buildernature;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Pide un texto al jugador por chat (para nombres, etc.). */
public final class Prompts implements Listener {
    private final BuilderNature plugin;
    private final Map<UUID, Consumer<String>> waiting = new ConcurrentHashMap<>();

    public Prompts(BuilderNature plugin) {
        this.plugin = plugin;
    }

    public void ask(Player p, String message, Consumer<String> cb) {
        p.closeInventory();
        p.sendMessage("§e" + message + " §7(escribe en el chat, o §ccancelar§7)");
        waiting.put(p.getUniqueId(), cb);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void chat(AsyncPlayerChatEvent e) {
        Consumer<String> cb = waiting.remove(e.getPlayer().getUniqueId());
        if (cb == null) return;
        e.setCancelled(true);
        String msg = e.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (msg.equalsIgnoreCase("cancelar")) e.getPlayer().sendMessage("§7Cancelado.");
            else cb.accept(msg);
        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        waiting.remove(e.getPlayer().getUniqueId());
    }
}
