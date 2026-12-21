package test;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import static net.minecraft.core.component.DataComponents.*;

final class PacketProbe {
    static Object field(Object instance, String name) throws Exception {
        var f = instance.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(instance);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void translated(ItemStack item) {
        require(item.getCount() == 17 && item.get(CUSTOM_NAME).getString().equals("English test ingot"), "name/count");
        require(item.get(LORE).lines().getFirst().getString().equals("Lookup only"), "lore");
    }

    private static void checkUnnamed(ItemStack input, String key, Class<?> type) throws Exception {
        var template = input.copy();
        template.remove(CUSTOM_NAME);
        var id = "REINFORCED_ALLOY_INGOT";
        var constructor = type.getDeclaredConstructor(String.class, Map.class, boolean.class);
        constructor.setAccessible(true);
        var build = type.getClassLoader().loadClass(type.getName() + "$Rule").getDeclaredMethod(
                "build", ItemStack.class, String.class, String.class, String.class, String.class, List.class);
        build.setAccessible(true);
        var name = template.getHoverName().getString();
        var rule = build.invoke(null, template, key, id, name, name, List.of("Test lore"));
        require(rule != null, "missing rule for tagged template without custom name");
        require(build.invoke(null, template, key, "OTHER_ID", name, name, List.of("Test lore")) == null,
                "mismatched template identity");
        var channel = new EmbeddedChannel((ChannelHandler) constructor.newInstance(key, Map.of(id, rule), true));
        var before = template.copy();
        channel.writeOutbound(new ClientboundSetCursorItemPacket(template));
        var out = ((ClientboundSetCursorItemPacket) channel.readOutbound()).contents();
        require(out.get(CUSTOM_NAME) == null && Objects.equals(out.get(ITEM_NAME), template.get(ITEM_NAME))
                && out.get(LORE).lines().getFirst().getString().equals("Test lore"), "native name lost");
        require(ItemStack.matches(before, template), "lore-only override mutated source");
        for (var component : List.of(CUSTOM_NAME, ITEM_NAME)) {
            var edited = template.copy();
            edited.set(component, Component.literal("External name"));
            var packet = new ClientboundSetCursorItemPacket(edited);
            channel.writeOutbound(packet);
            require(channel.readOutbound() == packet, "external name replaced");
        }
        var vanilla = template.copy();
        vanilla.remove(CUSTOM_DATA);
        var plain = new ClientboundSetCursorItemPacket(vanilla);
        channel.writeOutbound(plain);
        require(channel.readOutbound() == plain && !channel.finishAndReleaseAll(), "untagged item changed");
    }

    static boolean ready() throws Exception {
        var plugin = Bukkit.getPluginManager().getPlugin("SlimefunLegacyTranslation");
        var sessions = field(plugin, "sessions");
        return sessions != null && field(sessions, "rules") != null;
    }

    static void check() throws Exception {
        var plugin = Bukkit.getPluginManager().getPlugin("SlimefunLegacyTranslation");
        var sessions = field(plugin, "sessions");
        var catalogs = (Map<?, ?>) field(sessions, "rules");
        var english = (Map<?, ?>) catalogs.get("en");
        require(english != null && english.containsKey("REINFORCED_ALLOY_INGOT"), "missing English fixture");
        var type = plugin.getClass().getClassLoader().loadClass("dev.albionmc.translation.InventoryView");
        var ctor = type.getDeclaredConstructor(String.class, Map.class, boolean.class);
        ctor.setAccessible(true);
        var channel = new EmbeddedChannel((ChannelHandler) ctor.newInstance(
                field(sessions, "key"), english, true));
        var input = CraftItemStack.asNMSCopy(SlimefunItem.getById("REINFORCED_ALLOY_INGOT").getItem());
        input.setCount(17);
        checkUnnamed(input, (String) field(sessions, "key"), type);
        var snapshot = CraftItemStack.asBukkitCopy(input).serializeAsBytes();
        var other = CraftItemStack.asNMSCopy(SlimefunItem.getById("STEEL_INGOT").getItem());
        var packet = new ClientboundContainerSetContentPacket(4, 73, List.of(input, other, ItemStack.EMPTY), input);
        channel.writeOutbound(packet);
        ClientboundContainerSetContentPacket view = channel.readOutbound();
        require(view != packet && view.items().get(1) == other && view.items().get(2).isEmpty(), "copy isolation");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), ((CraftServer) Bukkit.getServer()).getServer().registryAccess());
        try {
            var codec = ClientboundContainerSetContentPacket.STREAM_CODEC;
            codec.encode(buffer, view);
            var decoded = codec.decode(buffer);
            require(decoded.containerId() == 4 && decoded.stateId() == 73 && decoded.items().size() == 3, "container");
            translated(decoded.items().getFirst());
            translated(decoded.carriedItem());
        } finally {
            buffer.release();
        }
        var slot = new ClientboundContainerSetSlotPacket(4, 77, 3, input);
        channel.writeOutbound(slot, new ClientboundSetCursorItemPacket(input), new ClientboundSetPlayerInventoryPacket(6, input));
        ClientboundContainerSetSlotPacket single = channel.readOutbound();
        require(single.getSlot() == 3 && single.getContainerId() == 4 && single.getStateId() == 77, "slot");
        translated(single.getItem());
        translated(((ClientboundSetCursorItemPacket) channel.readOutbound()).contents());
        ClientboundSetPlayerInventoryPacket inventory = channel.readOutbound();
        require(inventory.slot() == 6, "player slot");
        translated(inventory.contents());
        var custom = input.copy();
        custom.set(CUSTOM_NAME, Component.literal("Renamed"));
        var renamed = new ClientboundSetCursorItemPacket(custom);
        channel.writeOutbound(renamed);
        require(channel.readOutbound() == renamed, "rename");
        var rune = CraftItemStack.asNMSCopy(SlimefunItem.getById("ANCIENT_RUNE_ENCHANTMENT").getItem());
        var originalLore = rune.get(LORE).lines();
        var charge = Component.literal("Charge: 27 J");
        var owner = Component.literal("Owner: Test");
        rune.set(LORE, new net.minecraft.world.item.component.ItemLore(List.of(originalLore.getFirst(), charge, owner)));
        channel.writeOutbound(new ClientboundSetCursorItemPacket(rune));
        var lines = ((ClientboundSetCursorItemPacket) channel.readOutbound()).contents().get(LORE).lines();
        require(lines.getFirst().getString().equals("Drop onto an item") && lines.get(1).equals(charge)
                && lines.get(2).equals(owner) && lines.size() == 3, "dynamic lore");
        require(rune.get(LORE).lines().getFirst().equals(originalLore.getFirst()), "original rune");
        if (Boolean.getBoolean("sft.bedrockFixtures"))
            BedrockFixtures.export(channel, slot, single, custom, rune);
        var creative = new ClientboundGameEventPacket(ClientboundGameEventPacket.CHANGE_GAME_MODE, GameType.CREATIVE.getId());
        channel.writeOutbound(creative, packet, slot);
        require(channel.readOutbound() == creative && channel.readOutbound() == packet && channel.readOutbound() == slot, "creative");
        channel.writeInbound(packet);
        require(channel.readInbound() == packet, "inbound");
        require(Arrays.equals(snapshot, CraftItemStack.asBukkitCopy(input).serializeAsBytes()), "original metadata");
        require(Arrays.equals(snapshot, CraftItemStack.asBukkitCopy(slot.getItem()).serializeAsBytes()), "slot metadata");
        require(!channel.finishAndReleaseAll(), "extra output");
        plugin.getLogger().info("PASS outbound packet and codec checks");
        var load = new ClientboundContainerSetContentPacket(2, 10, Collections.nCopies(54, input), input);
        var handler = (ChannelHandler) ctor.newInstance(field(sessions, "key"), english, true);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            var stress = new EmbeddedChannel(handler);
            long start = System.nanoTime();
            for (int n = 0; n < 2000; n++) {
                stress.writeOutbound(load);
                ClientboundContainerSetContentPacket out = stress.readOutbound();
                require(out.items().size() == 54, "load slot count");
                for (var stack : out.items()) translated(stack);
                translated(out.carriedItem());
            }
            require(!stress.finishAndReleaseAll(), "extra stress output");
            plugin.getLogger().info("PASS 110000 display stacks in " + (System.nanoTime() - start) / 1000000 + " ms");
        });
    }
}
