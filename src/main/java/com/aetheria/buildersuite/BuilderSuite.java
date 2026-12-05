package com.aetheria.buildersuite;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class BuilderSuite extends JavaPlugin implements Listener {
    private final UndoManager undo = new UndoManager();
    private Prompts prompts;
    private BuilderKit kit;
    private TerraBrush terra;
    private Dimensions dims;
    private BuildGuard guard;
    private Tools tools;

    UndoManager undo() {
        return undo;
    }

    Prompts prompts() {
        return prompts;
    }

    BuildGuard guard() {
        return guard;
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Wands.init(this);
        prompts = new Prompts(this);
        kit = new BuilderKit(this);
        terra = new TerraBrush(this);
        dims = new Dimensions(this);
        guard = new BuildGuard(this);
        tools = new Tools(this);
        var pm = getServer().getPluginManager();
        pm.registerEvents(new Gui(), this);
        pm.registerEvents(prompts, this);
        pm.registerEvents(guard, this);
        pm.registerEvents(this, this);
        guard.load();
        // los mundos se cargan un tick despues de arrancar el servidor
        Bukkit.getScheduler().runTask(this, dims::load);
        getLogger().info("BuilderSuite listo: BuilderKit, TerraBrush, Dimensiones, BuildGuard.");
    }

    @Override
    public void onDisable() {
        if (guard != null) guard.flushLog();
    }

    /** Usado por BuilderNature (por reflexion) para respetar las zonas protegidas. */
    public boolean canBuild(Player p, org.bukkit.Location l, String flag) {
        return guard == null || guard.allowed(p, l, flag);
    }

    void hub(Player p) {
        new Gui.Menu("§5§lBuilderSuite", 4, m -> {
            m.set(10, Gui.item(Material.BLAZE_ROD, "§d§lBuilderKit", "§7Brocha de bloques con paletas,", "§7degradados y manchas naturales."), e -> kit.menu(p));
            m.set(12, Gui.item(Material.GOLDEN_SHOVEL, "§a§lTerraBrush", "§7Colinas, suavizar, arboles,", "§7rocas y flores."), e -> terra.menu(p));
            m.set(14, Gui.item(Material.ENDER_EYE, "§9§lDimensiones", "§7Crea mundos con sus propias reglas."), e -> dims.menu(p));
            m.set(16, Gui.item(Material.SHIELD, "§c§lBuildGuard", "§7Protege obras, historial de bloques", "§7y comandos bloqueados."), e -> guard.menu(p));
            m.set(21, Gui.item(Material.CLOCK, "§6§lHerramientas", "§7Vuelo, vision nocturna, hora, clima..."), e -> tools.menu(p));
            m.set(23, Gui.item(Material.RECOVERY_COMPASS, "§e§lDeshacer §7(" + undo.count(p) + ")", "§7Revierte la ultima pincelada"), e -> {
                int n = undo.undo(p);
                p.sendMessage(n < 0 ? "§7Nada que deshacer." : "§aDeshechos " + n + " bloques.");
                m.redraw();
            });
            m.fillEmpty();
        }).open(p);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage("Solo jugadores.");
            return true;
        }
        String n = c.getName();
        if (!p.hasPermission("buildersuite.use")) {
            p.sendMessage("§cNo tienes permiso.");
            return true;
        }
        switch (n) {
            case "bkit" -> kit.menu(p);
            case "terra" -> terra.menu(p);
            case "dim" -> dims.menu(p);
            case "btools" -> tools.menu(p);
            case "bundo" -> {
                int k = undo.undo(p);
                p.sendMessage(k < 0 ? "§7Nada que deshacer." : "§aDeshechos " + k + " bloques.");
            }
            case "guard" -> guardCmd(p, a);
            default -> hub(p);
        }
        return true;
    }

    private void guardCmd(Player p, String[] a) {
        if (a.length == 0) {
            guard.menu(p);
            return;
        }
        if (!p.hasPermission("buildersuite.guard")) {
            p.sendMessage("§cNo tienes permiso.");
            return;
        }
        switch (a[0].toLowerCase()) {
            case "wand" -> p.getInventory().addItem(Wands.make(Material.STICK, "§c§lVarita de proteccion", "guard", "§7Click izq: esquina 1", "§7Click der: esquina 2"));
            case "create" -> {
                if (a.length < 2) {
                    p.sendMessage("§e/guard create <nombre>");
                    return;
                }
                String err = guard.create(p, a[1]);
                p.sendMessage(err == null ? "§aZona protegida." : "§c" + err);
            }
            case "world" -> {
                String err = guard.createWorld(p);
                p.sendMessage(err == null ? "§aMundo protegido." : "§c" + err);
            }
            case "delete" -> p.sendMessage(a.length > 1 && guard.remove(a[1]) ? "§aEliminada." : "§cNo existe.");
            case "trust", "untrust" -> {
                if (a.length < 3 || guard.get(a[1]) == null) {
                    p.sendMessage("§e/guard " + a[0] + " <zona> <jugador>");
                    return;
                }
                if (a[0].equalsIgnoreCase("trust")) guard.get(a[1]).trusted.add(a[2].toLowerCase());
                else guard.get(a[1]).trusted.remove(a[2].toLowerCase());
                guard.save();
                p.sendMessage("§aListo.");
            }
            case "inspect" -> p.sendMessage(guard.toggleInspect(p) ? "§aInspeccion ON." : "§7Inspeccion OFF.");
            default -> p.sendMessage("§e/guard [wand|create|world|delete|trust|untrust|inspect]");
        }
    }

    @EventHandler
    public void wandUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        ItemStack it = e.getItem();
        String id = Wands.id(it);
        if (id == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.hasPermission("buildersuite.use")) return;
        boolean right = e.getAction().isRightClick(), left = e.getAction().isLeftClick();
        switch (id) {
            case "brush" -> {
                if (right && p.isSneaking()) {
                    kit.menu(p);
                    return;
                }
                if (right) {
                    Block b = p.getTargetBlockExact(150);
                    if (b != null) kit.apply(p, b);
                }
            }
            case "terra" -> {
                if (right && p.isSneaking()) {
                    terra.menu(p);
                    return;
                }
                Block b = p.getTargetBlockExact(150);
                if (b != null && (right || left)) terra.apply(p, b, left);
            }
            case "guard" -> guard.wand(p, e);
            default -> {
            }
        }
    }
}
