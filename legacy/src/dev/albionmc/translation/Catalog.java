package dev.albionmc.translation;

import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.scheduler.BukkitRunnable;

final class Catalog extends BukkitRunnable {
    record Text(String name, List<String> lore) {}
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private final LegacyTranslation plugin;
    private final Map<String, Text> source = new HashMap<>();
    private volatile Map<String, Text> english = Map.of();
    private volatile String status = "Reading registered templates";
    private List<SlimefunItem> items;
    private int index;
    private int skipped;

    Catalog(LegacyTranslation plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        long start = System.nanoTime();
        if (items == null) items = List.copyOf(Slimefun.getRegistry().getAllSlimefunItems());
        for (int n = 0; n < 16 && index < items.size(); n++) {
            var item = items.get(index++);
            try {
                var meta = item.getItem().clone().getItemMeta();
                Component name = meta == null ? null : meta.displayName();
                List<Component> lore = meta == null ? null : meta.lore();
                source.put(item.getId(), new Text(name == null ? item.getId() : PLAIN.serialize(name),
                        lore == null ? List.of() : lore.stream().map(PLAIN::serialize).toList()));
            } catch (RuntimeException ex) {
                skipped++;
                if (skipped <= 3) plugin.getLogger().log(Level.WARNING, "Skipping " + item.getId(), ex);
            }
            if (System.nanoTime() - start >= 500_000L) break;
        }
        if (index < items.size()) return;
        cancel();
        items = null;
        status = "Loading English overrides";
        // No further writes to source. Only plain strings cross to the worker.
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, this::publish);
    }

    private void publish() {
        var dir = plugin.getDataFolder().toPath();
        var gson = new GsonBuilder().setPrettyPrinting().create();
        Map<String, Text> result = new HashMap<>(source);
        String summary = source.size() + " registered entries, " + skipped + " skipped";
        try {
            Files.createDirectories(dir);
            var tmp = dir.resolve("reference.json.tmp");
            Files.writeString(tmp, gson.toJson(new TreeMap<>(source)));
            Files.move(tmp, dir.resolve("reference.json"), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            var file = dir.resolve("en.json");
            if (Files.exists(file)) {
                Map<String, Text> overrides = gson.fromJson(Files.readString(file),
                        new TypeToken<Map<String, Text>>() {});
                for (var entry : overrides.entrySet()) {
                    var original = source.get(entry.getKey());
                    var value = entry.getValue();
                    if (original == null || value == null) continue;
                    result.put(entry.getKey(), new Text(value.name == null ? original.name : value.name,
                            value.lore == null ? original.lore : List.copyOf(value.lore)));
                }
            }
        } catch (IOException | RuntimeException ex) {
            result = source;
            summary += " (using registered text, check logs)";
            plugin.getLogger().log(Level.WARNING, "Catalog file error", ex);
        }
        english = Map.copyOf(result);
        status = summary;
        plugin.getLogger().info(summary);
        if (plugin.isEnabled() && "26.3".equals(org.bukkit.Bukkit.getMinecraftVersion())) {
            plugin.getServer().getScheduler().runTask(plugin, () -> plugin.startViews(source, english));
        }
    }

    void show(CommandSender sender, String id) {
        if ("status".equalsIgnoreCase(id) || english.isEmpty()) {
            sender.sendMessage(Component.text(status));
            return;
        }
        Text text = english.get(id);
        if (text == null) text = english.get(id.toUpperCase(Locale.ROOT));
        if (text == null) {
            sender.sendMessage(Component.text("Unknown Slimefun Legacy ID"));
            return;
        }
        sender.sendMessage(Component.text(text.name));
        text.lore.stream().limit(40).forEach(line -> sender.sendMessage(Component.text(line)));
    }
}
