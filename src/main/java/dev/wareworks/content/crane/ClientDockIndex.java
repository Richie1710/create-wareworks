package dev.wareworks.content.crane;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.world.level.Level;

/**
 * The stacker crane docks loaded on a client level, so a crane door finds the cranes near it without searching the
 * world (issue #64, design §5.3, project rule "no per-tick world searches").
 * <p>
 * Filled by the dock block entity's {@code onLoad} and emptied by its {@code invalidate} (block removed or chunk
 * unloaded); the crane renderer adds its dock on every frame as well, because a Ponder level may never call
 * {@code onLoad}. Levels and docks are held weakly, so a level or dock that is gone cannot be kept alive here.
 * {@link #docks} also drops every dock that is removed or no longer the block entity at its own position.
 * <p>
 * Client levels only (a server level is never added) and render thread only: the client's {@code onLoad},
 * {@code invalidate}, block entity ticks and frames all run there. No client classes are named here, so a dedicated
 * server can load the dock block entity that calls it.
 */
public final class ClientDockIndex {
    private static final Map<Level, Set<StackerCraneBlockEntity>> DOCKS = new WeakHashMap<>();

    private ClientDockIndex() {
    }

    /** Remembers {@code dock} on {@code level}; a no-op unless {@code level} is a client level. */
    public static void add(Level level, StackerCraneBlockEntity dock) {
        if (level == null || !level.isClientSide)
            return;
        DOCKS.computeIfAbsent(level, key -> Collections.newSetFromMap(new WeakHashMap<>())).add(dock);
    }

    /** Forgets {@code dock} on {@code level}; a no-op unless {@code level} is a client level. */
    public static void remove(Level level, StackerCraneBlockEntity dock) {
        if (level == null || !level.isClientSide)
            return;
        Set<StackerCraneBlockEntity> docks = DOCKS.get(level);
        if (docks != null)
            docks.remove(dock);
    }

    /**
     * The docks loaded on {@code level} now, with every dock dropped that is removed, belongs to another level or is
     * no longer the block entity at its own position (a Ponder scene reset, a missed {@code invalidate}).
     */
    public static List<StackerCraneBlockEntity> docks(Level level) {
        Set<StackerCraneBlockEntity> docks = level == null ? null : DOCKS.get(level);
        if (docks == null || docks.isEmpty())
            return List.of();
        List<StackerCraneBlockEntity> live = new ArrayList<>(docks.size());
        for (Iterator<StackerCraneBlockEntity> iterator = docks.iterator(); iterator.hasNext(); ) {
            StackerCraneBlockEntity dock = iterator.next();
            if (dock == null)
                continue;
            if (dock.isRemoved() || dock.getLevel() != level || level.getBlockEntity(dock.getBlockPos()) != dock) {
                iterator.remove();
                continue;
            }
            live.add(dock);
        }
        return live;
    }
}
