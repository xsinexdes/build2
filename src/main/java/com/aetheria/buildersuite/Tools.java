package com.aetheria.buildersuite;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Atajos utiles para builders: vuelo, vision nocturna, modo de juego, hora, clima, limpieza. */
public final class Tools {
    private final BuilderSuite pl;

    Tools(BuilderSuite pl) {
        this.pl = pl;
    }

    void menu(Player p) {
        new Gui.Menu("§6§lHerramientas rapidas", 5, m -> draw(p, m)).open(p);
    }

    private void draw(Player p, Gui.Menu m) {
        float fs = p.getFlySpeed();
        m.set(10, Gui.item(Material.RED_CONCRETE, "§c- velocidad de vuelo"), e -> {
            p.setFlySpeed(Math.max(0.05f, Math.round((fs - 0.05f) * 100) / 100f));
            m.redraw();
        });
        m.set(11, Gui.item(Material.FEATHER, "§eVuelo: §f" + Math.round(fs * 10 * 10) / 10.0 + "§7/10", "§7Click: reiniciar (1)"), e -> {
            p.setFlySpeed(0.1f);
            m.redraw();
        });
        m.set(12, Gui.item(Material.LIME_CONCRETE, "§a+ velocidad de vuelo"), e -> {
            p.setFlySpeed(Math.min(1f, Math.round((fs + 0.05f) * 100) / 100f));
            m.redraw();
        });
        m.set(14, Gui.toggle(p.getAllowFlight(), "Poder volar", "§7Doble salto para volar"), e -> {
            boolean on = !p.getAllowFlight();
            p.setAllowFlight(on);
            if (!on) p.setFlying(false);
            m.redraw();
        });
        boolean nv = p.hasPotionEffect(PotionEffectType.NIGHT_VISION);
        m.set(15, Gui.toggle(nv, "Vision nocturna"), e -> {
            if (nv) p.removePotionEffect(PotionEffectType.NIGHT_VISION);
            else p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, Integer.MAX_VALUE, 0, false, false));
            m.redraw();
        });
        GameMode[] gms = {GameMode.CREATIVE, GameMode.SURVIVAL, GameMode.ADVENTURE, GameMode.SPECTATOR};
        Material[] ic = {Material.GRASS_BLOCK, Material.IRON_SWORD, Material.MAP, Material.ENDER_EYE};
        String[] nm = {"Creativo", "Supervivencia", "Aventura", "Espectador"};
        for (int i = 0; i < 4; i++) {
            GameMode g = gms[i];
            if (!p.hasPermission("buildersuite.gm." + g.name().toLowerCase()) && !p.hasPermission("buildersuite.admin") && !p.isOp()) {
                m.set(19 + i, Gui.item(Material.BARRIER, "§8" + nm[i], "§7Sin permiso"), null);
                continue;
            }
            ItemStack_set(m, 19 + i, g, p, ic[i], nm[i]);
        }
        String[] tn = {"Amanecer", "Mediodia", "Atardecer", "Noche"};
        long[] tv = {0, 6000, 12000, 18000};
        Material[] ti = {Material.ORANGE_CONCRETE, Material.YELLOW_CONCRETE, Material.RED_CONCRETE, Material.BLUE_CONCRETE};
        for (int i = 0; i < 4; i++) {
            long t = tv[i];
            m.set(28 + i, Gui.item(ti[i], "§eHora: " + tn[i], "§7Mundo actual"), e -> p.getWorld().setTime(t));
        }
        m.set(33, Gui.item(Material.SUNFLOWER, "§eClima despejado"), e -> {
            p.getWorld().setStorm(false);
            p.getWorld().setThundering(false);
        });
        m.set(34, Gui.item(Material.HOPPER, "§bLimpiar items en el suelo", "§7Radio 40 bloques"), e -> {
            int n = 0;
            for (Entity en : p.getNearbyEntities(40, 40, 40)) if (en instanceof Item) {
                en.remove();
                n++;
            }
            p.sendMessage("§aEliminados " + n + " items.");
        });
        m.set(36, Gui.item(Material.ARROW, "§7← Menu principal"), e -> pl.hub(p));
        m.fillEmpty();
    }

    private void ItemStack_set(Gui.Menu m, int slot, GameMode g, Player p, Material ic, String name) {
        boolean cur = p.getGameMode() == g;
        org.bukkit.inventory.ItemStack it = Gui.item(ic, (cur ? "§a▶ " : "§f") + name, "§7Click para cambiar");
        m.set(slot, cur ? Gui.glow(it) : it, e -> {
            p.setGameMode(g);
            m.redraw();
        });
    }
}
