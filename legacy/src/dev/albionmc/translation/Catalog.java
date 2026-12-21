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
    private volatile Map<String, Map<String, Text>> catalogs = Map.of();

    static <T> T select(Map<String, T> catalogs, Locale locale) {
        String language = locale.getLanguage().toLowerCase(Locale.ROOT);
        String region = language + "_" + locale.getCountry().toLowerCase(Locale.ROOT);
        return catalogs.getOrDefault(region, catalogs.getOrDefault(language, catalogs.get("en")));
    }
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
                var template = item.getItem().clone();
                var meta = template.getItemMeta();
                Component name = meta == null ? null : meta.displayName();
                List<Component> lore = meta == null ? null : meta.lore();
                // Vanilla-backed recipes and guide icons may lack a custom name.
                String label = name == null ? template.getI18NDisplayName() : PLAIN.serialize(name);
                source.put(item.getId(), new Text(label == null ? item.getId() : label,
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

    private Map<String, Text> read(java.nio.file.Path file, Map<String, Text> fallback) {
        var result = new HashMap<>(fallback);
        try {
            if (Files.size(file) > 8_388_608) throw new IOException("Catalog exceeds 8 MiB");
            Map<String, Text> overrides = new GsonBuilder().create().fromJson(Files.readString(file),
                    new TypeToken<Map<String, Text>>() {});
            for (var entry : overrides.entrySet()) {
                var original = fallback.get(entry.getKey());
                var value = entry.getValue();
                if (original == null || value == null) continue;
                var name = value.name == null ? original.name : value.name;
                var lore = value.lore == null ? original.lore : List.copyOf(value.lore);
                if (name.isBlank() || name.length() > 256 || lore.size() > 64
                        || lore.stream().anyMatch(line -> line.length() > 256)) {
                    plugin.getLogger().warning("Invalid translation for " + entry.getKey() + " in " + file);
                    continue;
                }
                result.put(entry.getKey(), new Text(name, lore));
            }
            return Map.copyOf(result);
        } catch (IOException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Ignoring invalid catalog " + file, ex);
            return fallback;
        }
    }

    // Match the addon's original text exactly. Preserve newer translations and server customizations.
    private record Correction(String from, String to) {
        String apply(String value) {
            return from.equals(value) ? to : value;
        }
    }

    private static final Map<String, Correction> SUPREME_NAMES = Map.ofEntries(
            Map.entry("SUPREME_CORE_ACACIA_LOG", new Correction("Acácia Suprema", "Supreme Acacia Log")),
            Map.entry("SUPREME_CORE_BIRCH_LOG", new Correction("Bétula Supremo", "Supreme Birch Log")),
            Map.entry("SUPREME_CORE_CRIMSON_STEM", new Correction("Crimson Supremo", "Supreme Crimson Stem")),
            Map.entry("SUPREME_CORE_DARK_OAK_LOG", new Correction("Dark Supremo", "Supreme Dark Oak Log")),
            Map.entry("SUPREME_CORE_JUNGLE_LOG", new Correction("Jungle Suprema", "Supreme Jungle Log")),
            Map.entry("SUPREME_CORE_OAK_LOG", new Correction("Carvalho Supremo", "Supreme Oak Log")),
            Map.entry("SUPREME_CORE_SPRUCE_LOG", new Correction("Pinheiro Supremo", "Supreme Spruce Log")),
            Map.entry("SUPREME_CORE_WARPED_STEM", new Correction("Warped Supremo", "Supreme Warped Stem")),
            Map.entry("SUPREME_CORE_WITHER_ROSE", new Correction("Rosa Suprema", "Supreme Wither Rose")),
            Map.entry("SUPREME_CORE_SWEET_BERRIES", new Correction("Supreme Barries", "Supreme Sweet Berries")),
            Map.entry("SUPREME_CARD_AMETHYST", new Correction("Card Machine Ametista", "Amethyst Machine Card")),
            Map.entry("SUPREME_CARD_LAPIS", new Correction("Card Machine Lapiz", "Lapis Lazuli Machine Card")),
            Map.entry("SUPREME_CARD_SULFATE", new Correction("Card de Sulfate", "Sulfate Machine Card")));

    private static final Correction COLLECTOR = new Correction("Used to capture MobTech (Bees and IronGolen)",
            "Used to capture MobTech (Bees and Iron Golems)");
    private static final Map<String, Correction> SUPREME_LORE = Map.of(
            "SUPREME_CORE_SWEET_BERRIES", new Correction("A super barries", "A cluster of supreme sweet berries"),
            "SUPREME_CARD_AMETHYST", new Correction("Change to Production Ametista", "Switch production to Amethyst"),
            "SUPREME_CARD_LAPIS", new Correction("Change to Production Lapiz", "Switch production to Lapis Lazuli"),
            "SUPREME_CARD_SULFATE", new Correction("Change to Production Sulfate", "Switch production to Sulfate"),
            "SUPREME_MOB_COLLECTOR_TOOL_I", COLLECTOR,
            "SUPREME_MOB_COLLECTOR_TOOL_II", COLLECTOR,
            "SUPREME_MOB_COLLECTOR_TOOL_III", COLLECTOR);

    private static Text defaults(String id, Text original) {
        var title = SUPREME_NAMES.get(id);
        var description = SUPREME_LORE.get(id);
        String name = title == null ? original.name : title.apply(original.name);
        if (id.startsWith("JEG_MULTI_BLOCK_BUILDER_ITEM_") && name.endsWith("建造器"))
            name = name.substring(0, name.length() - 3) + " Builder";
        boolean grenade = id.endsWith("_GRENADE") && name.equals("化学手榴弹");
        if (grenade) name = "Chemical Grenade";
        if (id.equals("SUPREME_SHOVEL_EPIC") && name.isBlank()) name = "Epic Shovel";
        List<String> changed = null;
        for (int i = 0; i < original.lore.size(); i++) {
            String line = original.lore.get(i);
            String replacement = description == null ? line : description.apply(line);
            if (line.startsWith("⇨ ⚡ ") && line.endsWith(" J 可存储"))
                replacement = line.substring(0, line.length() - 3) + "Capacity";
            if (grenade && line.startsWith("包含特殊物质: "))
                replacement = "Contains: " + line.substring("包含特殊物质: ".length());
            if (!line.equals(replacement)) {
                if (changed == null) changed = new ArrayList<>(original.lore);
                changed.set(i, replacement);
            }
        }
        if (changed == null && name.equals(original.name)) return original;
        return new Text(name, changed == null ? original.lore : List.copyOf(changed));
    }

    private void publish() {
        var dir = plugin.getDataFolder().toPath();
        var loaded = new HashMap<String, Map<String, Text>>();
        var builtins = new HashMap<String, Text>();
        source.forEach((id, value) -> builtins.put(id, defaults(id, value)));
        var english = Map.copyOf(builtins);
        var file = dir.resolve("en.json");
        if (Files.isRegularFile(file)) english = read(file, english);
        loaded.put("en", english);
        try {
            var locales = Files.createDirectories(dir.resolve("locales"));
            try (var paths = Files.list(locales)) {
                var files = paths.filter(path -> Files.isRegularFile(path)
                        && path.getFileName().toString().matches("[a-z]{2,3}(_[a-z]{2})?[.]json"))
                        .sorted().limit(17).toList();
                if (files.size() > 16) plugin.getLogger().warning("Loading first 16 locale files only");
                for (var path : files.stream().limit(16).toList()) {
                    String key = path.getFileName().toString().split("[.]")[0];
                    if (key.equals("en")) continue;
                    var fallback = loaded.getOrDefault(key.split("_")[0], english);
                    var translated = read(path, fallback);
                    if (!translated.equals(fallback)) loaded.put(key, translated);
                }
            }
            var effective = dir.resolve("english.generated.json.tmp");
            Files.writeString(effective, new GsonBuilder().setPrettyPrinting().create().toJson(new TreeMap<>(english)));
            Files.move(effective, dir.resolve("english.generated.json"), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            var tmp = dir.resolve("reference.json.tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(new TreeMap<>(source)));
            Files.move(tmp, dir.resolve("reference.json"), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException ex) {
            plugin.getLogger().log(Level.WARNING, "Catalog file error", ex);
        }
        catalogs = Map.copyOf(loaded);
        status = source.size() + " registered entries, " + skipped + " skipped, languages " + new TreeSet<>(loaded.keySet());
        plugin.getLogger().info(status);
        if (plugin.isEnabled()) plugin.getServer().getScheduler().runTask(plugin, () -> {
            int registered = Slimefun.getRegistry().getAllSlimefunItems().size();
            plugin.getLogger().info("Current registry size: " + registered);
            if (registered != source.size()) plugin.getLogger().warning("Registry and catalog counts differ");
            if (Set.of("26.3", "26.4", "26.4.1").contains(org.bukkit.Bukkit.getMinecraftVersion()))
                plugin.startViews(source, catalogs);
        });
    }

    void show(CommandSender sender, String id) {
        if ("status".equalsIgnoreCase(id) || catalogs.isEmpty()) {
            sender.sendMessage(Component.text(status));
            return;
        }
        var selected = sender instanceof org.bukkit.entity.Player player
                ? select(catalogs, player.locale()) : catalogs.get("en");
        Text text = selected.get(id);
        if (text == null) text = selected.get(id.toUpperCase(Locale.ROOT));
        if (text == null) {
            sender.sendMessage(Component.text("Unknown Slimefun Legacy ID"));
            return;
        }
        sender.sendMessage(Component.text(text.name));
        text.lore.stream().limit(40).forEach(line -> sender.sendMessage(Component.text(line)));
    }
}
