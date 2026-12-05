package com.aetheria.buildernature;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Copia arboles / rocas / lo que sea y pegalos como brocha adaptados al terreno. */
public final class Stamps {
    static final class Stamp {
        String name;
        int n;
        int[] dx, dy, dz;
        BlockData[] data;
        int h;
    }

    static final class St {
        final Set<String> selected = new LinkedHashSet<>();
        int radius = 8, density = 3, spacing = 4, sink = 1, slope = 6;
        boolean scatter = false, rot = true, adapt = true, overwrite = false, ignoreSoil = true, avoidWater = true;
        Location p1, p2;
        Stamp pending;
    }

    private static final BlockFace[] ROT16 = {BlockFace.SOUTH, BlockFace.SOUTH_SOUTH_WEST, BlockFace.SOUTH_WEST, BlockFace.WEST_SOUTH_WEST,
            BlockFace.WEST, BlockFace.WEST_NORTH_WEST, BlockFace.NORTH_WEST, BlockFace.NORTH_NORTH_WEST, BlockFace.NORTH,
            BlockFace.NORTH_NORTH_EAST, BlockFace.NORTH_EAST, BlockFace.EAST_NORTH_EAST, BlockFace.EAST, BlockFace.EAST_SOUTH_EAST,
            BlockFace.SOUTH_EAST, BlockFace.SOUTH_SOUTH_EAST};

    private final BuilderNature pl;
    private final Map<String, Stamp> stamps = new TreeMap<>();
    private final Map<UUID, St> states = new HashMap<>();
    private final File dir;

    Stamps(BuilderNature pl) {
        this.pl = pl;
        this.dir = new File(pl.getDataFolder(), "stamps");
    }

