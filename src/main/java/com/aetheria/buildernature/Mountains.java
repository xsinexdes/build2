package com.aetheria.buildernature;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

/** Generador de montanas: formas, crestas, estratos y texturas por altura y pendiente. */
public final class Mountains {
    enum Shape {
        CONE("Pico", Material.SNOW_BLOCK, "Cono afilado"), MASSIF("Macizo", Material.STONE, "Montana ancha con hombros"),
        RANGE("Cordillera", Material.COBBLESTONE, "Alargada con varias crestas"), MESA("Meseta", Material.TERRACOTTA, "Cima plana con paredes"),
        VOLCANO("Volcan", Material.MAGMA_BLOCK, "Con crater en la cima");
        final String label;
        final Material icon;
        final String desc;

        Shape(String l, Material i, String d) {
            label = l;
            icon = i;
            desc = d;
        }
    }

    enum Style {
        ALPINE("Alpina", Material.SPRUCE_LOG, "Pasto, roca y nieve en la cima"), SNOW("Nevada", Material.SNOW_BLOCK, "Casi todo nieve y hielo"),
        DESERT("Desierto / mesa", Material.RED_SAND, "Arena y estratos de terracota"), VOLCANIC("Volcanica", Material.BLACKSTONE, "Roca negra y magma"),
        FOREST("Bosque", Material.MOSS_BLOCK, "Musgo, pasto y roca humeda");
        final String label;
        final Material icon;
        final String desc;

        Style(String l, Material i, String d) {
            label = l;
            icon = i;
            desc = d;
        }
    }

    static final class St {
        Shape shape = Shape.MASSIF;
        Style style = Style.ALPINE;
        int radius = 40, height = 45, rough = 60, ridge = 50, snow = 62, trees = 3, angle = 0;
        long seed = new Random().nextLong();
    }

    private static final Material[] BANDS = {Material.TERRACOTTA, Material.ORANGE_TERRACOTTA, Material.YELLOW_TERRACOTTA, Material.TERRACOTTA, Material.WHITE_TERRACOTTA,
            Material.RED_TERRACOTTA, Material.BROWN_TERRACOTTA, Material.ORANGE_TERRACOTTA};

    private final BuilderNature pl;
    private final Map<UUID, St> states = new HashMap<>();
    private final Set<UUID> busy = new HashSet<>();

    Mountains(BuilderNature pl) {
        this.pl = pl;
    }

