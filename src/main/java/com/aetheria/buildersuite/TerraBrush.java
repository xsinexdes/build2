package com.aetheria.buildersuite;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** Esculpe terreno y esparce arboles, rocas y plantas. Click derecho = aplicar, click izquierdo = invertir. */
public final class TerraBrush {
    enum TMode {
        HILL("Colina / hoyo", Material.GRASS_BLOCK, "Levanta una colina natural (izq: hoyo)"),
        RAISE("Subir", Material.DIRT, "Sube el terreno (izq: baja)"),
        LOWER("Bajar", Material.IRON_SHOVEL, "Baja el terreno (izq: sube)"),
        SMOOTH("Suavizar", Material.SNOW, "Alisa el terreno"),
        FLATTEN("Aplanar", Material.SMOOTH_STONE_SLAB, "Nivela a la altura donde haces click"),
        ERODE("Erosionar", Material.GRAVEL, "Desgasta picos y bordes"),
        TREES("Arboles", Material.OAK_SAPLING, "Esparce arboles"),
        ROCKS("Rocas", Material.COBBLESTONE, "Esparce rocas"),
        PLANTS("Plantas y flores", Material.POPPY, "Cubre de hierba y flores");
        final String label;
        final Material icon;
        final String desc;

        TMode(String l, Material i, String d) {
            label = l;
            icon = i;
            desc = d;
        }
    }

    enum Tree {OAK, BIRCH, SPRUCE, MIXED, DEAD}

    static final class St {
        TMode mode = TMode.HILL;
        int radius = 10, strength = 3, density = 4;
        Tree tree = Tree.MIXED;
        long seed = new Random().nextLong();
    }

    private final BuilderSuite pl;
    private final Map<UUID, St> states = new HashMap<>();

    TerraBrush(BuilderSuite pl) {
        this.pl = pl;
    }

