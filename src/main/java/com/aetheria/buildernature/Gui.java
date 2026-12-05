package com.aetheria.buildernature;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Mini framework de menus de cofre. */
public final class Gui implements Listener {
    private static final LegacyComponentSerializer LS = LegacyComponentSerializer.legacySection();

    public static Component txt(String s) {
        return LS.deserialize(s).decoration(TextDecoration.ITALIC, false);
    }

    public static ItemStack item(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(txt(name));
        if (lore.length > 0) {
            List<Component> l = new ArrayList<>();
            for (String s : lore) l.add(txt(s));
            meta.lore(l);
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        it.setItemMeta(meta);
        return it;
    }

    public static ItemStack glow(ItemStack it) {
        ItemMeta meta = it.getItemMeta();
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        it.setItemMeta(meta);
        return it;
    }

    public static ItemStack toggle(boolean on, String name, String... lore) {
        ItemStack it = item(on ? Material.LIME_DYE : Material.GRAY_DYE, (on ? "§a✔ " : "§7✘ ") + name, lore);
        return on ? glow(it) : it;
    }

    public static ItemStack pane() {
        return item(Material.GRAY_STAINED_GLASS_PANE, " ");
    }

    public static final class Menu implements InventoryHolder {
        final Inventory inv;
        final Map<Integer, Consumer<InventoryClickEvent>> acts = new HashMap<>();
        final Consumer<Menu> filler;

        public Menu(String title, int rows, Consumer<Menu> filler) {
            this.inv = Bukkit.createInventory(this, rows * 9, txt(title));
            this.filler = filler;
            redraw();
        }

        public void redraw() {
            inv.clear();
            acts.clear();
            filler.accept(this);
        }

        public void set(int slot, ItemStack it, Consumer<InventoryClickEvent> act) {
            inv.setItem(slot, it);
            if (act != null) acts.put(slot, act);
            else acts.remove(slot);
        }

        public void fillEmpty() {
            for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) == null) inv.setItem(i, pane());
        }

        public int size() {
            return inv.getSize();
        }

        public void open(Player p) {
            p.openInventory(inv);
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != top) return;
        Consumer<InventoryClickEvent> a = m.acts.get(e.getSlot());
        if (a != null) a.accept(e);
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
