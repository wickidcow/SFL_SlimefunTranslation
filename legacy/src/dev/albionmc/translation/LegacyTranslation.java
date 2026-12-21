package dev.albionmc.translation;

import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class LegacyTranslation extends JavaPlugin {
    private Catalog catalog;
    private InventorySessions sessions;

    void startViews(java.util.Map<String, Catalog.Text> source, java.util.Map<String, java.util.Map<String, Catalog.Text>> catalogs) {
        sessions = new InventorySessions(this);
        sessions.prepare(source, catalogs);
    }

    @Override
    public void onDisable() {
        if (sessions != null) sessions.close();
    }

    @Override
    public void onEnable() {
        var manager = getServer().getPluginManager();
        Plugin core = manager.getPlugin("Slimefun");
        if (!legacy(core) || manager.getPlugin("SlimefunTranslation") != null) {
            getLogger().severe("Requires Slimefun Legacy alone. Remove the old SlimefunTranslation plugin.");
            manager.disablePlugin(this);
            return;
        }
        catalog = new Catalog(this);
        catalog.runTaskTimer(this, 20L, 1L);
    }

    private boolean legacy(Plugin core) {
        if (core == null || !core.isEnabled()
                || !"https://github.com/wickidcow/Slimefun-Legacy".equals(core.getPluginMeta().getWebsite())
                || !"io.github.thebusybiscuit.slimefun4.implementation.Slimefun".equals(core.getClass().getName()))
            return false;
        try {
            var loader = core.getClass().getClassLoader();
            return Class.forName("io.github.thebusybiscuit.slimefun4.core.services.stability.ItemPresentationDoctor",
                    false, loader).getClassLoader() == loader;
        } catch (ClassNotFoundException | LinkageError missing) {
            return false;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return false;
        catalog.show(sender, args[0]);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
