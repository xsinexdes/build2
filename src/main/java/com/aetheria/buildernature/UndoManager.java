package com.aetheria.buildernature;

import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class UndoManager {
    private final Map<UUID, Deque<Edit>> stacks = new HashMap<>();

    public void push(Player p, Edit e) {
        if (e.size() == 0) return;
        Deque<Edit> d = stacks.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        d.push(e);
        while (d.size() > 30) d.removeLast();
    }

    /** @return bloques restaurados, o -1 si no hay nada. */
    public int undo(Player p) {
        Deque<Edit> d = stacks.get(p.getUniqueId());
        if (d == null || d.isEmpty()) return -1;
        Edit e = d.pop();
        e.undo();
        return e.size();
    }

    public int count(Player p) {
        Deque<Edit> d = stacks.get(p.getUniqueId());
        return d == null ? 0 : d.size();
    }
}
