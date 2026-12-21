package test;

import java.util.ArrayList;
import java.util.concurrent.*;
import net.minecraft.core.RegistryAccess;
import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Eight clients observe one inventory. Only server-thread callbacks touch Bukkit state. */
final class Group {
    static final int CLIENTS = 8;
    static final int ROUNDS = Integer.getInteger("sft.rounds", 240);
    private final WirePlugin plugin;
    private final ItemStack template;
    private final boolean active;
    private final Phaser phase = new Phaser(CLIENTS);
    private Inventory chest;
    private int winner;
    private final byte[][] inventories = new byte[CLIENTS][];

    Group(WirePlugin plugin, ItemStack template, boolean active) {
        if (ROUNDS < 1 || ROUNDS > 72000) throw new IllegalArgumentException("Invalid snapshot count");
        this.plugin = plugin;
        this.template = template;
        this.active = active;
    }

    void run(int port, RegistryAccess registry) throws Exception {
        run(port, registry, null);
    }

    void run(int port, RegistryAccess registry, Bridge[] controls) throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = new ArrayList<Future<Void>>();
            for (int i = 0; i < CLIENTS; i++) {
                int index = i;
                tasks.add(pool.submit(() -> {
                    try {
                        Wire w = new Wire(plugin, "SftLoad" + index, template, active);
                        if (controls != null) w.bridge = controls[index];
                        if (w.bridge != null && w.bridge.server) {
                            w.bindPlayer();
                            exercise(w, index);
                        } else w.connect(port, registry, this, index);
                        if (w.bridge != null) w.bridge.finish();
                        return null;
                    } catch (Throwable error) {
                        phase.forceTermination();
                        plugin.getLogger().log(java.util.logging.Level.SEVERE, "Client " + index, error);
                        throw error;
                    }
                }));
            }
            for (var task : tasks) task.get();
        }
        plugin.getLogger().info("GROUP PASS translation=" + active + " clients=" + CLIENTS
                + " contested=10 snapshots=" + CLIENTS * ROUNDS + " stacks=" + CLIENTS * ROUNDS * 54);
    }

    private void meet() throws Exception {
        if (phase.awaitAdvanceInterruptibly(phase.arrive(), 190, TimeUnit.SECONDS) < 0)
            throw new IllegalStateException("Another client failed");
    }

    private void check(Wire w, boolean held) {
        if (chest.getViewers().size() != CLIENTS) throw new IllegalStateException("Lost viewer");
        for (int i = 0; i < 54; i++) w.validate(chest.getItem(i), held && i < CLIENTS ? 0 : i + 1, "slot " + i);
        for (var viewer : chest.getViewers()) {
            int id = Integer.parseInt(viewer.getName().substring("SftLoad".length()));
            w.validate(viewer.getItemOnCursor(), held ? id + 1 : 0, "cursor " + id);
            var current = ItemStack.serializeItemsAsBytes(viewer.getInventory().getContents());
            if (!java.util.Arrays.equals(inventories[id], current))
                throw new IllegalStateException("Player inventory changed " + id);
        }
    }

    private void checkRace(Wire w) {
        w.validate(chest.getItem(53), 0, "contested slot");
        winner = -1;
        for (var viewer : chest.getViewers()) {
            if (viewer.getItemOnCursor().isEmpty()) continue;
            if (winner != -1) throw new IllegalStateException("Multiple cursors won");
            winner = Integer.parseInt(viewer.getName().substring("SftLoad".length()));
            w.validate(viewer.getItemOnCursor(), 54, "contested cursor");
        }
        if (winner == -1) throw new IllegalStateException("Missing contested stack");
    }

    void exercise(Wire w, int index) throws Exception {
        if (index != 0) w.ready();
        if (index % 2 == 1) w.french();
        if (index == 0) w.main(() -> {
            chest = Bukkit.createInventory(null, 54);
            for (int i = 0; i < 54; i++) {
                var stack = template.clone();
                stack.setAmount(i + 1);
                chest.setItem(i, stack);
            }
        });
        meet();
        w.main(() -> {
            if (w.attached() != (active && index != 0)) throw new IllegalStateException("Wrong permission state");
            // First-time users may have a guide. Preserve it and verify the entire inventory.
            var items = w.player.getInventory().getContents();
            for (var item : items) if (item != null && item.isSimilar(template))
                throw new IllegalStateException("Use fresh test players without diamonds");
            inventories[index] = ItemStack.serializeItemsAsBytes(items);
            w.player.openInventory(chest);
        });
        for (int i = 0; i < 20; i++) w.snapshot(index);
        meet();
        if (index == 0) w.main(() -> {
            check(w, false);
            plugin.measuring = true;
        });
        meet();
        for (int i = 0; i < ROUNDS; i++) w.snapshot(index);
        meet();
        if (index == 0) w.main(() -> {
            plugin.reportTicks();
            check(w, false);
        });
        meet();
        // Simultaneous clicks on distinct slots share one menu and trigger state-id resyncs.
        for (int i = 0; i < 10; i++) {
            for (boolean take : new boolean[] {true, false}) {
                w.pick(index, take);
                meet();
                if (index == 0) w.main(() -> check(w, take));
                meet();
            }
        }
        for (int i = 0; i < 10; i++) {
            w.snapshot(index);
            meet();
            w.contest();
            meet();
            if (index == 0) w.main(() -> checkRace(w));
            meet();
            boolean won = w.bridge == null ? index == winner : w.bridge.won(index == winner);
            w.confirmWinner(won);
            meet();
            if (won) w.pick(53, false);
            meet();
            if (index == 0) w.main(() -> check(w, false));
            meet();
        }
        w.snapshot(index);
        meet();
        w.main(() -> w.player.closeInventory());
    }
}
