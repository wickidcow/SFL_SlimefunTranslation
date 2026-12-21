package dev.albionmc.translation;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.netty.channel.Channel;
import java.util.*;
import org.bukkit.GameMode;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.scheduler.BukkitRunnable;

final class InventorySessions implements Listener {
    private record Session(Channel channel, InventoryView handler) {}
    private final LegacyTranslation plugin;
    private final String key = Slimefun.getItemDataService().getKey().toString();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private Map<String, Map<String, InventoryView.Rule>> rules;

    InventorySessions(LegacyTranslation plugin) {
        this.plugin = plugin;
    }

    void prepare(Map<String, Catalog.Text> source, Map<String, Map<String, Catalog.Text>> catalogs) {
        var languages = catalogs.entrySet().iterator();
        var compiled = new HashMap<String, Map<String, InventoryView.Rule>>();

        new BukkitRunnable() {
            private Iterator<Map.Entry<String, Catalog.Text>> entries = Collections.emptyIterator();
            private Map<String, InventoryView.Rule> current;
            public void run() {
                if (!entries.hasNext()) {
                    var language = languages.next();
                    current = new HashMap<>();
                    compiled.put(language.getKey(), current);
                    entries = language.getValue().entrySet().iterator();
                }
                long start = System.nanoTime();
                for (int i = 0; i < 64 && entries.hasNext(); i++) {
                    var entry = entries.next();
                    var id = entry.getKey();
                    var target = entry.getValue();
                    if (!target.equals(source.get(id))) {
                        var item = SlimefunItem.getById(id);
                        if (item != null) {
                            var rule = InventoryView.Rule.build(CraftItemStack.asNMSCopy(item.getItem()),
                                    key, id, source.get(id).name(), target.name(), target.lore());
                            if (rule != null) current.put(id, rule);
                        }
                    }
                    if (System.nanoTime() - start >= 500_000L) break;
                }
                if (entries.hasNext() || languages.hasNext()) return;
                compiled.replaceAll((language, map) -> Map.copyOf(map));
                cancel();
                rules = Map.copyOf(compiled);
                plugin.getLogger().info("English inventory overrides ready: " + rules.get("en").size() + ", catalogs " + rules.size());
                if (rules.values().stream().allMatch(Map::isEmpty)) return;
                plugin.getServer().getPluginManager().registerEvents(InventorySessions.this, plugin);
                var pending = new ArrayDeque<Player>(plugin.getServer().getOnlinePlayers());
                new BukkitRunnable() {
                    public void run() {
                        if (pending.isEmpty()) cancel();
                        else attach(pending.remove());
                    }
                }.runTaskTimer(plugin, 1, 1);
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    private static void refresh(Player player) {
        var handle = ((CraftPlayer) player).getHandle();
        // Open containers omit armor and offhand. Restore those slots as well.
        if (handle.containerMenu != handle.inventoryMenu) handle.inventoryMenu.sendAllDataToRemote();
        player.updateInventory();
    }

    private void attach(Player player) {
        if (!player.isOnline() || !player.hasPermission("sft.inventory") || sessions.containsKey(player.getUniqueId()))
            return;
        var channel = ((CraftPlayer) player).getHandle().connection.connection.channel;
        if (channel == null || !channel.isActive() || channel.pipeline().get("encoder") == null) return;
        var view = new InventoryView(key, Catalog.select(rules, player.locale()), player.getGameMode() == GameMode.SURVIVAL);
        channel.pipeline().addAfter("encoder", "sft_english", view);
        sessions.put(player.getUniqueId(), new Session(channel, view));
        refresh(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent event) {
        plugin.getServer().getScheduler().runTask(plugin, () -> attach(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void mode(PlayerGameModeChangeEvent event) {
        var player = event.getPlayer();
        var session = sessions.get(player.getUniqueId());
        if (session == null) return;
        session.handler.suspended = true;
        // Send originals before the client can enter creative, then refresh after the change.
        refresh(player);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (sessions.get(player.getUniqueId()) != session) return;
            session.handler.suspended = player.getGameMode() != GameMode.SURVIVAL;
            refresh(player);
        });
    }

    private final Set<UUID> pendingLocale = new HashSet<>();

    @EventHandler
    public void locale(PlayerLocaleChangeEvent event) {
        var player = event.getPlayer();
        var id = player.getUniqueId();
        var session = sessions.get(id);
        if (session == null || !pendingLocale.add(id)) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            pendingLocale.remove(id);
            if (sessions.get(id) == session && session.handler.select(Catalog.select(rules, player.locale())))
                refresh(player);
        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        detach(event.getPlayer().getUniqueId());
    }

    private void detach(UUID id) {
        var session = sessions.remove(id);
        if (session == null) return;
        session.handler.suspended = true;
        var pipeline = session.channel.pipeline();
        try {
            pipeline.remove(session.handler);
        } catch (NoSuchElementException alreadyClosed) {
            // Netty may have destroyed the pipeline before the quit event.
        }
    }

    void close() {
        for (var id : List.copyOf(sessions.keySet())) {
            detach(id);
            var player = plugin.getServer().getPlayer(id);
            if (player != null) refresh(player);
        }
    }
}
