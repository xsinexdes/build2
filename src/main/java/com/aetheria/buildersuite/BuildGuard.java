package com.aetheria.buildersuite;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Proteccion de obras, registro de bloques y bloqueo de comandos. */
public final class BuildGuard implements Listener {
    static final String[] FLAGS = {"BREAK", "PLACE", "EXPLOSION", "FIRE", "PVP"};

    static final class Region {
        String name, world;
        boolean whole;
        int x1, y1, z1, x2, y2, z2;
        final Set<String> trusted = new LinkedHashSet<>();
        final Map<String, Boolean> flags = new LinkedHashMap<>();

        boolean on(String f) {
            return flags.getOrDefault(f, true);
        }

        boolean covers(Location l) {
            if (l.getWorld() == null || !l.getWorld().getName().equals(world)) return false;
            if (whole) return true;
            int x = l.getBlockX(), y = l.getBlockY(), z = l.getBlockZ();
            return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
        }
    }

    record Log(long t, String who, String act, String world, int x, int y, int z, String mat) {
    }

    private final BuilderSuite pl;
    private final Map<String, Region> regions = new LinkedHashMap<>();
    private final File file;
    private final Deque<Log> log = new ArrayDeque<>();
    private final List<String> pending = new ArrayList<>();
    private final Map<UUID, Location[]> sel = new HashMap<>();
    private final Set<UUID> inspect = new HashSet<>();

    BuildGuard(BuilderSuite pl) {
        this.pl = pl;
        this.file = new File(pl.getDataFolder(), "regions.yml");
    }

