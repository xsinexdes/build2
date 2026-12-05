package com.aetheria.buildersuite;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** Brocha de bloques con paletas, formas y modos (aleatorio / degradado / manchas). */
public final class BuilderKit {
    enum Shape {
        SPHERE("Esfera", Material.SLIME_BALL), DISC("Disco", Material.HEAVY_WEIGHTED_PRESSURE_PLATE),
        CUBE("Cubo", Material.COBBLESTONE), CYLINDER("Cilindro", Material.BARREL);
        final String label;
        final Material icon;

        Shape(String l, Material i) {
            label = l;
            icon = i;
        }
    }

    enum Mode {
        RANDOM("Aleatorio", Material.WHITE_CONCRETE_POWDER), GRADIENT("Degradado", Material.GRAY_CONCRETE), NOISE("Manchas naturales", Material.MOSS_BLOCK);
        final String label;
        final Material icon;

        Mode(String l, Material i) {
            label = l;
            icon = i;
        }
    }

    static final class St {
        String palette = "medieval";
        Shape shape = Shape.SPHERE;
        Mode mode = Mode.RANDOM;
        int radius = 5;
        boolean air = false, hollow = false;
        long seed = new Random().nextLong();
    }

    record Palette(List<Material> mats, double[] w) {
        Material pick(double q) {
            double tot = 0;
            for (double d : w) tot += d;
            double t = Math.max(0, Math.min(0.999999, q)) * tot;
            for (int i = 0; i < w.length; i++) {
                t -= w[i];
                if (t < 0) return mats.get(i);
            }
            return mats.get(mats.size() - 1);
        }
    }

    private final BuilderSuite pl;
    private final Map<UUID, St> states = new HashMap<>();

    BuilderKit(BuilderSuite pl) {
        this.pl = pl;
    }

