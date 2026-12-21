package test;

import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;

// Only synthetic copies of registered templates, never a player inventory.
final class BedrockFixtures {
    static void export(EmbeddedChannel channel, ClientboundContainerSetSlotPacket original,
            ClientboundContainerSetSlotPacket english, ItemStack renamed, ItemStack rune) throws Exception {
        if (!Boolean.getBoolean("sft.disposable") || !"127.0.0.1".equals(Bukkit.getIp())
                || Bukkit.getOnlineMode() || !Bukkit.getOnlinePlayers().isEmpty())
            throw new IllegalStateException("Requires empty disposable loopback server");
        var root = Bukkit.getPluginManager().getPlugin("StackProbe").getDataFolder().toPath();
        var dir = Files.createDirectory(Files.createDirectories(root).resolve("bedrock"));
        var stack = original.getItem().copyWithCount(9);
        var full = new ClientboundContainerSetContentPacket(4, 78, List.of(stack), stack.copyWithCount(2));
        var edited = new ClientboundContainerSetSlotPacket(4, 77, 3, renamed);
        var dynamic = new ClientboundContainerSetSlotPacket(4, 77, 3, rune);
        write(dir, "original", original);
        write(dir, "english", english);
        write(dir, "baseline", full);
        channel.writeOutbound(edited, dynamic, full);
        if (channel.readOutbound() != edited) throw new AssertionError("renamed slot");
        write(dir, "renamed", edited);
        write(dir, "dynamic", channel.readOutbound());
        write(dir, "survival", channel.readOutbound());
        change(channel, GameType.CREATIVE);
        channel.writeOutbound(original, full);
        write(dir, "creative", channel.readOutbound());
        write(dir, "bypass", channel.readOutbound());
        change(channel, GameType.SURVIVAL);
        channel.writeOutbound(full);
        write(dir, "restored", channel.readOutbound());
        Files.writeString(dir.resolve("protocol"), Integer.toString(SharedConstants.getProtocolVersion()));
    }

    private static void change(EmbeddedChannel channel, GameType mode) {
        var event = new ClientboundGameEventPacket(ClientboundGameEventPacket.CHANGE_GAME_MODE, mode.getId());
        channel.writeOutbound(event);
        if (channel.readOutbound() != event) throw new AssertionError(mode);
    }

    private static void write(Path dir, String name, Object packet) throws Exception {
        var registry = ((CraftServer) Bukkit.getServer()).getServer().registryAccess();
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registry);
        try {
            if (packet instanceof ClientboundContainerSetSlotPacket slot)
                ClientboundContainerSetSlotPacket.STREAM_CODEC.encode(buffer, slot);
            else if (packet instanceof ClientboundContainerSetContentPacket content)
                ClientboundContainerSetContentPacket.STREAM_CODEC.encode(buffer, content);
            else throw new AssertionError(name);
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            Files.write(dir.resolve(name + ".bin"), bytes);
        } finally {
            buffer.release();
        }
    }
}