    St st(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> new St());
    }

    // ---------- utilidades de terreno ----------
    private boolean ground(Material m) {
        return m.isSolid() && !Tag.LEAVES.isTagged(m) && !Tag.LOGS.isTagged(m);
    }

    private int surface(World w, int x, int z, int hint) {
        int top = Math.min(w.getMaxHeight() - 1, hint + 40), min = Math.max(w.getMinHeight(), hint - 60);
        for (int y = top; y >= min; y--) if (ground(w.getBlockAt(x, y, z).getType())) return y;
        return min - 1;
    }

    private static double fall(double d, double r) {
        double t = Math.max(0, 1 - d / r);
        return t * t * (3 - 2 * t);
    }

    private void setColumn(World w, Edit ed, int x, int z, int s, int s2) {
        if (s2 == s) return;
        Block top = w.getBlockAt(x, s, z);
        Material tm = top.getType();
        Material under = (tm == Material.GRASS_BLOCK || tm == Material.PODZOL || tm == Material.MYCELIUM || tm == Material.DIRT_PATH) ? Material.DIRT : tm;
        if (s2 > s) {
            if (under != tm) ed.set(top, under);
            for (int y = s + 1; y <= s2; y++) ed.set(w.getBlockAt(x, y, z), y == s2 ? tm : under);
            Block above = w.getBlockAt(x, s2 + 1, z);
            if (!above.getType().isAir() && !above.getType().isSolid() && above.getType() != Material.WATER) ed.set(above, Material.AIR);
        } else {
            for (int y = s; y > s2; y--) ed.set(w.getBlockAt(x, y, z), Material.AIR);
            Block nb = w.getBlockAt(x, s2, z);
            if (ground(nb.getType())) ed.set(nb, tm);
            for (int y = s + 1; y <= s + 3; y++) {
                Block a = w.getBlockAt(x, y, z);
                if (!a.getType().isAir() && !a.getType().isSolid() && a.getType() != Material.WATER) ed.set(a, Material.AIR);
            }
        }
    }

    // ---------- aplicar ----------
    void apply(Player p, Block c, boolean invert) {
        St s = st(p);
        int r = Math.min(s.radius, pl.getConfig().getInt("max-radius", 40));
        World w = c.getWorld();
        Edit ed = new Edit(b -> pl.guard().allowed(p, b.getLocation(), "BREAK"), pl.getConfig().getInt("max-blocks-per-edit", 300000));
        Random rnd = new Random();
        int cx = c.getX(), cz = c.getZ(), cy = c.getY();
        switch (s.mode) {
            case HILL, RAISE, LOWER, SMOOTH, FLATTEN, ERODE -> sculpt(w, ed, s, r, cx, cy, cz, invert);
            case TREES -> trees(w, ed, s, r, cx, cy, cz, rnd);
            case ROCKS -> rocks(w, ed, s, r, cx, cy, cz, rnd);
            case PLANTS -> plants(w, ed, s, r, cx, cy, cz, rnd);
        }
        pl.undo().push(p, ed);
        p.sendActionBar(Gui.txt("§a" + ed.size() + " bloques §7(deshacer: /bundo)" + (ed.denied > 0 ? " §c" + ed.denied + " protegidos" : "") + (ed.full ? " §c¡limite!" : "")));
    }

    private void sculpt(World w, Edit ed, St s, int r, int cx, int cy, int cz, boolean invert) {
        int n = 2 * r + 3;
        int[][] h = new int[n][n];
        for (int i = 0; i < n; i++)
            for (int j = 0; j < n; j++) h[i][j] = surface(w, cx - r - 1 + i, cz - r - 1 + j, cy);
        int ref = surface(w, cx, cz, cy);
        double amp = Math.min(60, r * 0.25 * s.strength);
        for (int i = 1; i < n - 1; i++)
            for (int j = 1; j < n - 1; j++) {
                int x = cx - r - 1 + i, z = cz - r - 1 + j;
                double d = Math.hypot(x - cx, z - cz);
                if (d > r) continue;
                double f = fall(d, r);
                int cur = h[i][j];
                if (cur < w.getMinHeight()) continue;
                int target = cur;
                switch (s.mode) {
                    case HILL -> {
                        double nz = 0.65 + 0.7 * Noise.fbm(x * 0.12, 0, z * 0.12, s.seed);
                        int dh = (int) Math.round(amp * f * nz);
                        target = invert ? cur - dh : cur + dh;
                    }
                    case RAISE, LOWER -> {
                        boolean up = (s.mode == TMode.RAISE) != invert;
                        int dh = (int) Math.round(s.strength * f + (f > 0.05 ? 0.3 : 0));
                        target = up ? cur + dh : cur - dh;
                    }
                    case SMOOTH, ERODE -> {
                        double sum = 0;
                        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) sum += h[i + a][j + b];
                        double avg = sum / 9.0;
                        double k = Math.min(1, f * (s.mode == TMode.ERODE ? 1.2 : 1.5));
                        double nv = cur + (avg - cur) * k;
                        if (s.mode == TMode.ERODE && cur > avg + 1) nv -= 1 * f;
                        target = (int) Math.round(nv);
                    }
                    case FLATTEN -> target = (int) Math.round(cur + (ref - cur) * Math.min(1, f * 1.6));
                    default -> {
                    }
                }
                target = Math.max(w.getMinHeight() + 1, Math.min(w.getMaxHeight() - 2, target));
                setColumn(w, ed, x, z, cur, target);
            }
    }

    private boolean soil(Material m) {
        return m == Material.GRASS_BLOCK || m == Material.DIRT || m == Material.PODZOL || m == Material.COARSE_DIRT || m == Material.MOSS_BLOCK || m == Material.ROOTED_DIRT;
    }

    private void trees(World w, Edit ed, St s, int r, int cx, int cy, int cz, Random rnd) {
        int tries = Math.max(1, (int) Math.round(Math.PI * r * r * s.density * 0.012));
        List<int[]> placed = new ArrayList<>();
        for (int t = 0; t < tries; t++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * r;
            int x = (int) Math.round(cx + Math.cos(a) * d), z = (int) Math.round(cz + Math.sin(a) * d);
            boolean near = false;
            for (int[] q : placed) if ((q[0] - x) * (q[0] - x) + (q[1] - z) * (q[1] - z) < 9) near = true;
            if (near) continue;
            int y = surface(w, x, z, cy);
            if (y < w.getMinHeight() || !soil(w.getBlockAt(x, y, z).getType())) continue;
            Tree kind = s.tree == Tree.MIXED ? new Tree[]{Tree.OAK, Tree.BIRCH, Tree.SPRUCE}[rnd.nextInt(3)] : s.tree;
            tree(w, ed, kind, x, y + 1, z, rnd);
            placed.add(new int[]{x, z});
        }
    }

    private void leaf(World w, Edit ed, int x, int y, int z, Material m) {
        Block b = w.getBlockAt(x, y, z);
        if (b.getType().isAir() || (!b.getType().isSolid() && b.getType() != Material.WATER)) ed.set(b, m);
    }

    void tree(World w, Edit ed, Tree k, int x, int y, int z, Random rnd) {
        Material log = k == Tree.BIRCH ? Material.BIRCH_LOG : k == Tree.SPRUCE ? Material.SPRUCE_LOG : k == Tree.DEAD ? Material.STRIPPED_OAK_LOG : Material.OAK_LOG;
        Material lv = k == Tree.BIRCH ? Material.BIRCH_LEAVES : k == Tree.SPRUCE ? Material.SPRUCE_LEAVES : Material.OAK_LEAVES;
        int h = k == Tree.SPRUCE ? 6 + rnd.nextInt(5) : k == Tree.DEAD ? 4 + rnd.nextInt(4) : 4 + rnd.nextInt(4);
        Block below = w.getBlockAt(x, y - 1, z);
        if (below.getType() == Material.GRASS_BLOCK) ed.set(below, Material.DIRT);
        if (k == Tree.SPRUCE) {
            for (int ly = 2; ly <= h + 1; ly++) {
                int rad = (int) Math.ceil((h + 1 - ly) * 0.38);
                if (ly % 2 == 1 && rad > 1) rad--;
                for (int dx = -rad; dx <= rad; dx++)
                    for (int dz = -rad; dz <= rad; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        if (dx * dx + dz * dz > rad * rad + 1) continue;
                        leaf(w, ed, x + dx, y + ly, z + dz, lv);
                    }
            }
            leaf(w, ed, x, y + h + 1, z, lv);
        } else if (k != Tree.DEAD) {
            for (int ly = h - 3; ly <= h + 1; ly++) {
                int rad = ly >= h ? 1 : 2;
                if (ly == h + 1) rad = 1;
                for (int dx = -rad; dx <= rad; dx++)
                    for (int dz = -rad; dz <= rad; dz++) {
                        if (dx == 0 && dz == 0 && ly <= h) continue;
                        if (Math.abs(dx) == rad && Math.abs(dz) == rad && (rnd.nextBoolean() || ly >= h)) continue;
                        leaf(w, ed, x + dx, y + ly, z + dz, lv);
                    }
            }
        }
        for (int i = 0; i < h; i++) ed.set(w.getBlockAt(x, y + i, z), log);
        if (k == Tree.DEAD) {
            for (int i = 0; i < 2; i++) {
                int bx = rnd.nextInt(3) - 1, bz = rnd.nextInt(3) - 1;
                if (bx != 0 || bz != 0) ed.set(w.getBlockAt(x + bx, y + h - 2 - i, z + bz), log);
            }
        }
    }

    private void rocks(World w, Edit ed, St s, int r, int cx, int cy, int cz, Random rnd) {
        int tries = Math.max(1, (int) Math.round(Math.PI * r * r * s.density * 0.006));
        Material[] mats = {Material.STONE, Material.COBBLESTONE, Material.ANDESITE, Material.MOSSY_COBBLESTONE, Material.TUFF};
        double[] wt = {4, 3, 3, 1.5, 1};
        double tot = 0;
        for (double d : wt) tot += d;
        for (int t = 0; t < tries; t++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * r;
            int x = (int) Math.round(cx + Math.cos(a) * d), z = (int) Math.round(cz + Math.sin(a) * d);
            int y = surface(w, x, z, cy);
            if (y < w.getMinHeight()) continue;
            double big = 1.5 + rnd.nextDouble() * Math.max(1.5, Math.min(5, r * 0.3));
            double ra = big, rb = big * (0.6 + rnd.nextDouble() * 0.5), rc = big * (0.8 + rnd.nextDouble() * 0.5);
            int ext = (int) Math.ceil(Math.max(ra, Math.max(rb, rc))) + 1;
            long seed = rnd.nextLong();
            int base = y + (int) Math.round(rb * 0.3);
            for (int dx = -ext; dx <= ext; dx++)
                for (int dy = -ext; dy <= ext; dy++)
                    for (int dz = -ext; dz <= ext; dz++) {
                        double nz = 0.8 + 0.4 * Noise.fbm((x + dx) * 0.5, (base + dy) * 0.5, (z + dz) * 0.5, seed);
                        double dd = (dx * dx) / (ra * ra) + (dy * dy) / (rb * rb) + (dz * dz) / (rc * rc);
                        if (dd * nz * nz > 1) continue;
                        double q = Noise.fbm((x + dx) * 0.35, (base + dy) * 0.35, (z + dz) * 0.35, seed + 7);
                        double tt = Math.max(0, Math.min(0.999, (q - 0.25) / 0.5)) * tot;
                        Material m = mats[mats.length - 1];
                        for (int i = 0; i < wt.length; i++) {
                            tt -= wt[i];
                            if (tt < 0) {
                                m = mats[i];
                                break;
                            }
                        }
                        ed.set(w.getBlockAt(x + dx, base + dy, z + dz), m);
                    }
        }
    }

    private void plants(World w, Edit ed, St s, int r, int cx, int cy, int cz, Random rnd) {
        Material[] mats = {Material.SHORT_GRASS, Material.FERN, Material.DANDELION, Material.POPPY, Material.CORNFLOWER, Material.AZURE_BLUET, Material.OXEYE_DAISY};
        double[] wt = {10, 2, 1, 1, 1, 1, 1};
        double tot = 18;
        double dens = Math.min(0.95, s.density * 0.09);
        for (int x = cx - r; x <= cx + r; x++)
            for (int z = cz - r; z <= cz + r; z++) {
                double d = Math.hypot(x - cx, z - cz);
                if (d > r || rnd.nextDouble() > dens * fall(d, r * 1.15)) continue;
                int y = surface(w, x, z, cy);
                if (y < w.getMinHeight()) continue;
                Block g = w.getBlockAt(x, y, z), up = w.getBlockAt(x, y + 1, z);
                if (!soil(g.getType()) || !up.getType().isAir()) continue;
                if (g.getType() == Material.DIRT) ed.set(g, Material.GRASS_BLOCK);
                double t = rnd.nextDouble() * tot;
                Material m = mats[0];
                for (int i = 0; i < wt.length; i++) {
                    t -= wt[i];
                    if (t < 0) {
                        m = mats[i];
                        break;
                    }
                }
                ed.set(up, m);
            }
    }

    // ---------- menu ----------
    void menu(Player p) {
        new Gui.Menu("§2§lTerraBrush §8- Terreno", 5, m -> draw(p, m)).open(p);
    }

    private void draw(Player p, Gui.Menu m) {
        St s = st(p);
        int i = 0;
        for (TMode md : TMode.values()) {
            ItemStack it = Gui.item(md.icon, (md == s.mode ? "§a▶ " : "§f") + md.label, "§7" + md.desc);
            m.set(9 + i++, md == s.mode ? Gui.glow(it) : it, e -> {
                s.mode = md;
                m.redraw();
            });
        }
        int max = pl.getConfig().getInt("max-radius", 40);
        m.set(27, Gui.item(Material.RED_CONCRETE, "§c-5 radio"), e -> {
            s.radius = Math.max(1, s.radius - 5);
            m.redraw();
        });
        m.set(28, Gui.item(Material.ORANGE_CONCRETE, "§6-1 radio"), e -> {
            s.radius = Math.max(1, s.radius - 1);
            m.redraw();
        });
        m.set(29, Gui.item(Material.SLIME_BALL, "§eRadio: §f" + s.radius), null);
        m.set(30, Gui.item(Material.LIME_CONCRETE, "§a+1 radio"), e -> {
            s.radius = Math.min(max, s.radius + 1);
            m.redraw();
        });
        m.set(31, Gui.item(Material.GREEN_CONCRETE, "§2+5 radio"), e -> {
            s.radius = Math.min(max, s.radius + 5);
            m.redraw();
        });
        boolean sculptMode = s.mode.ordinal() <= TMode.ERODE.ordinal();
        if (sculptMode) {
            m.set(33, Gui.item(Material.ANVIL, "§bFuerza: §f" + s.strength, "§7Click izq: +1, click der: -1", "§7Colina: altura segun radio x fuerza"), e -> {
                s.strength = e.isRightClick() ? Math.max(1, s.strength - 1) : Math.min(10, s.strength + 1);
                m.redraw();
            });
        } else {
            m.set(33, Gui.item(Material.WHEAT_SEEDS, "§bDensidad: §f" + s.density, "§7Click izq: +1, click der: -1"), e -> {
                s.density = e.isRightClick() ? Math.max(1, s.density - 1) : Math.min(10, s.density + 1);
                m.redraw();
            });
        }
        if (s.mode == TMode.TREES) {
            m.set(34, Gui.item(Material.OAK_LEAVES, "§aTipo de arbol: §f" + s.tree, "§7Click para cambiar", "§7Roble / Abedul / Pino / Mezcla / Seco"), e -> {
                s.tree = Tree.values()[(s.tree.ordinal() + 1) % Tree.values().length];
                m.redraw();
            });
        }
        m.set(35, Gui.item(Material.REPEATER, "§dNueva semilla", "§7Cambia el patron aleatorio"), e -> {
            s.seed = new Random().nextLong();
            p.sendMessage("§aSemilla nueva.");
        });
        m.set(38, Gui.item(Material.RECOVERY_COMPASS, "§eDeshacer §7(" + pl.undo().count(p) + ")"), e -> {
            int n = pl.undo().undo(p);
            p.sendMessage(n < 0 ? "§7Nada que deshacer." : "§aDeshechos " + n + " bloques.");
            m.redraw();
        });
        m.set(43, Gui.item(Material.ARROW, "§7← Menu principal"), e -> pl.hub(p));
        m.set(44, Wands.make(Material.GOLDEN_SHOVEL, "§a§lTerraBrush", "terra", "§7Click derecho: aplicar", "§7Click izquierdo: invertir", "§7Shift+click derecho: menu"), e -> {
            p.getInventory().addItem(Wands.make(Material.GOLDEN_SHOVEL, "§a§lTerraBrush", "terra", "§7Click derecho: aplicar", "§7Click izquierdo: invertir", "§7Shift+click derecho: menu"));
            p.sendMessage("§aTienes la TerraBrush.");
        });
        m.fillEmpty();
    }
}
