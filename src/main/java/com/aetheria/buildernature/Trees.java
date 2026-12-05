package com.aetheria.buildernature;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.Random;

/** Generador simple de arboles (usado por MountainForge). */
final class Trees {
    enum Kind {OAK, BIRCH, SPRUCE, MIXED, DEAD}

    static void leaf(World w, Edit ed, int x, int y, int z, Material m) {
        Block b = w.getBlockAt(x, y, z);
        if (b.getType().isAir() || (!b.getType().isSolid() && b.getType() != Material.WATER)) ed.set(b, m);
    }

    static void tree(World w, Edit ed, Kind k, int x, int y, int z, Random rnd) {
        Material log = k == Kind.BIRCH ? Material.BIRCH_LOG : k == Kind.SPRUCE ? Material.SPRUCE_LOG : k == Kind.DEAD ? Material.STRIPPED_OAK_LOG : Material.OAK_LOG;
        Material lv = k == Kind.BIRCH ? Material.BIRCH_LEAVES : k == Kind.SPRUCE ? Material.SPRUCE_LEAVES : Material.OAK_LEAVES;
        int h = k == Kind.SPRUCE ? 6 + rnd.nextInt(5) : k == Kind.DEAD ? 4 + rnd.nextInt(4) : 4 + rnd.nextInt(4);
        Block below = w.getBlockAt(x, y - 1, z);
        if (below.getType() == Material.GRASS_BLOCK) ed.set(below, Material.DIRT);
        if (k == Kind.SPRUCE) {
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
        } else if (k != Kind.DEAD) {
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
        if (k == Kind.DEAD) {
            for (int i = 0; i < 2; i++) {
                int bx = rnd.nextInt(3) - 1, bz = rnd.nextInt(3) - 1;
                if (bx != 0 || bz != 0) ed.set(w.getBlockAt(x + bx, y + h - 2 - i, z + bz), log);
            }
        }
    }

}
