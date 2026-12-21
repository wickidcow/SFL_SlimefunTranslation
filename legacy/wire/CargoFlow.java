package test;

import com.xzavier0722.mc.plugin.slimefuncomplib.event.cargo.CargoInsertEvent;
import com.xzavier0722.mc.plugin.slimefuncomplib.event.cargo.CargoTickEvent;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Disposable native ticker test. Only game-thread callbacks inspect world state. */
final class CargoFlow implements Listener {
    private static final int LANES = 4;
    private static final int STACKS = 24;
    private final int y = Integer.getInteger("sft.cargoY", 145);
    private final Wire w;
    private final Inventory[] sources = new Inventory[LANES], targets = new Inventory[LANES];
    private World world;
    private int cycles, attempts, rejected, releasedAt;
    private boolean cancel, flowing;
    private volatile int delivered;

    CargoFlow(Wire wire) { w = wire; }

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    private Block at(int x, int z) { return world.getBlockAt(x, y, z); }

    private Inventory barrel(Block b) {
        check(b.isEmpty(), "use an unused fixture height at " + b);
        b.setType(Material.BARREL, false);
        return ((Barrel)b.getState()).getInventory();
    }

    private void node(int lane, Block b, BlockFace face) {
        check(b.isEmpty(), "node position in use");
        var head = (Directional)Material.PLAYER_WALL_HEAD.createBlockData();
        head.setFacing(face);
        b.setBlockData(head, false);
        var data = Slimefun.getDatabaseManager().getBlockDataController().createBlock(b.getLocation(),
                face == BlockFace.SOUTH ? "CARGO_NODE_INPUT" : "CARGO_NODE_OUTPUT");
        data.setData("owner", w.player.getUniqueId().toString());
        data.setData("frequency", Integer.toString(lane));
        data.setData("filter-type", "blacklist");
        data.setData("smart-fill", "true");
    }

    private void setup() {
        world = w.player.getWorld();
        for (int i = 0; i < 2; i++) world.getChunkAt(i, 0).addPluginChunkTicket(w.plugin);
        Bukkit.getPluginManager().registerEvents(this, w.plugin);
        for (int i = 0; i < LANES; i++) {
            sources[i] = barrel(at(12+i, 6));
            targets[i] = barrel(at(19-i, 10));
            node(i, at(12+i, 7), BlockFace.SOUTH);
            node(i, at(19-i, 9), BlockFace.NORTH);
            for (int slot = 0; slot < STACKS; slot++) {
                var stack = w.template.clone();
                stack.setAmount(32+i);
                sources[i].setItem(slot, stack);
            }
            for (int slot = 0; slot < 27; slot++) targets[i].setItem(slot, new ItemStack(Material.STONE, 64));
        }
        // Legacy discovers along each axis. Give every off-axis endpoint a connector.
        for (int x = 12; x <= 19; x++) {
            if (x == 15) continue;
            var connector = at(x, 8);
            check(connector.isEmpty(), "connector position in use");
            connector.setType(Material.PLAYER_HEAD, false);
            Slimefun.getDatabaseManager().getBlockDataController().createBlock(connector.getLocation(), "CARGO_NODE");
        }
        var manager = at(15, 8);
        check(manager.isEmpty(), "manager position in use");
        manager.setType(Material.PLAYER_HEAD, false);
        Slimefun.getDatabaseManager().getBlockDataController().createBlock(manager.getLocation(), "CARGO_MANAGER")
                .setData("visualizer", "disabled");
    }

    @EventHandler public void tick(CargoTickEvent e) {
        if (e.getInputs().containsKey(at(12, 7).getLocation())) cycles++;
    }

    @EventHandler public void insert(CargoInsertEvent e) {
        if (e.getTarget().getY() != y || e.getTarget().getZ() != 10 || e.getTarget().getWorld() != world) return;
        attempts++;
        if (cancel) {
            e.setCancelled(true);
            rejected++;
        }
    }

    private int count(Inventory inventory, boolean exact) {
        int sum = 0;
        for (var stack : inventory.getStorageContents()) {
            if (stack == null || stack.isEmpty()) continue;
            check(stack.isSimilar(w.template), "metadata changed");
            int n = stack.getAmount();
            check(n > 0 && n <= 64, "invalid stack");
            if (exact) w.validate(stack, n, "cargo");
            sum += n;
        }
        return sum;
    }

