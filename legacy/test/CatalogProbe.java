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
    private int ticks, checked, rendered, failures;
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
            if (!seen.equals(english.keySet()) || rendered == 0 || channel.finishAndReleaseAll()) failures++;
            probe.getLogger().info("CATALOG " + (failures == 0 ? "PASS" : "FAIL") + " checked=" + checked
                    + " rendered=" + rendered + " failures=" + failures);
            cancel();
        } catch (Exception | LinkageError error) {
            cancel();
            throw new IllegalStateException("Catalog probe failed", error);
        }
    }

    private void check(SlimefunItem item) throws Exception {
        String id = item.getId();
        Object expected = english.get(id);
        if (expected == null || !seen.add(id)) throw new AssertionError("Missing or duplicate ID");
        boolean change = !expected.equals(original.get(id));
        var input = CraftItemStack.asNMSCopy(item.getItem());
        var packet = new ClientboundContainerSetSlotPacket(1, 2, 3, input);
        var before = packet.getItem().copy();
        channel.writeOutbound(packet);
        ClientboundContainerSetSlotPacket result = channel.readOutbound();
        if (!net.minecraft.world.item.ItemStack.matches(before, packet.getItem()))
            throw new AssertionError("Source changed");
        if ((result != packet) != change) throw new AssertionError("Unexpected projection " + change);
        if (!change) return;
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), ((CraftServer) Bukkit.getServer()).getServer().registryAccess());
        try {
            var codec = ClientboundContainerSetSlotPacket.STREAM_CODEC;
            codec.encode(buf, result);
            var display = codec.decode(buf).getItem();
            var lines = display.getOrDefault(LORE, ItemLore.EMPTY).lines().stream().map(c -> c.getString()).toList();
            if (!display.get(CUSTOM_NAME).getString().equals(field(expected, "name"))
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
