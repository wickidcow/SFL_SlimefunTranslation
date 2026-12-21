package test;

import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.nio.file.Files;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

// Disposable test servers only. Never reads player inventories or world storage.
public final class StackProbe extends JavaPlugin {
    private final Map<String, byte[]> before = new HashMap<>();

    public void onEnable() {
        if (Boolean.getBoolean("sft.catalogTest")) {
            new CatalogProbe(this).runTaskTimer(this, 100, 1);
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, () -> {
            for (var item : Slimefun.getRegistry().getAllSlimefunItems())
                before.put(item.getId(), item.getItem().serializeAsBytes());
        }, 5);
        awaitCatalog(0);
    }

    private void awaitCatalog(int seconds) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                if (Bukkit.getPluginManager().isPluginEnabled("SlimefunLegacyTranslation") && !PacketProbe.ready()) {
                    if (seconds >= 180) throw new IllegalStateException("Timed out waiting for inventory rules");
                    awaitCatalog(seconds + 1);
                    return;
                }
                check();
            } catch (Exception ex) {
                throw new IllegalStateException("Stack probe failed", ex);
            }
        }, seconds == 0 ? 320 : 20);
    }

    private void check() throws Exception {
        boolean active = Bukkit.getPluginManager().isPluginEnabled("SlimefunLegacyTranslation");
        if (active) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "sft status");
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "sft REINFORCED_ALLOY_INGOT");
            PacketProbe.check();
        }
        int checked = 0;
        for (var item : Slimefun.getRegistry().getAllSlimefunItems()) {
            if (!Arrays.equals(before.get(item.getId()), item.getItem().serializeAsBytes()))
                throw new AssertionError("Template changed: " + item.getId());
            checked++;
        }
        if (checked == 0 || checked != before.size()) throw new AssertionError("Registry changed");
        Files.createDirectories(getDataFolder().toPath());
        for (String id : List.of("REINFORCED_ALLOY_INGOT", "COMPRESSED_CARBON", "STEEL_INGOT")) {
            var template = SlimefunItem.getById(id).getItem();
            var fresh = ItemStack.deserializeBytes(template.serializeAsBytes());
            fresh.setAmount(1);
            var file = getDataFolder().toPath().resolve(id + ".bin");
            if (Files.exists(file)) {
                var bytes = Files.readAllBytes(file);
                var old = ItemStack.deserializeBytes(bytes);
                if (!old.isSimilar(fresh) || !Arrays.equals(bytes, fresh.serializeAsBytes()))
                    throw new AssertionError("Incompatible across restart: " + id);
                var inv = Bukkit.createInventory(null, 9);
                if (!inv.addItem(old, fresh.clone()).isEmpty() || inv.getItem(0).getAmount() != 2
                        || Arrays.stream(inv.getContents()).filter(Objects::nonNull).count() != 1)
                    throw new AssertionError("Merge failed: " + id);
                getLogger().info("MERGED " + id);
            }
            Files.write(file, fresh.serializeAsBytes());
        }
        getLogger().info("PASS templates=" + checked + " translation=" + active);
    }
}
