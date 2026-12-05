package com.aetheria.buildernature;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.Arrays;
import java.util.function.Predicate;

/** Una operacion de bloques que se puede deshacer (almacenamiento compacto: sirve para millones de bloques). */
public final class Edit {
    private World world;
    private long[] keys = new long[1024];
    private BlockData[] olds = new BlockData[1024];
    private int n;
    private final Predicate<Block> allow;
    private final int max;
    public boolean full;
    public int denied;

    public Edit(Predicate<Block> allow, int max) {
        this.allow = allow;
        this.max = max;
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | ((y + 2048) & 0xFFF);
    }

    public boolean set(Block b, Material m) {
        return set(b, m.createBlockData());
    }

    public boolean set(Block b, BlockData d) {
        if (full) return false;
        if (allow != null && !allow.test(b)) {
            denied++;
            return false;
        }
        BlockData cur = b.getBlockData();
        if (cur.equals(d)) return true;
        if (n >= max) {
            full = true;
            return false;
        }
        if (world == null) world = b.getWorld();
        if (n == keys.length) {
            keys = Arrays.copyOf(keys, n * 2);
            olds = Arrays.copyOf(olds, n * 2);
        }
        keys[n] = pack(b.getX(), b.getY(), b.getZ());
        olds[n++] = cur;
        b.setBlockData(d, false);
        return true;
    }

    public int size() {
        return n;
    }

    public void undo() {
        if (world == null) return;
        for (int i = n - 1; i >= 0; i--) {
            long k = keys[i];
            int x = (int) (k >> 38), z = (int) ((k << 26) >> 38), y = (int) (k & 0xFFF) - 2048;
            world.getBlockAt(x, y, z).setBlockData(olds[i], false);
        }
    }
}