    St st(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> new St());
    }

    // ---------- giro de bloques ----------
    private static BlockFace rotFace(BlockFace f) {
        return switch (f) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            case WEST -> BlockFace.NORTH;
            default -> f;
        };
    }

    static BlockData rotate(BlockData d, int times) {
        times = ((times % 4) + 4) % 4;
        if (times == 0) return d;
        BlockData r = d.clone();
        for (int t = 0; t < times; t++) {
            if (r instanceof MultipleFacing mf) {
                Set<BlockFace> on = new HashSet<>(mf.getFaces());
                for (BlockFace f : new ArrayList<>(mf.getAllowedFaces())) mf.setFace(f, false);
                for (BlockFace f : on) mf.setFace(rotFace(f), true);
            } else if (r instanceof Directional dr) {
                BlockFace nf = rotFace(dr.getFacing());
                if (dr.getFaces().contains(nf)) dr.setFacing(nf);
            } else if (r instanceof Rotatable ro) {
                int i = Arrays.asList(ROT16).indexOf(ro.getRotation());
                if (i >= 0) ro.setRotation(ROT16[(i + 4) % 16]);
            }
            if (r instanceof Orientable o) {
                if (o.getAxis() == org.bukkit.Axis.X) o.setAxis(org.bukkit.Axis.Z);
                else if (o.getAxis() == org.bukkit.Axis.Z) o.setAxis(org.bukkit.Axis.X);
            }
        }
        return r;
    }

    private static int[] rotXZ(int x, int z, int times) {
        times = ((times % 4) + 4) % 4;
        for (int t = 0; t < times; t++) {
            int nx = -z, nz = x;
            x = nx;
            z = nz;
        }
        return new int[]{x, z};
    }

    // ---------- captura ----------
    private static boolean isSoil(Material m) {
        return m == Material.GRASS_BLOCK || m == Material.DIRT || m == Material.PODZOL || m == Material.COARSE_DIRT || m == Material.ROOTED_DIRT || m == Material.MOSS_BLOCK || m == Material.MYCELIUM || m == Material.DIRT_PATH;
    }

    private Stamp build(String name, List<Block> blocks, boolean ignoreSoil) {
        List<Block> use = new ArrayList<>();
        for (Block b : blocks) {
            if (b.getType().isAir()) continue;
            if (ignoreSoil && isSoil(b.getType())) continue;
            use.add(b);
        }
        if (use.isEmpty()) return null;
        int minx = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, minz = Integer.MAX_VALUE, maxz = Integer.MIN_VALUE, miny = Integer.MAX_VALUE, maxy = Integer.MIN_VALUE;
        for (Block b : use) {
            minx = Math.min(minx, b.getX());
            maxx = Math.max(maxx, b.getX());
            minz = Math.min(minz, b.getZ());
            maxz = Math.max(maxz, b.getZ());
            miny = Math.min(miny, b.getY());
            maxy = Math.max(maxy, b.getY());
        }
        int cx = (minx + maxx) / 2, cz = (minz + maxz) / 2;
        Stamp s = new Stamp();
        s.name = name;
        s.n = use.size();
        s.dx = new int[s.n];
        s.dy = new int[s.n];
        s.dz = new int[s.n];
        s.data = new BlockData[s.n];
        s.h = maxy - miny + 1;
        for (int i = 0; i < s.n; i++) {
            Block b = use.get(i);
            s.dx[i] = b.getX() - cx;
            s.dy[i] = b.getY() - miny;
            s.dz[i] = b.getZ() - cz;
            s.data[i] = b.getBlockData();
        }
        return s;
    }

    Stamp captureRegion(Player p, Location a, Location b, boolean ignoreSoil) {
        if (a == null || b == null || !a.getWorld().equals(b.getWorld())) return null;
        int x1 = Math.min(a.getBlockX(), b.getBlockX()), x2 = Math.max(a.getBlockX(), b.getBlockX());
        int y1 = Math.min(a.getBlockY(), b.getBlockY()), y2 = Math.max(a.getBlockY(), b.getBlockY());
        int z1 = Math.min(a.getBlockZ(), b.getBlockZ()), z2 = Math.max(a.getBlockZ(), b.getBlockZ());
        long vol = (long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1);
        if (vol > 400000) {
            p.sendMessage("§cSeleccion demasiado grande (max 400.000 bloques de volumen).");
            return null;
        }
        List<Block> list = new ArrayList<>();
        for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) list.add(a.getWorld().getBlockAt(x, y, z));
        return build("tmp", list, ignoreSoil);
    }

    Stamp captureTree(Block start, boolean ignoreSoil) {
        Set<Block> logs = new LinkedHashSet<>();
        Deque<Block> q = new ArrayDeque<>();
        logs.add(start);
        q.add(start);
        while (!q.isEmpty() && logs.size() < 800) {
            Block b = q.poll();
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                Block n = b.getRelative(dx, dy, dz);
                if (logs.contains(n) || !Tag.LOGS.isTagged(n.getType())) continue;
                if (Math.abs(n.getX() - start.getX()) > 25 || Math.abs(n.getZ() - start.getZ()) > 25 || Math.abs(n.getY() - start.getY()) > 45) continue;
                logs.add(n);
                q.add(n);
            }
        }
        Set<Block> all = new LinkedHashSet<>(logs);
        Deque<Block> lq = new ArrayDeque<>(logs);
        Map<Block, Integer> depth = new HashMap<>();
        for (Block b : logs) depth.put(b, 0);
        while (!lq.isEmpty() && all.size() < 6000) {
            Block b = lq.poll();
            int d = depth.get(b);
            if (d >= 6) continue;
            for (BlockFace f : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block n = b.getRelative(f);
                if (all.contains(n)) continue;
                Material m = n.getType();
                if (Tag.LEAVES.isTagged(m) || m == Material.VINE || m == Material.BEE_NEST) {
                    all.add(n);
                    depth.put(n, d + 1);
                    lq.add(n);
                }
            }
        }
        return build("tmp", new ArrayList<>(all), ignoreSoil);
    }

    // ---------- guardar / cargar ----------
    void load() {
        stamps.clear();
        File[] fs = dir.listFiles((d, n) -> n.endsWith(".stamp"));
        if (fs == null) return;
        for (File f : fs) try {
            Stamp s = read(f);
            stamps.put(s.name, s);
        } catch (Exception e) {
            pl.getLogger().warning("Stamp invalido " + f.getName() + ": " + e.getMessage());
        }
    }

    private Stamp read(File f) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(f))))) {
            in.readInt();
            Stamp s = new Stamp();
            s.name = in.readUTF();
            int pn = in.readInt();
            BlockData[] pal = new BlockData[pn];
            for (int i = 0; i < pn; i++) pal[i] = Bukkit.createBlockData(in.readUTF());
            s.n = in.readInt();
            s.dx = new int[s.n];
            s.dy = new int[s.n];
            s.dz = new int[s.n];
            s.data = new BlockData[s.n];
            for (int i = 0; i < s.n; i++) {
                s.dx[i] = in.readShort();
                s.dy[i] = in.readShort();
                s.dz[i] = in.readShort();
                s.data[i] = pal[in.readInt()];
                s.h = Math.max(s.h, s.dy[i] + 1);
            }
            return s;
        }
    }

    boolean save(Stamp s) {
        dir.mkdirs();
        Map<String, Integer> pal = new LinkedHashMap<>();
        for (BlockData d : s.data) pal.putIfAbsent(d.getAsString(), pal.size());
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(new FileOutputStream(new File(dir, s.name + ".stamp")))))) {
            out.writeInt(1);
            out.writeUTF(s.name);
            out.writeInt(pal.size());
            for (String k : pal.keySet()) out.writeUTF(k);
            out.writeInt(s.n);
            for (int i = 0; i < s.n; i++) {
                out.writeShort(s.dx[i]);
                out.writeShort(s.dy[i]);
                out.writeShort(s.dz[i]);
                out.writeInt(pal.get(s.data[i].getAsString()));
            }
        } catch (IOException e) {
            pl.getLogger().warning("No se pudo guardar el stamp: " + e.getMessage());
            return false;
        }
        stamps.put(s.name, s);
        return true;
    }

    void finishCapture(Player p, Stamp s, String raw) {
        String name = raw.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
        if (name.isEmpty() || s == null) return;
        s.name = name;
        if (save(s)) {
            st(p).selected.add(name);
            p.sendMessage("§aStamp '" + name + "' guardado (" + s.n + " bloques). Ya esta seleccionado en la brocha.");
        }
    }

    // ---------- suelo ----------
    private boolean ground(Material m) {
        return m.isSolid() && !Tag.LEAVES.isTagged(m) && !Tag.LOGS.isTagged(m);
    }

    private int surface(World w, int x, int z, int hint) {
        int top = Math.min(w.getMaxHeight() - 1, hint + 30), min = Math.max(w.getMinHeight(), hint - 50);
        for (int y = top; y >= min; y--) if (ground(w.getBlockAt(x, y, z).getType())) return y;
        return min - 1;
    }

    // ---------- pegar ----------
    void place(Edit ed, Stamp s, World w, int cx, int gy, int cz, int rot, int sink, boolean adapt, boolean overwrite) {
        Set<Long> filled = new HashSet<>();
        for (int i = 0; i < s.n; i++) {
            int[] r = rotXZ(s.dx[i], s.dz[i], rot);
            int x = cx + r[0], z = cz + r[1], y = gy + 1 + s.dy[i] - sink;
            Block b = w.getBlockAt(x, y, z);
            BlockData d = rotate(s.data[i], rot);
            if (d instanceof Leaves lv) {
                lv.setPersistent(true);
                d = lv;
            }
            Material cur = b.getType();
            boolean replaceable = cur.isAir() || !cur.isSolid() || Tag.LEAVES.isTagged(cur);
            boolean buried = s.dy[i] < sink;
            if (replaceable || overwrite || buried) {
                if (!replaceable && !overwrite && !buried) continue;
                ed.set(b, d);
            }
            if (adapt && s.dy[i] <= 1 && !Tag.LEAVES.isTagged(d.getMaterial()) && d.getMaterial().isSolid() && filled.add(((long) x << 32) ^ (z & 0xffffffffL))) {
                for (int k = 1; k <= 10; k++) {
                    Block under = w.getBlockAt(x, y - k, z);
                    Material um = under.getType();
                    if (um.isSolid() && !Tag.LEAVES.isTagged(um)) break;
                    if (um == Material.WATER) break;
                    ed.set(under, Material.DIRT);
                }
            }
        }
    }

    private boolean steep(World w, int x, int z, int y, int limit) {
        int lo = y, hi = y;
        int[][] o = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
        for (int[] d : o) {
            int h = surface(w, x + d[0], z + d[1], y);
            lo = Math.min(lo, h);
            hi = Math.max(hi, h);
        }
        return hi - lo > limit;
    }

    void apply(Player p, Block c) {
        St s = st(p);
        List<Stamp> chosen = new ArrayList<>();
        for (String n : s.selected) if (stamps.containsKey(n)) chosen.add(stamps.get(n));
        if (chosen.isEmpty()) {
            p.sendMessage("§cNo hay ningun stamp seleccionado. Abre /stamp y elige uno.");
            return;
        }
        World w = c.getWorld();
        Edit ed = new Edit(b -> pl.allowed(p, b.getLocation(), "PLACE"), pl.getConfig().getInt("max-blocks-per-edit", 300000));
        Random rnd = new Random();
        int placed = 0;
        if (!s.scatter) {
            int y = surface(w, c.getX(), c.getZ(), c.getY());
            if (y < w.getMinHeight()) y = c.getY();
            place(ed, chosen.get(rnd.nextInt(chosen.size())), w, c.getX(), y, c.getZ(), s.rot ? rnd.nextInt(4) : 0, s.sink, s.adapt, s.overwrite);
            placed = 1;
        } else {
            int r = Math.min(s.radius, pl.getConfig().getInt("max-radius", 40));
            int tries = Math.max(1, (int) Math.round(Math.PI * r * r * s.density * 0.01));
            List<int[]> done = new ArrayList<>();
            for (int t = 0; t < tries; t++) {
                double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * r;
                int x = (int) Math.round(c.getX() + Math.cos(a) * d), z = (int) Math.round(c.getZ() + Math.sin(a) * d);
                boolean near = false;
                for (int[] q : done) if ((q[0] - x) * (q[0] - x) + (q[1] - z) * (q[1] - z) < s.spacing * s.spacing) near = true;
                if (near) continue;
                int y = surface(w, x, z, c.getY());
                if (y < w.getMinHeight()) continue;
                if (s.avoidWater) {
                    Material up = w.getBlockAt(x, y + 1, z).getType();
                    if (up == Material.WATER || up == Material.LAVA) continue;
                    Material g = w.getBlockAt(x, y, z).getType();
                    if (g == Material.ICE || g == Material.PACKED_ICE || g == Material.BLUE_ICE) continue;
                }
                if (steep(w, x, z, y, s.slope)) continue;
                place(ed, chosen.get(rnd.nextInt(chosen.size())), w, x, y, z, s.rot ? rnd.nextInt(4) : 0, Math.max(0, s.sink + (rnd.nextInt(3) - 1) * (s.sink > 0 ? 1 : 0)), s.adapt, s.overwrite);
                done.add(new int[]{x, z});
                placed++;
            }
        }
        pl.undo().push(p, ed);
        p.sendActionBar(Gui.txt("§a" + placed + " stamp(s), " + ed.size() + " bloques §7(deshacer: /bundo)" + (ed.denied > 0 ? " §c" + ed.denied + " protegidos" : "")));
    }

    // ---------- varita de copia ----------
    void copyWand(Player p, PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        St s = st(p);
        boolean left = e.getAction().isLeftClick();
        if (!left && Tag.LOGS.isTagged(b.getType())) {
            Stamp t = captureTree(b, s.ignoreSoil);
            if (t == null) {
                p.sendMessage("§cNo se pudo copiar.");
                return;
            }
            p.sendMessage("§aArbol copiado: " + t.n + " bloques.");
            pl.prompts().ask(p, "Nombre para este stamp", n -> finishCapture(p, t, n));
            return;
        }
        if (left) s.p1 = b.getLocation();
        else s.p2 = b.getLocation();
        p.sendMessage((left ? "§aEsquina 1" : "§bEsquina 2") + " §7fijada. Con las 2 esquinas pulsa 'Copiar seleccion' en /stamp. §8(Click derecho en un tronco = copiar arbol entero)");
    }

    // ---------- menu ----------
    void menu(Player p) {
        new Gui.Menu("§b§lStamps §8- Pegar como brocha", 6, m -> draw(p, m)).open(p);
    }

    private Material icon(Stamp s) {
        for (int i = 0; i < s.n; i++) if (Tag.LOGS.isTagged(s.data[i].getMaterial())) return Material.OAK_SAPLING;
        return s.data.length > 0 ? s.data[0].getMaterial().isItem() ? s.data[0].getMaterial() : Material.STONE : Material.STONE;
    }

    private void draw(Player p, Gui.Menu m) {
        St s = st(p);
        List<Stamp> list = new ArrayList<>(stamps.values());
        for (int i = 0; i < Math.min(36, list.size()); i++) {
            Stamp t = list.get(i);
            boolean sel = s.selected.contains(t.name);
            ItemStack it = Gui.item(icon(t), (sel ? "§a▶ " : "§f") + t.name, "§7" + t.n + " bloques, alto " + t.h, "", "§eClick: §7seleccionar / quitar", "§cShift+click derecho: §7borrar");
            m.set(i, sel ? Gui.glow(it) : it, e -> {
                if (e.isShiftClick() && e.isRightClick()) {
                    stamps.remove(t.name);
                    s.selected.remove(t.name);
                    new File(dir, t.name + ".stamp").delete();
                } else if (!s.selected.remove(t.name)) s.selected.add(t.name);
                m.redraw();
            });
        }
        if (list.isEmpty()) m.set(22, Gui.item(Material.BARRIER, "§7Aun no tienes stamps", "§7Toma las Tijeras de copia (abajo) y", "§7click derecho en el tronco de un arbol."), null);
        int max = pl.getConfig().getInt("max-radius", 40);
        m.set(36, Gui.item(Material.RED_CONCRETE, "§c-5 radio"), e -> {
            s.radius = Math.max(1, s.radius - 5);
            m.redraw();
        });
        m.set(37, Gui.item(Material.ORANGE_CONCRETE, "§6-1 radio"), e -> {
            s.radius = Math.max(1, s.radius - 1);
            m.redraw();
        });
        m.set(38, Gui.item(Material.SLIME_BALL, "§eRadio: §f" + s.radius, "§7Solo en modo esparcir"), null);
        m.set(39, Gui.item(Material.LIME_CONCRETE, "§a+1 radio"), e -> {
            s.radius = Math.min(max, s.radius + 1);
            m.redraw();
        });
        m.set(40, Gui.item(Material.GREEN_CONCRETE, "§2+5 radio"), e -> {
            s.radius = Math.min(max, s.radius + 5);
            m.redraw();
        });
        m.set(41, Gui.toggle(s.scatter, "Modo esparcir", "§7Apagado: un stamp por click", "§7Encendido: muchos dentro del radio"), e -> {
            s.scatter = !s.scatter;
            m.redraw();
        });
        m.set(42, Gui.toggle(s.rot, "Girar al azar"), e -> {
            s.rot = !s.rot;
            m.redraw();
        });
        m.set(43, Gui.toggle(s.adapt, "Adaptar al suelo", "§7Rellena huecos bajo las raices", "§7para que no floten en pendientes"), e -> {
            s.adapt = !s.adapt;
            m.redraw();
        });
        m.set(44, Gui.toggle(s.overwrite, "Reemplazar terreno", "§7Apagado: respeta el terreno existente"), e -> {
            s.overwrite = !s.overwrite;
            m.redraw();
        });
        m.set(45, Gui.item(Material.ANVIL, "§bHundir: §f" + s.sink + " bloques", "§7Click izq +1, der -1", "§7Entierra la base para que parezca crecer del suelo"), e -> {
            s.sink = e.isRightClick() ? Math.max(0, s.sink - 1) : Math.min(6, s.sink + 1);
            m.redraw();
        });
        m.set(46, Gui.item(Material.WHEAT_SEEDS, "§bDensidad: §f" + s.density, "§7Click izq +1, der -1"), e -> {
            s.density = e.isRightClick() ? Math.max(1, s.density - 1) : Math.min(10, s.density + 1);
            m.redraw();
        });
        m.set(47, Gui.item(Material.LEAD, "§bSeparacion: §f" + s.spacing, "§7Distancia minima entre stamps"), e -> {
            s.spacing = e.isRightClick() ? Math.max(0, s.spacing - 1) : Math.min(20, s.spacing + 1);
            m.redraw();
        });
        m.set(48, Gui.item(Material.GOLDEN_BOOTS, "§bPendiente max: §f" + s.slope, "§7No pega en laderas mas empinadas"), e -> {
            s.slope = e.isRightClick() ? Math.max(1, s.slope - 1) : Math.min(20, s.slope + 1);
            m.redraw();
        });
        m.set(49, Gui.toggle(s.avoidWater, "Evitar agua / hielo"), e -> {
            s.avoidWater = !s.avoidWater;
            m.redraw();
        });
        m.set(50, Gui.toggle(s.ignoreSoil, "Copiar sin tierra/pasto", "§7Al copiar, ignora el bloque de suelo", "§7de abajo (recomendado para arboles)"), e -> {
            s.ignoreSoil = !s.ignoreSoil;
            m.redraw();
        });
        m.set(51, Gui.item(Material.WRITABLE_BOOK, "§d§lCopiar seleccion", "§7Usa las 2 esquinas de las tijeras.", "§7Te pide un nombre por chat."), e -> {
            Stamp t = captureRegion(p, s.p1, s.p2, s.ignoreSoil);
            if (t == null) {
                p.sendMessage("§cMarca 2 esquinas con las tijeras (click izq / der en bloques).");
                return;
            }
            p.sendMessage("§aSeleccion copiada: " + t.n + " bloques.");
            pl.prompts().ask(p, "Nombre para este stamp", n -> finishCapture(p, t, n));
        });
        m.set(52, Gui.item(Material.ARROW, "§7← Menu principal"), e -> pl.hub(p));
        ItemStack copy = Wands.make(Material.SHEARS, "§b§lTijeras de copia", "stampcopy", "§7Click derecho en un TRONCO: copia el arbol", "§7Click izq / der en bloques: esquinas");
        ItemStack brush = Wands.make(Material.AMETHYST_SHARD, "§d§lBrocha de stamps", "stamp", "§7Click derecho: pegar", "§7Shift+click derecho: menu");
        m.set(53, brush, e -> {
            p.getInventory().addItem(brush.clone());
            p.getInventory().addItem(copy.clone());
            p.sendMessage("§aTienes la Brocha de stamps y las Tijeras de copia.");
        });
        m.fillEmpty();
    }
}
