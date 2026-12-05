package com.aetheria.buildernature;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;

public final class BuilderNature extends JavaPlugin implements Listener {
    private final UndoManager undo = new UndoManager();
    private Prompts prompts;
    private Stamps stamps;
    private Mountains mountains;

    UndoManager undo() {
        return undo;
    }

    Prompts prompts() {
        return prompts;
    }

    /** Respeta las zonas de BuilderSuite/BuildGuard si ese plugin esta instalado. */
    boolean allowed(Player p, Location l, String flag) {
        try {
            Plugin bs = getServer().getPluginManager().getPlugin("BuilderSuite");
            if (bs == null || !bs.isEnabled()) return true;
            Method m = bs.getClass().getMethod("canBuild", Player.class, Location.class, String.class);
            return (boolean) m.invoke(bs, p, l, flag);
        } catch (Throwable t) {
            return true;
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Wands.init(this);
        prompts = new Prompts(this);
        stamps = new Stamps(this);
        mountains = new Mountains(this);
        var pm = getServer().getPluginManager();
        pm.registerEvents(new Gui(), this);
        pm.registerEvents(prompts, this);
        pm.registerEvents(this, this);
        stamps.load();
        getLogger().info("BuilderNature listo: Stamps y MountainForge.");
    }

    void hub(Player p) {
        new Gui.Menu("§2§lBuilderNature", 3, m -> {
            m.set(11, Gui.item(Material.AMETHYST_SHARD, "§b§lStamps", "§7Copia un arbol o roca y pegalo", "§7como brocha, adaptado al suelo."), e -> stamps.menu(p));
            m.set(13, Gui.item(Material.SPYGLASS, "§6§lMountainForge", "§7Montanas con crestas, estratos,", "§7nieve y texturas."), e -> mountains.menu(p));
            m.set(15, Gui.item(Material.RECOVERY_COMPASS, "§e§lDeshacer §7(" + undo.count(p) + ")", "§7Revierte la ultima accion"), e -> {
                int n = undo.undo(p);
                p.sendMessage(n < 0 ? "§7Nada que deshacer." : "§aDeshechos " + n + " bloques.");
                m.redraw();
            });
            m.fillEmpty();
        }).open(p);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage("Solo jugadores.");
            return true;
        }
        if (!p.hasPermission("buildernature.use")) {
            p.sendMessage("§cNo tienes permiso.");
            return true;
        }
        switch (c.getName()) {
            case "stamp" -> stamps.menu(p);
            case "mountain" -> mountains.menu(p);
            case "nundo" -> {
                int k = undo.undo(p);
                p.sendMessage(k < 0 ? "§7Nada que deshacer." : "§aDeshechos " + k + " bloques.");
            }
            default -> hub(p);
        }
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void noBreak(BlockBreakEvent e) {
        if (Wands.id(e.getPlayer().getInventory().getItemInMainHand()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void wandUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        String id = Wands.id(e.getItem());
        if (id == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.hasPermission("buildernature.use")) return;
        boolean right = e.getAction().isRightClick(), left = e.getAction().isLeftClick();
        switch (id) {
            case "stampcopy" -> stamps.copyWand(p, e);
            case "stamp" -> {
                if (right && p.isSneaking()) {
                    stamps.menu(p);
                    return;
                }
                Block b = p.getTargetBlockExact(150);
                if (right && b != null) stamps.apply(p, b);
            }
            case "mountain" -> {
                if (right && p.isSneaking()) {
                    mountains.menu(p);
                    return;
                }
                Block b = p.getTargetBlockExact(250);
                if (b == null) return;
                if (right) mountains.generate(p, b);
                else if (left) mountains.preview(p, b);
            }
            default -> {
            }
        }
    }
}
