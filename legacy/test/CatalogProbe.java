package test;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.world.item.component.ItemLore;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import static net.minecraft.core.component.DataComponents.*;
import static test.PacketProbe.field;

/** Disposable server only. Pass each registered template through the real renderer. */
final class CatalogProbe extends BukkitRunnable {
    private final StackProbe probe;
    private EmbeddedChannel channel;
    private Iterator<SlimefunItem> items;
    private Map<?, ?> english, original;
    private int ticks, checked, rendered, preserved, failures, taggedUnnamed, vanilla;
    private static final Set<String> VANILLA_RECIPES = Set.of(
            "CHAIN_HELMET", "CHAIN_CHESTPLATE", "CHAIN_LEGGINGS", "CHAIN_BOOTS", "ENCHANTED_GOLDEN_APPLE",
            "ELYTRA", "TRIDENT", "TOTEM_OF_UNDYING", "SLIME_BALL", "GUNPOWDER");
    private final Set<String> seen = new HashSet<>();

    CatalogProbe(StackProbe probe) { this.probe = probe; }

    public void run() {
        try {
            if (channel == null) {
                if (++ticks > 3600) throw new IllegalStateException("No inventory renderer");
                if (!PacketProbe.ready()) return;
                var plugin = Bukkit.getPluginManager().getPlugin("SlimefunLegacyTranslation");
                var sessions = field(plugin, "sessions");
                var catalogs = field(plugin, "catalog");
                checkEnglishDefaults(catalogs.getClass());
                english = (Map<?, ?>) ((Map<?, ?>) field(catalogs, "catalogs")).get("en");
                original = (Map<?, ?>) field(catalogs, "source");
                var rules = (Map<?, ?>) ((Map<?, ?>) field(sessions, "rules")).get("en");
                var type = plugin.getClass().getClassLoader().loadClass("dev.albionmc.translation.InventoryView");
                var ctor = type.getDeclaredConstructor(String.class, Map.class, boolean.class);
                ctor.setAccessible(true);
                channel = new EmbeddedChannel((ChannelHandler) ctor.newInstance(field(sessions, "key"), rules, true));
                items = List.copyOf(Slimefun.getRegistry().getAllSlimefunItems()).iterator();
            }
            for (int n = 0; n < 48 && items.hasNext(); n++) {
                var item = items.next();
                try { check(item); }
                catch (Exception | AssertionError ex) {
                    if (++failures <= 20) probe.getLogger().warning(item.getId() + " " + ex);
                }
                checked++;
            }
            if (items.hasNext()) return;
            if (channel.finishAndReleaseAll() || !seen.equals(english.keySet()) || rendered == 0
                    || preserved != checked) failures++;
            probe.getLogger().info("CATALOG preserved=" + preserved + " taggedUnnamed=" + taggedUnnamed
                    + " vanilla=" + vanilla);
            probe.getLogger().info("CATALOG " + (failures == 0 ? "PASS" : "FAIL") + " checked=" + checked
                    + " rendered=" + rendered + " failures=" + failures);
            cancel();
        } catch (Exception | LinkageError error) {
            cancel();
            throw new IllegalStateException("Catalog probe failed", error);
        }
    }

    // Exercise the built-in defaults even when the packet audit uses a full override file.
    private static void checkEnglishDefaults(Class<?> catalog) throws Exception {
        var text = catalog.getClassLoader().loadClass(catalog.getName() + "$Text");
        var constructor = text.getDeclaredConstructor(String.class, List.class);
        constructor.setAccessible(true);
        var defaults = catalog.getDeclaredMethod("defaults", String.class, text);
        defaults.setAccessible(true);
        String id = "SUPREME_CARD_AMETHYST";
        String line = "Change to Production Ametista";
        var source = constructor.newInstance("Card Machine Ametista", List.of("Charge: 49 J", line, "Owner: Alice"));
        var translated = constructor.newInstance("Amethyst Machine Card",
                List.of("Charge: 49 J", "Switch production to Amethyst", "Owner: Alice"));
        var customized = constructor.newInstance("Staff Ametista", List.of("Owner: Alice", "Modified " + line));
        if (!translated.equals(defaults.invoke(null, id, source))
                || !customized.equals(defaults.invoke(null, id, customized))
                || !source.equals(defaults.invoke(null, "OTHER_CARD_AMETHYST", source))
                || !translated.equals(defaults.invoke(null, id, translated)))
            throw new IllegalStateException("English defaults changed unrelated or customized text");
    }

