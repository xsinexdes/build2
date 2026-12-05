package com.aetheria.buildernature;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

public final class Wands {
    private static NamespacedKey key;

    static void init(BuilderNature pl) {
        key = new NamespacedKey(pl, "wand");
    }

    public static ItemStack make(Material m, String name, String id, String... lore) {
        ItemStack it = Gui.item(m, name, lore);
        ItemMeta meta = it.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        it.setItemMeta(meta);
        return Gui.glow(it);
    }

    public static String id(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }
}