    St st(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> {
            St s = new St();
            Set<String> n = names();
            if (!n.isEmpty() && !n.contains(s.palette)) s.palette = n.iterator().next();
            return s;
        });
    }

    Set<String> names() {
        ConfigurationSection c = pl.getConfig().getConfigurationSection("palettes");
        return c == null ? new LinkedHashSet<>() : new LinkedHashSet<>(c.getKeys(false));
    }

    Palette palette(String name) {
        List<String> raw = pl.getConfig().getStringList("palettes." + name);
        List<Material> mats = new ArrayList<>();
        List<Double> ws = new ArrayList<>();
        for (String s : raw) {
            String[] a = s.split(":");
            Material m = Material.matchMaterial(a[0].trim());
            if (m == null || !m.isBlock()) continue;
            double w = 1;
            if (a.length > 1) try {
                w = Double.parseDouble(a[1].trim());
            } catch (NumberFormatException ignored) {
            }
            mats.add(m);
            ws.add(w);
        }
        if (mats.isEmpty()) return null;
        double[] w = new double[ws.size()];
        for (int i = 0; i < w.length; i++) w[i] = ws.get(i);
        return new Palette(mats, w);
    }

    private Material icon(String name) {
        Palette p = palette(name);
        return p == null ? Material.BARRIER : p.mats().get(0);
    }

    // ---------- aplicar ----------
    void apply(Player p, Block c) {
        St s = st(p);
        Palette pal = palette(s.palette);
        if (pal == null) {
            p.sendMessage("§cLa paleta '" + s.palette + "' no tiene bloques validos.");
            return;
        }
        int r = Math.min(s.radius, pl.getConfig().getInt("max-radius", 40));
        Edit ed = new Edit(b -> pl.guard().allowed(p, b.getLocation(), "BREAK"), pl.getConfig().getInt("max-blocks-per-edit", 300000));
        Random rnd = new Random();
        double outer = (r + 0.5) * (r + 0.5), inner = Math.max(0, (r - 0.5)) * Math.max(0, (r - 0.5));
        int cy = c.getY(), cx = c.getX(), cz = c.getZ();
        for (int dx = -r; dx <= r; dx++)
            for (int dy = -r; dy <= r; dy++)
                for (int dz = -r; dz <= r; dz++) {
                    if (s.shape == Shape.DISC && dy != 0) continue;
                    double h2 = dx * dx + dz * dz, d2 = h2 + dy * dy;
                    boolean in, shell;
                    switch (s.shape) {
                        case SPHERE -> {
                            in = d2 <= outer;
                            shell = d2 >= inner;
                        }
                        case DISC -> {
                            in = h2 <= outer;
                            shell = h2 >= inner;
                        }
                        case CYLINDER -> {
                            in = h2 <= outer;
                            shell = h2 >= inner || Math.abs(dy) == r;
                        }
                        default -> {
                            in = true;
                            shell = Math.abs(dx) == r || Math.abs(dy) == r || Math.abs(dz) == r;
                        }
                    }
                    if (!in || (s.hollow && !shell)) continue;
                    Block b = c.getWorld().getBlockAt(cx + dx, cy + dy, cz + dz);
                    if (!s.air && b.getType().isAir()) continue;
                    Material m;
                    switch (s.mode) {
                        case GRADIENT -> {
                            double t = s.shape == Shape.DISC ? (dx + r) / (2.0 * r) : (dy + r) / (2.0 * r);
                            double j = Noise.value(b.getX() * 0.7, b.getY() * 0.7, b.getZ() * 0.7, s.seed) - 0.5;
                            int n = pal.mats().size();
                            int i = (int) Math.floor(t * n + j * 0.9);
                            m = pal.mats().get(Math.max(0, Math.min(n - 1, i)));
                        }
                        case NOISE -> {
                            double v = Noise.fbm(b.getX() * 0.22, b.getY() * 0.22, b.getZ() * 0.22, s.seed);
                            m = pal.pick((v - 0.25) / 0.5);
                        }
                        default -> m = pal.pick(rnd.nextDouble());
                    }
                    ed.set(b, m);
                }
        pl.undo().push(p, ed);
        p.sendActionBar(Gui.txt("§a" + ed.size() + " bloques §7(deshacer: /bundo)" + (ed.denied > 0 ? " §c" + ed.denied + " protegidos" : "") + (ed.full ? " §c¡limite!" : "")));
    }

    // ---------- menu ----------
    void menu(Player p) {
        new Gui.Menu("§5§lBuilderKit §8- Brocha", 6, m -> draw(p, m)).open(p);
    }

    private void draw(Player p, Gui.Menu m) {
        St s = st(p);
        List<String> names = new ArrayList<>(names());
        m.set(4, Gui.item(Material.PAINTING, "§d§lPaletas", "§7Elige la mezcla de bloques."), null);
        for (int i = 0; i < Math.min(names.size(), 18); i++) {
            String n = names.get(i);
            Palette pal = palette(n);
            List<String> lore = new ArrayList<>();
            if (pal != null) for (int k = 0; k < Math.min(5, pal.mats().size()); k++)
                lore.add("§7• " + pal.mats().get(k).name().toLowerCase() + " §8x" + (int) pal.w()[k]);
            ItemStack it = Gui.item(icon(n), "§f" + n.replace('_', ' '), lore.toArray(new String[0]));
            if (n.equals(s.palette)) it = Gui.glow(Gui.item(icon(n), "§a▶ " + n.replace('_', ' '), lore.toArray(new String[0])));
            int slot = 9 + i;
            m.set(slot, it, e -> {
                s.palette = n;
                m.redraw();
            });
        }
        int row = 27;
        int i = 0;
        for (Shape sh : Shape.values()) {
            ItemStack it = Gui.item(sh.icon, (sh == s.shape ? "§a▶ " : "§f") + sh.label, "§7Forma de la brocha");
            m.set(row + i++, sh == s.shape ? Gui.glow(it) : it, e -> {
                s.shape = sh;
                m.redraw();
            });
        }
        i = 0;
        for (Mode md : Mode.values()) {
            Material ic = md == Mode.RANDOM ? Material.WHITE_CONCRETE_POWDER : md.icon;
            String d = md == Mode.RANDOM ? "§7Cada bloque al azar segun pesos" : md == Mode.GRADIENT ? "§7De abajo hacia arriba en el orden de la paleta" : "§7Zonas de un mismo bloque, como la naturaleza";
            ItemStack it = Gui.item(ic, (md == s.mode ? "§a▶ " : "§f") + md.label, d);
            m.set(row + 5 + i++, md == s.mode ? Gui.glow(it) : it, e -> {
                s.mode = md;
                m.redraw();
            });
        }
        int max = pl.getConfig().getInt("max-radius", 40);
        m.set(45, Gui.item(Material.RED_CONCRETE, "§c-5 radio"), e -> {
            s.radius = Math.max(1, s.radius - 5);
            m.redraw();
        });
        m.set(46, Gui.item(Material.ORANGE_CONCRETE, "§6-1 radio"), e -> {
            s.radius = Math.max(1, s.radius - 1);
            m.redraw();
        });
        m.set(47, Gui.item(Material.SLIME_BALL, "§eRadio: §f" + s.radius, "§7Maximo " + max), null);
        m.set(48, Gui.item(Material.LIME_CONCRETE, "§a+1 radio"), e -> {
            s.radius = Math.min(max, s.radius + 1);
            m.redraw();
        });
        m.set(49, Gui.item(Material.GREEN_CONCRETE, "§2+5 radio"), e -> {
            s.radius = Math.min(max, s.radius + 5);
            m.redraw();
        });
        m.set(38, Gui.toggle(s.air, "Rellenar aire", "§7Tambien coloca bloques donde no hay nada"), e -> {
            s.air = !s.air;
            m.redraw();
        });
        m.set(39, Gui.toggle(s.hollow, "Hueco", "§7Solo la cascara de la forma"), e -> {
            s.hollow = !s.hollow;
            m.redraw();
        });
        m.set(40, Gui.item(Material.CHEST, "§bPaleta desde mi hotbar", "§7Crea una paleta con los bloques", "§7que llevas en la barra rapida.", "§7(cantidad = peso)"), e -> {
            p.closeInventory();
            pl.prompts().ask(p, "Nombre de la nueva paleta", name -> hotbarPalette(p, name));
        });
        m.set(41, Gui.item(Material.RECOVERY_COMPASS, "§eDeshacer §7(" + pl.undo().count(p) + ")", "§7Revierte la ultima pincelada"), e -> {
            int n = pl.undo().undo(p);
            p.sendMessage(n < 0 ? "§7Nada que deshacer." : "§aDeshechos " + n + " bloques.");
            m.redraw();
        });
        m.set(52, Gui.item(Material.ARROW, "§7← Menu principal"), e -> pl.hub(p));
        m.set(53, Wands.make(Material.BLAZE_ROD, "§d§lBrocha §7(BuilderKit)", "brush", "§7Click derecho: pintar", "§7Shift+click derecho: menu"), e -> {
            p.getInventory().addItem(Wands.make(Material.BLAZE_ROD, "§d§lBrocha §7(BuilderKit)", "brush", "§7Click derecho: pintar", "§7Shift+click derecho: menu"));
            p.sendMessage("§aTienes la Brocha. Click derecho para pintar, Shift+click derecho para el menu.");
        });
        m.fillEmpty();
    }

    private void hotbarPalette(Player p, String raw) {
        String name = raw.toLowerCase().replaceAll("[^a-z0-9_]", "_");
        if (name.isEmpty()) return;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            ItemStack it = p.getInventory().getItem(i);
            if (it != null && it.getType().isBlock() && !it.getType().isAir()) out.add(it.getType().name() + ":" + Math.max(1, Math.min(10, it.getAmount())));
        }
        if (out.isEmpty()) {
            p.sendMessage("§cNo llevas bloques en la hotbar.");
            return;
        }
        pl.getConfig().set("palettes." + name, out);
        pl.saveConfig();
        st(p).palette = name;
        p.sendMessage("§aPaleta '" + name + "' creada con " + out.size() + " bloques.");
        menu(p);
    }
}