    private void check(SlimefunItem item) throws Exception {
        String id = item.getId();
        Object expected = english.get(id);
        if (expected == null || !seen.add(id)) throw new AssertionError("Missing or duplicate ID");
        boolean change = !expected.equals(original.get(id));
        var template = item.getItem();
        byte[] snapshot = template.serializeAsBytes();
        String tag = template.getItemMeta().getPersistentDataContainer().get(
                Slimefun.getItemDataService().getKey(), org.bukkit.persistence.PersistentDataType.STRING);
        var input = CraftItemStack.asNMSCopy(template);
        if (tag == null && VANILLA_RECIPES.contains(id) && input.get(CUSTOM_NAME) == null) {
            // No ID on the wire. A material match would also rewrite ordinary vanilla items.
            change = false;
            vanilla++;
        } else if (!id.equals(tag)) {
            throw new AssertionError("Unknown or mismatched Legacy identity");
        } else if (input.get(CUSTOM_NAME) == null) {
            taggedUnnamed++;
        }
        var packet = new ClientboundContainerSetSlotPacket(1, 2, 3, input);
        var before = packet.getItem().copy();
        channel.writeOutbound(packet);
        ClientboundContainerSetSlotPacket result = channel.readOutbound();
        if (!net.minecraft.world.item.ItemStack.matches(before, packet.getItem()))
            throw new AssertionError("Source changed");
        if ((result != packet) != change) throw new AssertionError("Unexpected projection " + change);
        if (!Arrays.equals(snapshot, template.serializeAsBytes())
                || !net.minecraft.world.item.ItemStack.matches(input, CraftItemStack.asNMSCopy(item.getItem())))
            throw new AssertionError("Registered template changed");
        if (change) {
            // An anvil name must suppress both display fields, even when the ID still matches.
            var renamed = input.copy();
            renamed.set(CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Renamed " + id));
            var custom = new ClientboundContainerSetSlotPacket(1, 2, 3, renamed);
            channel.writeOutbound(custom);
            if (channel.readOutbound() != custom
                    || !net.minecraft.world.item.ItemStack.matches(renamed, custom.getItem()))
                throw new AssertionError("Renamed item changed");
        }
        preserved++;
        if (!change) return;
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), ((CraftServer) Bukkit.getServer()).getServer().registryAccess());
        try {
            var codec = ClientboundContainerSetSlotPacket.STREAM_CODEC;
            codec.encode(buf, result);
            var decoded = codec.decode(buf);
            if (buf.isReadable() || decoded.getContainerId() != 1 || decoded.getStateId() != 2 || decoded.getSlot() != 3)
                throw new AssertionError("Slot envelope changed");
            var display = decoded.getItem();
            var lines = display.getOrDefault(LORE, ItemLore.EMPTY).lines().stream().map(c -> c.getString()).toList();
            if (!display.getHoverName().getString().equals(field(expected, "name"))
                    || !lines.equals(field(expected, "lore"))) throw new AssertionError("Wrong text");
            for (var key : List.of(CUSTOM_NAME, LORE)) {
                display.remove(key);
                before.remove(key);
            }
            if (!net.minecraft.world.item.ItemStack.matches(before, display))
                throw new AssertionError("Non-display component or amount changed");
            rendered++;
        } finally { buf.release(); }
    }
}