    private void inspect(boolean exact) {
        int total = 0;
        for (int i = 0; i < LANES; i++) {
            int source = count(sources[i], exact);
            int target = count(targets[i], exact);
            check(source + target == STACKS * (32+i), "conservation failed lane " + i + ": " + source + "+" + target);
            if (!flowing) check(target == 0, "cancelled insert reached target");
            total += target;
        }
        check(total >= delivered, "destination count decreased");
        delivered = total;
    }

    private void unblock() {
        check(attempts >= 8, "no sustained full-output attempts, cycles=" + cycles + " inserts=" + attempts);
        for (int i = 0; i < LANES; i++) {
            check(count(sources[i], true) == STACKS * (32+i), "full-output loss");
            for (var stack : targets[i].getStorageContents())
                check(stack != null && stack.getType() == Material.STONE && stack.getAmount() == 64, "full output changed");
            targets[i].clear();
        }
        cancel = true;
        w.player.openInventory(targets[0]);
    }

    private void readback() throws Exception {
        w.main(() -> {
            world = w.player.getWorld();
            for (int i = 0; i < 2; i++) world.getChunkAt(i, 0).addPluginChunkTicket(w.plugin);
            Bukkit.getPluginManager().registerEvents(this, w.plugin);
            for (int i = 0; i < LANES; i++) {
                sources[i] = ((Barrel)at(12+i, 6).getState()).getInventory();
                targets[i] = ((Barrel)at(19-i, 10).getState()).getInventory();
            }
            flowing = true;
            w.player.openInventory(targets[0]);
        });
        for (int t = 0; t < 100; t++) w.sync();
        w.main(() -> {
            inspect(true);
            check(cycles > 0 && attempts == 0, "expected live manager and empty sources");
            for (Inventory source : sources) check(source.isEmpty(), "source not drained");
        });
        w.checkCargoView(STACKS * 32);
        w.switchLanguages(STACKS * 32);
        w.main(() -> inspect(true));
        w.main(() -> {
            w.player.closeInventory();
            w.getLogger().info("CARGO PASS readback active=" + w.active + " cycles=" + cycles
                    + " delivered=" + delivered);
        });
    }

    void run() throws Exception {
        if (Boolean.getBoolean("sft.cargoReadback")) {
            readback();
            return;
        }
        w.main(this::setup);
        for (int t = 0; t < 110; t++) w.sync();
        w.main(this::unblock);
        for (int t = 0; t < 40; t++) w.sync();
        w.main(() -> {
            inspect(true);
            check(rejected >= LANES * 2, "missing cancellation events: " + rejected);
            cancel = false;
            flowing = true;
            releasedAt = cycles;
            w.measure(true);
        });
        // Smart fill caps each distinct type at one full stack per target.
        for (int t = 0; t < 60; t++) w.sync();
        w.main(() -> {
            inspect(true);
            for (int i = 0; i < LANES; i++) {
                check(count(targets[i], false) == 64, "smart-fill cap lane " + i);
                Slimefun.getDatabaseManager().getBlockDataController()
                        .getBlockDataFromCache(at(12+i, 7).getLocation()).setData("smart-fill", "false");
            }
            w.getLogger().info("CARGO smart fill confirmed; continuing in bulk mode");
        });
        final int expected = STACKS * (32 + 33 + 34 + 35);
        for (int t = 0; t < 500 && delivered < expected; t++) {
            w.sync();
            if (t % 3 == 0) w.main(() -> inspect(false));
        }
        w.main(() -> {
            w.measure(false);
            inspect(true);
            check(delivered == expected, "stalled at " + delivered + " cycles=" + cycles + " attempts=" + attempts);
            w.reportTicks();
        });
        w.sync();
        w.sync();
        w.checkCargoView(STACKS * 32);
        w.switchLanguages(STACKS * 32);
        w.main(() -> inspect(true));
        w.main(() -> {
            w.player.closeInventory();
            w.getLogger().info("CARGO PASS active=" + w.active + " cycles=" + (cycles-releasedAt)
                    + " attempts=" + attempts + " rejected=" + rejected + " delivered=" + delivered);
        });
    }
}
