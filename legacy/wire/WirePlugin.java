package test;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.util.*;
import java.util.logging.Level;
import org.bukkit.*;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.java.JavaPlugin;

public final class WirePlugin extends JavaPlugin implements Listener {
    private final boolean group = Boolean.getBoolean("sft.group");
    private ItemStack template;
    private boolean active;

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        String name = event.getPlayer().getName();
        if (group ? name.matches("SftLoad[1-7]") : name.equals("SftWireTest"))
            event.getPlayer().addAttachment(this, "sft.inventory", true);
    }
    private final List<Double> ticks = new ArrayList<>();
    private long start;
    boolean measuring;
    @EventHandler
    public void tick(com.destroystokyo.paper.event.server.ServerTickEndEvent event) {
        if (measuring) {
            if (ticks.isEmpty()) start = System.nanoTime();
            ticks.add(event.getTickDuration());
            if (ticks.size() % 1200 == 0) getLogger().info("Measured ticks " + ticks.size());
        }
    }

    @Override public void onEnable() {
        if (!Boolean.getBoolean("sft.disposable") || !Bukkit.getIp().equals("127.0.0.1")
                || Bukkit.getOnlineMode() || !Bukkit.getOnlinePlayers().isEmpty()) return;
        String phase = System.getProperty("sft.essentials");
        if (phase != null && (!Set.of("buy", "sell", "verify").contains(phase)
                || phase.equals("buy") == Boolean.getBoolean("sft.readback")
                || System.getProperty("sft.bridge") != null || group || !Boolean.getBoolean("sft.storage")
                || !Boolean.getBoolean("sft.payments") || Boolean.getBoolean("sft.allStorage")
                || Boolean.getBoolean("sft.cargo") || !Bukkit.hasWhitelist()
                || !Bukkit.getPluginManager().isPluginEnabled("Essentials")
                || Bukkit.getPluginManager().getPlugin("SftTestLedger") != null))
            throw new IllegalStateException("Requires isolated Essentials payment fixture");
        Bukkit.getPluginManager().registerEvents(this, this);
        active = Bukkit.getPluginManager().isPluginEnabled("SlimefunLegacyTranslation");
        Bukkit.getScheduler().runTaskLater(this, () -> {
            template = SlimefunItem.getById("SYNTHETIC_DIAMOND").getItem().clone();
            template.setAmount(1);
            var result = template.clone();
            result.setAmount(4);
            require(Bukkit.addRecipe(new ShapelessRecipe(new NamespacedKey(this, "test"), result)
                    .addIngredient(Material.DIRT)), "recipe");
            var ingot = SlimefunItem.getById("REINFORCED_ALLOY_INGOT").getItem().clone();
            require(Bukkit.addRecipe(new ShapelessRecipe(new NamespacedKey(this, "blocked"), ingot)
                    .addIngredient(Material.GRANITE)), "blocked recipe");
            int port = Bukkit.getPort();
            var registry = ((CraftServer) Bukkit.getServer()).getServer().registryAccess();
            Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                try {
                    String role = System.getProperty("sft.bridge");
                    if ("buy".equals(System.getProperty("sft.essentials")))
                        new Wire(this, "SftMerchant", template, false).connect(port, registry, null, -1);
                    if (role != null) Bridge.run(new Wire(this, "SftWireTest", template, active), registry, role);
                    else if (group) new Group(this, template, active).run(port, registry);
                    else new Wire(this, "SftWireTest", template, active).connect(port, registry, null, -1);
                } catch (Throwable t) {
                    getLogger().log(Level.SEVERE, "WIRE FAIL", t);
                }
            });
        }, group ? (Boolean.getBoolean("sft.fullBundle") ? 2400 : 480) : 65);
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    void reportTicks() {
        measuring = false;
        if (ticks.isEmpty()) throw new IllegalStateException("No tick samples");
        long elapsed = System.nanoTime() - start;
        Collections.sort(ticks);
        getLogger().info("WIRE ticks=" + ticks.size() + " p95ms=" + ticks.get((int)(ticks.size()*0.95))
                + " p99ms=" + ticks.get((int)(ticks.size()*0.99)) + " elapsedMs=" + elapsed / 1000000
                + " maxms=" + ticks.getLast() + " over50ms=" + ticks.stream().filter(t -> t > 50).count());
        ticks.clear();
    }
}