    // ---------- persistencia ----------
    void load() {
        regions.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection s = y.getConfigurationSection("regions");
        if (s != null) for (String k : s.getKeys(false)) {
            ConfigurationSection c = s.getConfigurationSection(k);
            Region r = new Region();
            r.name = k;
            r.world = c.getString("world");
            r.whole = c.getBoolean("whole");
            r.x1 = c.getInt("x1");
            r.y1 = c.getInt("y1");
            r.z1 = c.getInt("z1");
            r.x2 = c.getInt("x2");
            r.y2 = c.getInt("y2");
            r.z2 = c.getInt("z2");
            for (String t : c.getStringList("trusted")) r.trusted.add(t.toLowerCase());
            for (String f : FLAGS) r.flags.put(f, c.getBoolean("flags." + f, true));
            regions.put(k, r);
        }
        File lf = new File(pl.getDataFolder(), "blocklog.csv");
        if (lf.exists()) try {
            List<String> lines = java.nio.file.Files.readAllLines(lf.toPath());
            for (String line : lines.subList(Math.max(0, lines.size() - 20000), lines.size())) {
                String[] a = line.split(",");
                if (a.length >= 8) log.add(new Log(Long.parseLong(a[0]), a[1], a[2], a[3], Integer.parseInt(a[4]), Integer.parseInt(a[5]), Integer.parseInt(a[6]), a[7]));
            }
        } catch (Exception ignored) {
        }
        Bukkit.getScheduler().runTaskTimerAsynchronously(pl, this::flushLog, 400L, 400L);
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Region r : regions.values()) {
            String b = "regions." + r.name + ".";
            y.set(b + "world", r.world);
            y.set(b + "whole", r.whole);
            y.set(b + "x1", r.x1);
            y.set(b + "y1", r.y1);
            y.set(b + "z1", r.z1);
            y.set(b + "x2", r.x2);
            y.set(b + "y2", r.y2);
            y.set(b + "z2", r.z2);
            y.set(b + "trusted", new ArrayList<>(r.trusted));
            for (String f : FLAGS) y.set(b + "flags." + f, r.on(f));
        }
        try {
            pl.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException e) {
            pl.getLogger().warning("No se pudo guardar regions.yml: " + e.getMessage());
        }
    }

    void flushLog() {
        List<String> copy;
        synchronized (pending) {
            if (pending.isEmpty()) return;
            copy = new ArrayList<>(pending);
            pending.clear();
        }
        try {
            java.nio.file.Files.write(new File(pl.getDataFolder(), "blocklog.csv").toPath(), copy, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }

    private void record(Player p, String act, Block b, Material mat) {
        Log l = new Log(System.currentTimeMillis(), p.getName(), act, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), mat.name());
        synchronized (log) {
            log.add(l);
            while (log.size() > 20000) log.poll();
        }
        synchronized (pending) {
            pending.add(l.t() + "," + l.who() + "," + l.act() + "," + l.world() + "," + l.x() + "," + l.y() + "," + l.z() + "," + l.mat());
        }
    }

    // ---------- reglas ----------
    /** ¿Puede este jugador (o nadie, si p == null) hacer esto en esa ubicacion? */
    boolean allowed(Player p, Location l, String flag) {
        if (regions.isEmpty()) return true;
        if (p != null && p.hasPermission("buildersuite.guard.bypass")) return true;
        for (Region r : regions.values()) {
            if (!r.covers(l) || !r.on(flag)) continue;
            if (p != null && r.trusted.contains(p.getName().toLowerCase())) continue;
            return false;
        }
        return true;
    }

    private void deny(Player p) {
        p.sendActionBar(Gui.txt("§c🛡 Zona protegida"));
    }

    private void check(Player p, Block b, String flag, Cancellable e) {
        if (!allowed(p, b.getLocation(), flag)) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (Wands.id(e.getPlayer().getInventory().getItemInMainHand()) != null) {
            e.setCancelled(true);
            return;
        }
        check(e.getPlayer(), e.getBlock(), "BREAK", e);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        check(e.getPlayer(), e.getBlock(), "PLACE", e);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void logBreak(BlockBreakEvent e) {
        record(e.getPlayer(), "ROMPIO", e.getBlock(), e.getBlock().getType());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void logPlace(BlockPlaceEvent e) {
        record(e.getPlayer(), "PUSO", e.getBlock(), e.getBlock().getType());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void bucketE(PlayerBucketEmptyEvent e) {
        check(e.getPlayer(), e.getBlock(), "PLACE", e);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void bucketF(PlayerBucketFillEvent e) {
        check(e.getPlayer(), e.getBlock(), "BREAK", e);
    }

    @EventHandler(ignoreCancelled = true)
    public void explode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> !allowed(null, b.getLocation(), "EXPLOSION"));
    }

    @EventHandler(ignoreCancelled = true)
    public void explodeB(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> !allowed(null, b.getLocation(), "EXPLOSION"));
    }

    @EventHandler(ignoreCancelled = true)
    public void burn(BlockBurnEvent e) {
        if (!allowed(null, e.getBlock().getLocation(), "FIRE")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void spread(BlockSpreadEvent e) {
        if (e.getSource().getType() == Material.FIRE && !allowed(null, e.getBlock().getLocation(), "FIRE")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void ignite(BlockIgniteEvent e) {
        if (!allowed(e.getPlayer(), e.getBlock().getLocation(), "FIRE")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void hanging(HangingBreakByEntityEvent e) {
        if (e.getRemover() instanceof Player p && !allowed(p, e.getEntity().getLocation(), "BREAK")) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void stand(PlayerArmorStandManipulateEvent e) {
        if (!allowed(e.getPlayer(), e.getRightClicked().getLocation(), "BREAK")) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void damage(EntityDamageByEntityEvent e) {
        Entity v = e.getEntity();
        Player atk = e.getDamager() instanceof Player pp ? pp : (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player ps ? ps : null);
        if (atk == null) return;
        if (v instanceof Player) {
            if (!allowed(null, v.getLocation(), "PVP")) {
                e.setCancelled(true);
                atk.sendActionBar(Gui.txt("§cPvP desactivado aqui"));
            }
        } else if ((v instanceof ArmorStand || v instanceof ItemFrame || v instanceof Painting) && !allowed(atk, v.getLocation(), "BREAK")) {
            e.setCancelled(true);
            deny(atk);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void command(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (p.hasPermission("buildersuite.guard.cmdbypass")) return;
        String msg = e.getMessage().toLowerCase();
        String first = msg.substring(1).split(" ")[0];
        for (String b : pl.getConfig().getStringList("guard.blocked-commands")) {
            String bl = b.toLowerCase();
            if (first.equals(bl) || (bl.startsWith("/") && msg.startsWith(bl)) || first.endsWith(":" + bl)) {
                e.setCancelled(true);
                p.sendMessage("§cEse comando esta bloqueado para tu rango.");
                return;
            }
        }
    }

    // ---------- varita e inspeccion ----------
    void wand(Player p, PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) return;
        Location[] s = sel.computeIfAbsent(p.getUniqueId(), k -> new Location[2]);
        boolean left = e.getAction().isLeftClick();
        Location l = e.getClickedBlock().getLocation();
        s[left ? 0 : 1] = l;
        p.sendMessage((left ? "§aPosicion 1: " : "§bPosicion 2: ") + "§f" + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void inspectClick(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!inspect.contains(p.getUniqueId()) || e.getClickedBlock() == null || e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        e.setCancelled(true);
        Block b = e.getClickedBlock();
        List<Log> hits = new ArrayList<>();
        synchronized (log) {
            for (Iterator<Log> it = log.descendingIterator(); it.hasNext() && hits.size() < 6; ) {
                Log l = it.next();
                if (l.x() == b.getX() && l.y() == b.getY() && l.z() == b.getZ() && l.world().equals(b.getWorld().getName())) hits.add(l);
            }
        }
        p.sendMessage("§8--- §eHistorial de " + b.getX() + ", " + b.getY() + ", " + b.getZ() + " §8---");
        if (hits.isEmpty()) p.sendMessage("§7Sin registros.");
        long now = System.currentTimeMillis();
        for (Log l : hits) p.sendMessage("§7hace " + ago(now - l.t()) + " §f" + l.who() + " §e" + l.act() + " §7" + l.mat().toLowerCase());
    }

    private static String ago(long ms) {
        long s = ms / 1000;
        if (s < 60) return s + "s";
        if (s < 3600) return s / 60 + "min";
        if (s < 86400) return s / 3600 + "h";
        return s / 86400 + "d";
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        inspect.remove(e.getPlayer().getUniqueId());
    }

    // ---------- comandos / API ----------
    String create(Player p, String name) {
        Location[] s = sel.get(p.getUniqueId());
        if (s == null || s[0] == null || s[1] == null) return "Selecciona 2 esquinas con la Varita de proteccion (izq / der).";
        if (!s[0].getWorld().equals(s[1].getWorld())) return "Las esquinas estan en mundos distintos.";
        String n = name.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
        if (n.isEmpty() || regions.containsKey(n)) return "Nombre invalido o ya existe.";
        Region r = new Region();
        r.name = n;
        r.world = s[0].getWorld().getName();
        r.x1 = Math.min(s[0].getBlockX(), s[1].getBlockX());
        r.x2 = Math.max(s[0].getBlockX(), s[1].getBlockX());
        r.y1 = Math.min(s[0].getBlockY(), s[1].getBlockY());
        r.y2 = Math.max(s[0].getBlockY(), s[1].getBlockY());
        r.z1 = Math.min(s[0].getBlockZ(), s[1].getBlockZ());
        r.z2 = Math.max(s[0].getBlockZ(), s[1].getBlockZ());
        r.trusted.add(p.getName().toLowerCase());
        for (String f : FLAGS) r.flags.put(f, true);
        regions.put(n, r);
        save();
        return null;
    }

    String createWorld(Player p) {
        String n = "mundo_" + p.getWorld().getName().toLowerCase().replaceAll("[^a-z0-9_-]", "_");
        if (regions.containsKey(n)) return "Este mundo ya esta protegido.";
        Region r = new Region();
        r.name = n;
        r.world = p.getWorld().getName();
        r.whole = true;
        r.trusted.add(p.getName().toLowerCase());
        for (String f : FLAGS) r.flags.put(f, true);
        regions.put(n, r);
        save();
        return null;
    }

    Region get(String n) {
        return regions.get(n.toLowerCase());
    }

    boolean remove(String n) {
        boolean ok = regions.remove(n.toLowerCase()) != null;
        if (ok) save();
        return ok;
    }

    boolean toggleInspect(Player p) {
        if (!inspect.remove(p.getUniqueId())) {
            inspect.add(p.getUniqueId());
            return true;
        }
        return false;
    }

    Collection<Region> all() {
        return regions.values();
    }

    // ---------- menus ----------
    void menu(Player p) {
        new Gui.Menu("§c§lBuildGuard §8- Proteccion", 6, m -> top(p, m)).open(p);
    }

    private void top(Player p, Gui.Menu m) {
        List<Region> all = new ArrayList<>(regions.values());
        for (int i = 0; i < Math.min(all.size(), 36); i++) {
            Region r = all.get(i);
            m.set(i, Gui.item(r.whole ? Material.GRASS_BLOCK : Material.SHIELD, "§b" + r.name, "§7Mundo: §f" + r.world, r.whole ? "§7Cubre el mundo entero" : "§7" + (r.x2 - r.x1 + 1) + "x" + (r.y2 - r.y1 + 1) + "x" + (r.z2 - r.z1 + 1) + " bloques", "§7Confiables: §f" + r.trusted.size(), "", "§eClick: §7configurar"), e -> region(p, r));
        }
        if (all.isEmpty()) m.set(22, Gui.item(Material.BARRIER, "§7Sin zonas protegidas", "§7Crea una con los botones de abajo."), null);
        m.set(45, Wands.make(Material.STICK, "§c§lVarita de proteccion", "guard", "§7Click izq: esquina 1", "§7Click der: esquina 2"), e -> {
            p.getInventory().addItem(Wands.make(Material.STICK, "§c§lVarita de proteccion", "guard", "§7Click izq: esquina 1", "§7Click der: esquina 2"));
            p.sendMessage("§aTienes la varita. Marca 2 esquinas y pulsa 'Crear zona'.");
        });
        m.set(46, Gui.item(Material.LIME_CONCRETE, "§a§l+ Crear zona", "§7Con las 2 esquinas de la varita"), e -> {
            if (!p.hasPermission("buildersuite.guard")) return;
            pl.prompts().ask(p, "Nombre de la zona", n -> {
                String err = create(p, n);
                p.sendMessage(err == null ? "§aZona '" + n + "' protegida." : "§c" + err);
                menu(p);
            });
        });
        m.set(47, Gui.item(Material.GRASS_BLOCK, "§aProteger este mundo entero", "§7Nadie sin permiso podra construir aqui"), e -> {
            if (!p.hasPermission("buildersuite.guard")) return;
            String err = createWorld(p);
            p.sendMessage(err == null ? "§aMundo protegido." : "§c" + err);
            m.redraw();
        });
        m.set(48, Gui.toggle(inspect.contains(p.getUniqueId()), "Modo inspeccion", "§7Click en un bloque = ver quien lo toco"), e -> {
            boolean on = toggleInspect(p);
            p.sendMessage(on ? "§aInspeccion ON: click en bloques para ver el historial." : "§7Inspeccion OFF.");
            m.redraw();
        });
        List<String> bc = pl.getConfig().getStringList("guard.blocked-commands");
        m.set(49, Gui.item(Material.COMMAND_BLOCK, "§6Comandos bloqueados §7(" + bc.size() + ")", "§7" + String.join("§8, §7", bc), "", "§7Edita guard.blocked-commands en config.yml"), null);
        m.set(52, Gui.item(Material.ARROW, "§7← Menu principal"), e -> pl.hub(p));
        m.fillEmpty();
    }

    private void region(Player p, Region r) {
        new Gui.Menu("§cZona: §f" + r.name, 5, m -> {
            String[] names = {"Romper bloques", "Colocar bloques", "Explosiones", "Fuego", "PvP"};
            for (int i = 0; i < FLAGS.length; i++) {
                String f = FLAGS[i];
                m.set(10 + i, Gui.toggle(r.on(f), names[i] + " protegido", r.on(f) ? "§7Los no confiables NO pueden" : "§7Permitido para todos"), e -> {
                    r.flags.put(f, !r.on(f));
                    save();
                    m.redraw();
                });
            }
            int i = 0;
            for (String t : r.trusted) {
                if (i >= 9) break;
                m.set(19 + i++, Gui.item(Material.PLAYER_HEAD, "§f" + t, "§cClick: quitar confianza"), e -> {
                    r.trusted.remove(t);
                    save();
                    m.redraw();
                });
            }
            m.set(28, Gui.item(Material.EMERALD, "§a+ Anadir confiable", "§7Puede construir aqui aunque haya proteccion"), e -> pl.prompts().ask(p, "Nombre del jugador", n -> {
                r.trusted.add(n.toLowerCase());
                save();
                region(p, r);
            }));
            if (!r.whole) m.set(29, Gui.item(Material.ENDER_PEARL, "§bIr a la zona"), e -> {
                org.bukkit.World w = Bukkit.getWorld(r.world);
                if (w != null) p.teleport(new Location(w, (r.x1 + r.x2) / 2.0 + 0.5, r.y2 + 1, (r.z1 + r.z2) / 2.0 + 0.5));
                p.closeInventory();
            });
            m.set(34, Gui.item(Material.TNT, "§c§lEliminar zona", "§7Shift+click para confirmar"), e -> {
                if (e.isShiftClick()) {
                    remove(r.name);
                    menu(p);
                } else p.sendMessage("§eMantén Shift y haz click para eliminar.");
            });
            m.set(40, Gui.item(Material.ARROW, "§7← Zonas"), e -> menu(p));
            m.fillEmpty();
        }).open(p);
    }
}