    St st(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> new St());
    }

    // ---------- matematicas ----------
    private static double prof(double d, Shape sh) {
        if (d >= 1) return 0;
        switch (sh) {
            case CONE:
                return Math.pow(1 - d, 1.25);
            case MESA: {
                double t = Math.min(1, (1 - d) * 2.4);
                return t * t * (3 - 2 * t);
            }
            case VOLCANO: {
                double p = Math.pow(1 - d, 1.35);
                if (d < 0.2) p *= 0.7 + 0.3 * (d / 0.2);
                return p;
            }
            case RANGE:
                return Math.pow(1 - d, 1.1);
            default: {
                double t = 1 - d * d;
                return t * t;
            }
        }
    }

    private static Material pick(Material[] m, double[] w, double q) {
        double tot = 0;
        for (double x : w) tot += x;
        double t = Math.max(0, Math.min(0.999999, q)) * tot;
        for (int i = 0; i < w.length; i++) {
            t -= w[i];
            if (t < 0) return m[i];
        }
        return m[m.length - 1];
    }

    private Material rock(Style st, int x, int y, int z, long seed) {
        double q = Math.max(0, Math.min(0.999, (Noise.fbm(x * 0.16, y * 0.16, z * 0.16, seed + 11) - 0.25) / 0.5));
        return switch (st) {
            case DESERT -> {
                double n = Noise.fbm(x * 0.02, 0, z * 0.02, seed + 3);
                int i = Math.floorMod((int) Math.floor(y * 0.45 + n * 5), BANDS.length);
                yield BANDS[i];
            }
            case VOLCANIC -> pick(new Material[]{Material.DEEPSLATE, Material.BLACKSTONE, Material.BASALT, Material.TUFF, Material.MAGMA_BLOCK}, new double[]{4, 4, 3, 1, 0.35}, q);
            case FOREST -> pick(new Material[]{Material.STONE, Material.MOSSY_COBBLESTONE, Material.ANDESITE, Material.MOSS_BLOCK, Material.COBBLESTONE}, new double[]{4, 2, 3, 1.5, 1}, q);
            case SNOW -> pick(new Material[]{Material.STONE, Material.ANDESITE, Material.PACKED_ICE, Material.CALCITE}, new double[]{4, 3, 1.5, 1}, q);
            default -> pick(new Material[]{Material.STONE, Material.ANDESITE, Material.COBBLESTONE, Material.TUFF, Material.GRANITE}, new double[]{5, 3, 1.5, 1, 0.7}, q);
        };
    }

    private Material soilTop(Style st, double nq) {
        return switch (st) {
            case DESERT -> nq > 0.8 ? Material.SMOOTH_SANDSTONE : Material.SAND;
            case VOLCANIC -> nq > 0.5 ? Material.BLACKSTONE : Material.BASALT;
            case SNOW -> nq > 0.9 ? Material.PACKED_ICE : Material.SNOW_BLOCK;
            case FOREST -> nq > 0.7 ? Material.MOSS_BLOCK : nq > 0.5 ? Material.PODZOL : Material.GRASS_BLOCK;
            default -> nq > 0.85 ? Material.MOSS_BLOCK : nq > 0.72 ? Material.COARSE_DIRT : Material.GRASS_BLOCK;
        };
    }

    private Material soilSub(Style st) {
        return switch (st) {
            case DESERT -> Material.SANDSTONE;
            case VOLCANIC -> Material.BASALT;
            case SNOW -> Material.SNOW_BLOCK;
            default -> Material.DIRT;
        };
    }

    private Material surfaceBlock(St s, int y, int x, int z, double hf, int slope, int depth, double nq) {
        boolean snowy = s.style == Style.ALPINE || s.style == Style.SNOW;
        double snowLine = s.style == Style.SNOW ? 0.12 : s.snow / 100.0;
        boolean snowHere = snowy && hf > snowLine + (nq - 0.5) * 0.25 && slope <= 4;
        boolean rockHere = slope >= 3 || (slope == 2 && nq > 0.55) || hf > 0.84 || s.style == Style.DESERT && slope >= 2;
        if (depth == 0) {
            if (snowHere && !(rockHere && slope >= 4)) return nq > 0.93 ? Material.PACKED_ICE : Material.SNOW_BLOCK;
            if (rockHere) return rock(s.style, x, y, z, s.seed);
            return soilTop(s.style, nq);
        }
        if (depth <= 2) {
            if (snowHere && depth == 1 && !rockHere) return Material.SNOW_BLOCK;
            if (rockHere || snowHere) return rock(s.style, x, y, z, s.seed);
            return soilSub(s.style);
        }
        return rock(s.style, x, y, z, s.seed);
    }

    // ---------- generar ----------
    void generate(Player p, Block c) {
        if (!busy.add(p.getUniqueId())) {
            p.sendMessage("§cYa estas generando una montana, espera a que termine.");
            return;
        }
        St s = new St();
        St o = st(p);
        s.shape = o.shape;
        s.style = o.style;
        s.radius = Math.min(o.radius, pl.getConfig().getInt("max-radius-mountain", 120));
        s.height = o.height;
        s.rough = o.rough;
        s.ridge = o.ridge;
        s.snow = o.snow;
        s.trees = o.trees;
        s.angle = o.angle;
        s.seed = o.seed;
        World w = c.getWorld();
        int cx = c.getX(), cz = c.getZ(), y0 = c.getY();
        boolean range = s.shape == Shape.RANGE;
        double rx = s.radius * (range ? 1.8 : 1.0), rz = s.radius * (range ? 0.8 : 1.0);
        int E = (int) Math.ceil(Math.max(rx, rz)) + 2, W = 2 * E + 1;
        double ca = Math.cos(Math.toRadians(s.angle)), sa = Math.sin(Math.toRadians(s.angle));
        Edit ed = new Edit(b -> pl.allowed(p, b.getLocation(), "BREAK"), pl.getConfig().getInt("max-blocks-mountain", 2000000));
        int[] top = new int[W * W], ex = new int[W * W];
        Arrays.fill(top, Integer.MIN_VALUE);
        double rough = s.rough / 100.0, ridge = s.ridge / 100.0;
        int minY = w.getMinHeight(), maxY = w.getMaxHeight() - 2;
        p.sendMessage("§eGenerando montana (" + W + "x" + W + ")... puede tardar unos segundos.");
        new BukkitRunnable() {
            int phase = 0, idx = 0;
            int[] cols;

            @Override
            public void run() {
                try {
                    if (!p.isOnline()) {
                        finish(false);
                        return;
                    }
                    long end = System.nanoTime() + 35_000_000L;
                    if (phase == 0) {
                        while (idx < W * W && System.nanoTime() < end) {
                            int i = idx++;
                            int x = cx - E + i % W, z = cz - E + i / W;
                            double lx = x - cx, lz = z - cz;
                            double u = (lx * ca + lz * sa) / rx, v = (-lx * sa + lz * ca) / rz;
                            double d = Math.hypot(u, v);
                            int sEx = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                            if (sEx < y0 - 24) sEx = y0 - 24;
                            ex[i] = sEx;
                            if (d >= 1) continue;
                            double pr = prof(d, s.shape);
                            double n = Noise.fbm(x * 0.035, 0, z * 0.035, s.seed);
                            double r = 1 - Math.abs(2 * Noise.fbm(x * 0.06, 0, z * 0.06, s.seed + 99) - 1);
                            r = Math.pow(r, 1.4);
                            double mix = n * (1 - ridge) + r * ridge;
                            double f = Noise.fbm(x * 0.18, 0, z * 0.18, s.seed + 5);
                            double h = s.height * pr * (1 - rough + rough * (0.35 + 1.3 * mix)) + (f - 0.5) * 3 * rough * pr;
                            int t = y0 + (int) Math.round(Math.max(0, h));
                            if (t > sEx) top[i] = Math.min(maxY, t);
                        }
                        if (idx >= W * W) {
                            phase = 1;
                            idx = 0;
                            List<Integer> list = new ArrayList<>();
                            for (int i = 0; i < W * W; i++) if (top[i] != Integer.MIN_VALUE) list.add(i);
                            cols = list.stream().mapToInt(Integer::intValue).toArray();
                            if (cols.length == 0) {
                                p.sendMessage("§cNo se genero nada (el terreno ya es mas alto que la montana).");
                                finish(false);
                            }
                        }
                        return;
                    }
                    if (phase == 1) {
                        while (idx < cols.length && System.nanoTime() < end && !ed.full) {
                            int i = cols[idx++];
                            int x = cx - E + i % W, z = cz - E + i / W, t = top[i];
                            int slope = 0;
                            int[] nb = {i - 1, i + 1, i - W, i + W};
                            for (int q : nb) {
                                int tq = (q >= 0 && q < W * W) ? (top[q] != Integer.MIN_VALUE ? top[q] : ex[q]) : t;
                                slope = Math.max(slope, Math.abs(tq - t));
                            }
                            double nq = Noise.fbm(x * 0.2, 0, z * 0.2, s.seed + 21);
                            double hf = Math.max(0, Math.min(1, (t - y0) / (double) Math.max(1, s.height)));
                            int from = Math.max(minY, Math.max(ex[i], y0 - 24));
                            for (int y = from; y <= t; y++) {
                                if (y < minY) continue;
                                Block b = w.getBlockAt(x, y, z);
                                Material m = surfaceBlock(s, y, x, z, hf, slope, t - y, nq);
                                ed.set(b, m);
                            }
                            Block above = w.getBlockAt(x, t + 1, z);
                            if (!above.getType().isAir() && !above.getType().isSolid() && above.getType() != Material.WATER) ed.set(above, Material.AIR);
                        }
                        if (System.nanoTime() >= end) {
                            int pct = (int) (100.0 * idx / cols.length);
                            p.sendActionBar(Gui.txt("§eGenerando montana... §f" + pct + "%"));
                        }
                        if (idx >= cols.length || ed.full) {
                            phase = 2;
                        }
                        return;
                    }
                    // fase 2: arboles y fin
                    if (s.trees > 0 && (s.style == Style.ALPINE || s.style == Style.FOREST)) {
                        Random rnd = new Random(s.seed);
                        Trees.Kind kind = s.style == Style.ALPINE ? Trees.Kind.SPRUCE : Trees.Kind.MIXED;
                        int tries = Math.max(1, (int) Math.round(cols.length * s.trees * 0.004));
                        List<int[]> done = new ArrayList<>();
                        for (int k = 0; k < tries; k++) {
                            int i = cols[rnd.nextInt(cols.length)];
                            int x = cx - E + i % W, z = cz - E + i / W, t = top[i];
                            double hf = (t - y0) / (double) Math.max(1, s.height);
                            if (hf > 0.5) continue;
                            boolean near = false;
                            for (int[] q : done) if ((q[0] - x) * (q[0] - x) + (q[1] - z) * (q[1] - z) < 12) near = true;
                            if (near) continue;
                            int slope = 0;
                            for (int q : new int[]{i - 1, i + 1, i - W, i + W}) if (q >= 0 && q < W * W && top[q] != Integer.MIN_VALUE) slope = Math.max(slope, Math.abs(top[q] - t));
                            if (slope > 1) continue;
                            Material g = w.getBlockAt(x, t, z).getType();
                            if (g != Material.GRASS_BLOCK && g != Material.PODZOL && g != Material.MOSS_BLOCK) continue;
                            Trees.tree(w, ed, kind, x, t + 1, z, rnd);
                            done.add(new int[]{x, z});
                        }
                    }
                    pl.undo().push(p, ed);
                    p.sendMessage("§aMontana lista: " + ed.size() + " bloques." + (ed.full ? " §c(se alcanzo el limite de bloques; reduce radio o altura)" : "") + (ed.denied > 0 ? " §c" + ed.denied + " bloques protegidos." : "") + " §7Deshacer: /bundo");
                    finish(true);
                } catch (Throwable ex) {
                    pl.getLogger().warning("Error generando montana: " + ex);
                    p.sendMessage("§cError al generar: " + ex.getMessage());
                    pl.undo().push(p, ed);
                    finish(false);
                }
            }

            void finish(boolean ok) {
                busy.remove(p.getUniqueId());
                cancel();
            }
        }.runTaskTimer(pl, 1L, 1L);
    }

    void preview(Player p, Block c) {
        St s = st(p);
        double r = Math.min(s.radius, pl.getConfig().getInt("max-radius-mountain", 120));
        boolean range = s.shape == Shape.RANGE;
        double rx = r * (range ? 1.8 : 1), rz = r * (range ? 0.8 : 1);
        double ca = Math.cos(Math.toRadians(s.angle)), sa = Math.sin(Math.toRadians(s.angle));
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t++ > 12 || !p.isOnline()) {
                    cancel();
                    return;
                }
                int steps = (int) Math.min(240, Math.max(60, r * 3));
                for (int i = 0; i < steps; i++) {
                    double a = i * Math.PI * 2 / steps;
                    double u = Math.cos(a) * rx, v = Math.sin(a) * rz;
                    double x = c.getX() + 0.5 + u * ca - v * sa, z = c.getZ() + 0.5 + u * sa + v * ca;
                    p.spawnParticle(Particle.HAPPY_VILLAGER, x, c.getY() + 1.2, z, 1, 0, 0, 0, 0);
                }
            }
        }.runTaskTimer(pl, 0L, 10L);
        p.sendActionBar(Gui.txt("§aPrevisualizacion: base de la montana (" + (int) (rx * 2) + " x " + (int) (rz * 2) + ")"));
    }

    // ---------- menu ----------
    void menu(Player p) {
        new Gui.Menu("§6§lMountainForge §8- Montanas", 6, m -> draw(p, m)).open(p);
    }

    private void draw(Player p, Gui.Menu m) {
        St s = st(p);
        m.set(4, Gui.item(Material.SPYGLASS, "§6§lForma", "§7Como es el contorno."), null);
        int i = 0;
        for (Shape sh : Shape.values()) {
            ItemStack it = Gui.item(sh.icon, (sh == s.shape ? "§a▶ " : "§f") + sh.label, "§7" + sh.desc);
            m.set(9 + i++, sh == s.shape ? Gui.glow(it) : it, e -> {
                s.shape = sh;
                m.redraw();
            });
        }
        m.set(13, Gui.item(Material.COMPASS, "§bAngulo: §f" + s.angle + "°", "§7Gira la cordillera / forma", "§7Click: +45°"), e -> {
            s.angle = (s.angle + 45) % 180;
            m.redraw();
        });
        i = 0;
        for (Style st : Style.values()) {
            ItemStack it = Gui.item(st.icon, (st == s.style ? "§a▶ " : "§f") + st.label, "§7" + st.desc);
            m.set(18 + i++, st == s.style ? Gui.glow(it) : it, e -> {
                s.style = st;
                m.redraw();
            });
        }
        int maxR = pl.getConfig().getInt("max-radius-mountain", 120);
        slider(m, 27, "Radio", s.radius, "bloques", -10, 10, 5, maxR, v -> s.radius = v, Material.SLIME_BALL);
        slider(m, 30, "Altura", s.height, "bloques", -10, 10, 8, 150, v -> s.height = v, Material.LADDER);
        slider(m, 36, "Rugosidad", s.rough, "%", -10, 10, 0, 100, v -> s.rough = v, Material.GRAVEL);
        slider(m, 39, "Crestas", s.ridge, "%", -10, 10, 0, 100, v -> s.ridge = v, Material.POINTED_DRIPSTONE);
        slider(m, 42, "Linea de nieve", s.snow, "% de altura", -5, 5, 10, 95, v -> s.snow = v, Material.SNOWBALL);
        m.set(45, Gui.item(Material.OAK_SAPLING, "§aArboles: §f" + (s.trees == 0 ? "ninguno" : s.trees), "§7Solo en estilo Alpina / Bosque", "§7Click izq +1, der -1"), e -> {
            s.trees = e.isRightClick() ? Math.max(0, s.trees - 1) : Math.min(6, s.trees + 1);
            m.redraw();
        });
        m.set(46, Gui.item(Material.REPEATER, "§dNueva semilla", "§7Misma configuracion, otro relieve"), e -> {
            s.seed = new Random().nextLong();
            p.sendMessage("§aSemilla nueva.");
        });
        m.set(47, Gui.item(Material.RECOVERY_COMPASS, "§eDeshacer §7(" + pl.undo().count(p) + ")"), e -> {
            int n = pl.undo().undo(p);
            p.sendMessage(n < 0 ? "§7Nada que deshacer." : "§aDeshechos " + n + " bloques.");
            m.redraw();
        });
        m.set(48, Gui.item(Material.ENDER_EYE, "§bPrevisualizar base", "§7Anillo de particulas donde miras"), e -> {
            Block b = p.getTargetBlockExact(150);
            if (b == null) {
                p.sendMessage("§cMira un bloque.");
                return;
            }
            p.closeInventory();
            preview(p, b);
        });
        m.set(49, Gui.item(Material.LIME_CONCRETE, "§a§l▶ GENERAR donde miro", "§7Se construye por partes para no", "§7trabar el servidor. Deshacer: /bundo"), e -> {
            Block b = p.getTargetBlockExact(150);
            if (b == null) {
                p.sendMessage("§cMira el bloque donde quieres la base.");
                return;
            }
            p.closeInventory();
            generate(p, b);
        });
        m.set(52, Gui.item(Material.ARROW, "§7← Menu principal"), e -> pl.hub(p));
        ItemStack wand = Wands.make(Material.SPYGLASS, "§6§lVarita de montanas", "mountain", "§7Click derecho: generar", "§7Click izq: previsualizar", "§7Shift+click derecho: menu");
        m.set(53, wand, e -> {
            p.getInventory().addItem(wand.clone());
            p.sendMessage("§aTienes la Varita de montanas.");
        });
        m.fillEmpty();
    }

    private void slider(Gui.Menu m, int slot, String name, int val, String unit, int dn, int up, int min, int max, java.util.function.IntConsumer set, Material ic) {
        m.set(slot, Gui.item(Material.RED_CONCRETE, "§c" + dn + " " + name), e -> {
            set.accept(Math.max(min, val + dn));
            m.redraw();
        });
        m.set(slot + 1, Gui.item(ic, "§e" + name + ": §f" + val + " " + unit), null);
        m.set(slot + 2, Gui.item(Material.LIME_CONCRETE, "§a+" + up + " " + name), e -> {
            set.accept(Math.min(max, val + up));
            m.redraw();
        });
    }
}
