package com.aetheria.buildersuite;

import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.stream.Stream;

/** Crea y administra dimensiones (mundos) con reglas propias. */
public final class Dimensions {
    public static final class VoidGen extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, 65, 0.5);
        }
    }

    static final class Dim {
        String name, type = "VOID", env = "NORMAL", owner = "";
        long seed = 0;
        boolean daylight = true, weather = true, mobs = true, fire = true, pvp = false, grief = true, keepInv = false;
        int time = -1, border = 0;
    }

    private static final String[] TYPES = {"VOID", "FLAT", "NORMAL", "LARGE", "AMPLIFIED"};
    private static final String[] ENVS = {"NORMAL", "NETHER", "THE_END"};

    private final BuilderSuite pl;
    private final Map<String, Dim> dims = new LinkedHashMap<>();
    private final File file;
    private final Map<UUID, String[]> wizard = new HashMap<>();

    Dimensions(BuilderSuite pl) {
        this.pl = pl;
        this.file = new File(pl.getDataFolder(), "dimensions.yml");
    }

    String worldName(Dim d) {
        return "dim_" + d.name;
    }

    // ---------- persistencia ----------
    void load() {
        dims.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection sec = y.getConfigurationSection("dims");
        if (sec == null) return;
        for (String k : sec.getKeys(false)) {
            ConfigurationSection c = sec.getConfigurationSection(k);
            Dim d = new Dim();
            d.name = k;
            d.type = c.getString("type", "VOID");
            d.env = c.getString("env", "NORMAL");
            d.owner = c.getString("owner", "");
            d.seed = c.getLong("seed", 0);
            d.daylight = c.getBoolean("daylight", true);
            d.weather = c.getBoolean("weather", true);
            d.mobs = c.getBoolean("mobs", true);
            d.fire = c.getBoolean("fire", true);
            d.pvp = c.getBoolean("pvp", false);
            d.grief = c.getBoolean("grief", true);
            d.keepInv = c.getBoolean("keepInv", false);
            d.time = c.getInt("time", -1);
            d.border = c.getInt("border", 0);
            dims.put(k, d);
            try {
                world(d, true);
            } catch (Exception ex) {
                pl.getLogger().warning("No se pudo cargar la dimension " + k + ": " + ex.getMessage());
            }
        }
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Dim d : dims.values()) {
            String b = "dims." + d.name + ".";
            y.set(b + "type", d.type);
            y.set(b + "env", d.env);
            y.set(b + "owner", d.owner);
            y.set(b + "seed", d.seed);
            y.set(b + "daylight", d.daylight);
            y.set(b + "weather", d.weather);
            y.set(b + "mobs", d.mobs);
            y.set(b + "fire", d.fire);
            y.set(b + "pvp", d.pvp);
            y.set(b + "grief", d.grief);
            y.set(b + "keepInv", d.keepInv);
            y.set(b + "time", d.time);
            y.set(b + "border", d.border);
        }
        try {
            pl.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException e) {
            pl.getLogger().warning("No se pudo guardar dimensions.yml: " + e.getMessage());
        }
    }

    // ---------- mundos ----------
    World world(Dim d, boolean create) {
        World w = Bukkit.getWorld(worldName(d));
        if (w == null && create) {
            WorldCreator wc = new WorldCreator(worldName(d));
            wc.environment(World.Environment.valueOf(d.env));
            if (d.seed != 0) wc.seed(d.seed);
            switch (d.type) {
                case "VOID" -> {
                    wc.generator(new VoidGen());
                    wc.generateStructures(false);
                }
                case "FLAT" -> {
                    wc.type(WorldType.FLAT);
                    wc.generateStructures(false);
                }
                case "LARGE" -> wc.type(WorldType.LARGE_BIOMES);
                case "AMPLIFIED" -> wc.type(WorldType.AMPLIFIED);
                default -> {
                }
            }
            w = wc.createWorld();
            if (w != null && d.type.equals("VOID")) {
                Material m = d.env.equals("NETHER") ? Material.NETHERRACK : d.env.equals("THE_END") ? Material.END_STONE : Material.STONE_BRICKS;
                for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) w.getBlockAt(x, 64, z).setType(m, false);
                w.setSpawnLocation(0, 65, 0);
            }
        }
        if (w != null) applyRules(d, w);
        return w;
    }

    void applyRules(Dim d, World w) {
        w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, d.daylight && d.time < 0);
        if (d.time >= 0) w.setTime(d.time);
        w.setGameRule(GameRule.DO_WEATHER_CYCLE, d.weather);
        if (!d.weather) {
            w.setStorm(false);
            w.setThundering(false);
        }
        w.setGameRule(GameRule.DO_MOB_SPAWNING, d.mobs);
        w.setGameRule(GameRule.DO_FIRE_TICK, d.fire);
        w.setGameRule(GameRule.MOB_GRIEFING, d.grief);
        w.setGameRule(GameRule.KEEP_INVENTORY, d.keepInv);
        w.setPVP(d.pvp);
        w.getWorldBorder().setSize(d.border > 0 ? d.border : 5.9999968E7);
        w.getWorldBorder().setCenter(0, 0);
    }

    private Dim fromWorld(World w) {
        for (Dim d : dims.values()) if (worldName(d).equals(w.getName())) return d;
        return null;
    }

    void create(Player p, String rawName, String type, String env) {
        String name = rawName.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
        if (name.isEmpty() || name.length() > 24) {
            p.sendMessage("§cNombre invalido (1-24 letras/numeros).");
            return;
        }
        if (dims.containsKey(name)) {
            p.sendMessage("§cYa existe una dimension con ese nombre.");
            return;
        }
        Dim d = new Dim();
        d.name = name;
        d.type = type;
        d.env = env;
        d.owner = p.getName();
        dims.put(name, d);
        p.sendMessage("§eCreando dimension '" + name + "'... (puede tardar unos segundos)");
        World w = world(d, true);
        if (w == null) {
            dims.remove(name);
            p.sendMessage("§cNo se pudo crear el mundo.");
            return;
        }
        save();
        p.teleport(w.getSpawnLocation().add(0.5, 0, 0.5));
        p.sendMessage("§aDimension '" + name + "' creada. Abre /dim para configurarla.");
    }

    void delete(Player p, Dim d) {
        World w = Bukkit.getWorld(worldName(d));
        if (w != null) {
            Location out = Bukkit.getWorlds().get(0).getSpawnLocation();
            for (Player q : new ArrayList<>(w.getPlayers())) q.teleport(out);
            Bukkit.unloadWorld(w, false);
        }
        dims.remove(d.name);
        save();
        File dir = new File(Bukkit.getWorldContainer(), worldName(d));
        if (dir.isDirectory()) {
            try (Stream<java.nio.file.Path> s = Files.walk(dir.toPath())) {
                s.sorted(Comparator.reverseOrder()).forEach(pa -> pa.toFile().delete());
            } catch (IOException ex) {
                p.sendMessage("§cNo se pudo borrar la carpeta: " + ex.getMessage());
            }
        }
        p.sendMessage("§aDimension '" + d.name + "' eliminada.");
    }

    // ---------- menus ----------
    private boolean canManage(Player p, Dim d) {
        return p.hasPermission("buildersuite.dim") || d.owner.equalsIgnoreCase(p.getName());
    }

    void menu(Player p) {
        new Gui.Menu("§9§lDimensiones", 6, m -> list(p, m)).open(p);
    }

    private Material icon(Dim d) {
        if (d.env.equals("NETHER")) return Material.NETHERRACK;
        if (d.env.equals("THE_END")) return Material.END_STONE;
        return switch (d.type) {
            case "VOID" -> Material.GLASS;
            case "FLAT" -> Material.SANDSTONE;
            default -> Material.GRASS_BLOCK;
        };
    }

    private void list(Player p, Gui.Menu m) {
        List<Dim> all = new ArrayList<>(dims.values());
        for (int i = 0; i < Math.min(all.size(), 36); i++) {
            Dim d = all.get(i);
            World w = Bukkit.getWorld(worldName(d));
            int on = w == null ? 0 : w.getPlayers().size();
            m.set(i, Gui.item(icon(d), "§b" + d.name, "§7Tipo: §f" + d.type + " §7| Entorno: §f" + d.env, "§7Dueno: §f" + (d.owner.isEmpty() ? "-" : d.owner), "§7Jugadores: §f" + on, "", "§aClick: §7ir", "§eClick derecho: §7configurar", "§cShift+click: §7eliminar"), e -> {
                if (e.isShiftClick() && canManage(p, d)) confirm(p, d);
                else if (e.isRightClick()) {
                    if (canManage(p, d)) settings(p, d);
                    else p.sendMessage("§cNo eres dueno de esta dimension.");
                } else {
                    World ww = world(d, true);
                    if (ww != null) p.teleport(ww.getSpawnLocation().add(0.5, 0, 0.5));
                    p.closeInventory();
                }
            });
        }
        if (all.isEmpty()) m.set(22, Gui.item(Material.BARRIER, "§7Aun no hay dimensiones", "§7Crea la primera abajo."), null);
        String[] w = wizard.computeIfAbsent(p.getUniqueId(), k -> new String[]{"VOID", "NORMAL"});
        m.set(47, Gui.item(Material.COMPASS, "§eTipo: §f" + w[0], "§7VOID = vacio con plataforma", "§7FLAT = plano, NORMAL = terreno", "§7LARGE / AMPLIFIED = biomas grandes / extremo", "§7Click para cambiar"), e -> {
            w[0] = TYPES[(Arrays.asList(TYPES).indexOf(w[0]) + 1) % TYPES.length];
            m.redraw();
        });
        m.set(48, Gui.item(Material.ENDER_EYE, "§eEntorno: §f" + w[1], "§7NORMAL / NETHER / THE_END", "§7Click para cambiar"), e -> {
            w[1] = ENVS[(Arrays.asList(ENVS).indexOf(w[1]) + 1) % ENVS.length];
            m.redraw();
        });
        m.set(49, Gui.item(Material.LIME_CONCRETE, "§a§l+ Crear dimension", "§7Tipo y entorno de arriba.", "§7Te pedira el nombre por chat."), e -> {
            if (!p.hasPermission("buildersuite.dim")) {
                p.sendMessage("§cNo tienes permiso para crear dimensiones.");
                return;
            }
            pl.prompts().ask(p, "Nombre de la dimension (letras, numeros, _ -)", n -> create(p, n, w[0], w[1]));
        });
        m.set(52, Gui.item(Material.ARROW, "§7← Menu principal"), e -> pl.hub(p));
        m.fillEmpty();
    }

    private void confirm(Player p, Dim d) {
        new Gui.Menu("§c¿Borrar '" + d.name + "'?", 3, m -> {
            m.set(11, Gui.item(Material.RED_CONCRETE, "§c§lSI, borrar para siempre", "§7Elimina el mundo y su carpeta.", "§7NO se puede deshacer."), e -> {
                p.closeInventory();
                delete(p, d);
            });
            m.set(15, Gui.item(Material.LIME_CONCRETE, "§aNo, volver"), e -> menu(p));
            m.fillEmpty();
        }).open(p);
    }

    private void settings(Player p, Dim d) {
        new Gui.Menu("§9Reglas: §f" + d.name, 5, m -> draw(p, d, m)).open(p);
    }

    private void draw(Player p, Dim d, Gui.Menu m) {
        World w = Bukkit.getWorld(worldName(d));
        Runnable re = () -> {
            save();
            if (w != null) applyRules(d, w);
            m.redraw();
        };
        m.set(10, Gui.toggle(d.daylight, "Ciclo dia/noche"), e -> {
            d.daylight = !d.daylight;
            if (d.daylight) d.time = -1;
            re.run();
        });
        m.set(11, Gui.toggle(d.weather, "Clima cambiante", "§7Apagado = siempre despejado"), e -> {
            d.weather = !d.weather;
            re.run();
        });
        m.set(12, Gui.toggle(d.mobs, "Aparicion de mobs"), e -> {
            d.mobs = !d.mobs;
            re.run();
        });
        m.set(13, Gui.toggle(d.fire, "Propagacion de fuego"), e -> {
            d.fire = !d.fire;
            re.run();
        });
        m.set(14, Gui.toggle(d.pvp, "PvP"), e -> {
            d.pvp = !d.pvp;
            re.run();
        });
        m.set(15, Gui.toggle(d.grief, "Mobs destruyen bloques", "§7Creepers, endermans..."), e -> {
            d.grief = !d.grief;
            re.run();
        });
        m.set(16, Gui.toggle(d.keepInv, "Conservar inventario al morir"), e -> {
            d.keepInv = !d.keepInv;
            re.run();
        });
        m.set(19, Gui.item(Material.CLOCK, "§eHora fija: §f" + (d.time < 0 ? "libre" : d.time), "§7Click: cambia entre libre / dia / tarde / noche"), e -> {
            d.time = d.time < 0 ? 6000 : d.time == 6000 ? 12500 : d.time == 12500 ? 18000 : -1;
            d.daylight = d.time < 0;
            re.run();
        });
        m.set(21, Gui.item(Material.RED_CONCRETE, "§c-100 borde"), e -> {
            d.border = Math.max(0, (d.border == 0 ? 1000 : d.border) - 100);
            re.run();
        });
        m.set(22, Gui.item(Material.BARRIER, "§eBorde: §f" + (d.border == 0 ? "sin limite" : d.border + " bloques"), "§7Click: quitar limite"), e -> {
            d.border = 0;
            re.run();
        });
        m.set(23, Gui.item(Material.LIME_CONCRETE, "§a+100 borde"), e -> {
            d.border = (d.border == 0 ? 100 : d.border) + 100;
            re.run();
        });
        m.set(30, Gui.item(Material.ENDER_PEARL, "§aIr a la dimension"), e -> {
            World ww = world(d, true);
            if (ww != null) p.teleport(ww.getSpawnLocation().add(0.5, 0, 0.5));
            p.closeInventory();
        });
        m.set(31, Gui.item(Material.RED_BED, "§bFijar spawn aqui", "§7Debes estar dentro de la dimension"), e -> {
            if (w != null && p.getWorld().equals(w)) {
                w.setSpawnLocation(p.getLocation());
                p.sendMessage("§aSpawn fijado.");
            } else p.sendMessage("§cEntra primero a la dimension.");
        });
        m.set(32, Gui.item(Material.PLAYER_HEAD, "§dDueno: §f" + (d.owner.isEmpty() ? "-" : d.owner), "§7Click: cambiar dueno (por chat)"), e -> {
            if (!p.hasPermission("buildersuite.dim")) return;
            pl.prompts().ask(p, "Nombre del nuevo dueno", n -> {
                d.owner = n;
                save();
                settings(p, d);
            });
        });
        m.set(40, Gui.item(Material.ARROW, "§7← Dimensiones"), e -> menu(p));
        m.fillEmpty();
    }

    Collection<Dim> all() {
        return dims.values();
    }
}
