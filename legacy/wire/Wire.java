package test;

import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.*;
import java.net.Socket;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.SharedConstants;
import net.minecraft.network.*;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.handshake.*;
import net.minecraft.network.protocol.login.*;
import net.minecraft.network.protocol.common.*;
import net.minecraft.network.protocol.configuration.*;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.bukkit.*;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import static net.minecraft.core.component.DataComponents.*;

final class Wire {
    final WirePlugin plugin;
    private final String name;

    Wire(WirePlugin plugin, String name, org.bukkit.inventory.ItemStack template, boolean active) {
        this.plugin = plugin;
        this.name = name;
        this.template = template;
        this.active = active;
    }

    java.util.logging.Logger getLogger() { return plugin.getLogger(); }
    void reportTicks() { plugin.reportTicks(); }

    Bridge bridge;
    private boolean serverOnly() { return bridge != null && bridge.server; }
    private boolean clientOnly() { return bridge != null && !bridge.server; }

    void serve() throws Exception {
        bindPlayer();
        bridge.verifyProtocol(this);
        exercise();
    }

    CraftPlayer player;
    private io.netty.channel.Channel channel;
    private boolean modeSeen;
    private boolean watchCreative;
    org.bukkit.inventory.ItemStack template;
    private DataInputStream in;
    private OutputStream out;
    private ProtocolInfo<?> rx, tx;
    private int state, marker;
    private HashedPatchMap.HashGenerator hashes;
    boolean active;
    private final ItemStack[] slots = new ItemStack[90];
    private int window;
    private ItemStack cursor = ItemStack.EMPTY;

    void connect(int port, net.minecraft.core.RegistryAccess registry, Group group, int index) throws Exception {
        try (var socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(9000);
            socket.setTcpNoDelay(true);
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = socket.getOutputStream();
            registries = registry;
            login(port, registry);
            if ("SftMerchant".equals(name)) {
                for (int i = 0; i < 10; i++) sync();
                return;
            }
            if (group == null) exercise();
            else group.exercise(this, index);
        }
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    @SuppressWarnings({"unchecked","rawtypes"})
    private void send(Packet<?> packet) throws IOException {
        var buf = Unpooled.buffer();
        try {
            ((ProtocolInfo)tx).codec().encode(buf, packet);
            int n = buf.readableBytes();
            while (n >= 128) { out.write((n & 127) | 128); n >>>= 7; }
            out.write(n);
            buf.readBytes(out, buf.readableBytes());
        } finally { buf.release(); }
    }

    // Only the disposable single-client mode test records inventory frames.
    private Map<String, byte[]> modeFrames;
    private Map<String, byte[]> javaFrames;
    private byte[] lastFull;
    private boolean captureRequests;
    private net.minecraft.core.RegistryAccess registries;

    private void recordMode(String mode) {
        if (modeFrames == null) return;
        require(lastFull != null, "no inventory refresh for " + mode);
        modeFrames.put(mode + modeFrames.size(), lastFull);
        lastFull = null;
    }

    // Only the disposable native player fixture. Never save real players' inventory contents.
    private void captureJava(String stage) throws Exception {
        if (javaFrames == null) return;
        lastFull = null;
        sync(true);
        require(lastFull != null && window == 0, "missing player frame at " + stage);
        require(javaFrames.putIfAbsent(stage, lastFull) == null, "duplicate stage " + stage);
    }

    private Packet<?> read() throws IOException {
        int n = 0;
        for (int i = 0; i < 3; i++) {
            int b = in.readUnsignedByte();
            n |= (b & 127) << (7*i);
            if (b < 128) break;
        }
        var buf = Unpooled.wrappedBuffer(in.readNBytes(n));
        try {
            var packet = rx.codec().decode(buf);
            if ((captureRequests || modeFrames != null || javaFrames != null)
                    && packet instanceof ClientboundContainerSetContentPacket full
                    && full.containerId() == 0) {
                buf.readerIndex(0);
                VarInt.read(buf); // Strip only the packet ID, keep the received body verbatim.
                lastFull = new byte[buf.readableBytes()];
                buf.readBytes(lastFull);
            }
            if (packet instanceof ClientboundDisconnectPacket d) throw new IOException(d.reason().getString());
            if (packet instanceof ClientboundKeepAlivePacket k) send(new ServerboundKeepAlivePacket(k.getId()));
            return packet;
        } finally { buf.release(); }
    }

    private void login(int port, net.minecraft.core.RegistryAccess registry) throws Exception {
        var ops = registry.createSerializationContext(net.minecraft.util.HashOps.CRC32C_INSTANCE);
        hashes = component -> component.encodeValue(ops).getOrThrow().asInt();
        tx = HandshakeProtocols.SERVERBOUND;
        send(new ClientIntentionPacket(SharedConstants.getProtocolVersion(), "127.0.0.1", port, ClientIntent.LOGIN));
        tx = LoginProtocols.SERVERBOUND;
        rx = LoginProtocols.CLIENTBOUND;
        send(new ServerboundHelloPacket(name, UUID.randomUUID()));
        var reply = read();
        require(reply instanceof ClientboundLoginFinishedPacket, reply.toString());
        send(ServerboundLoginAcknowledgedPacket.INSTANCE);
        tx = ConfigurationProtocols.SERVERBOUND;
        rx = ConfigurationProtocols.CLIENTBOUND;
        send(new ServerboundClientInformationPacket(ClientInformation.createDefault()));
        while (true) {
            var p = read();
            if (p instanceof ClientboundSelectKnownPacks k) send(new ServerboundSelectKnownPacks(k.knownPacks()));
            if (p instanceof ClientboundFinishConfigurationPacket) break;
        }
        send(ServerboundFinishConfigurationPacket.INSTANCE);
        tx = GameProtocols.SERVERBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(registry), new GameProtocols.Context() {
            public boolean hasInfiniteMaterials() { return true; }
            public boolean canUseCommandBlocks() { return false; }
        });
        rx = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(registry));
        while (true) {
            var packet = read();
            if (packet instanceof ClientboundPlayerPositionPacket p) {
                var c = p.change();
                var v = c.position();
                send(new ServerboundAcceptTeleportationPacket(p.id(), v.x, v.y, v.z, c.yRot(), c.xRot()));
                send(new ServerboundMovePlayerPacket.PosRot(v, c.yRot(), c.xRot(), true, false));
                send(new ServerboundPlayerLoadedPacket());
                break;
            }
        }
        bindPlayer();
    }

    void bindPlayer() throws Exception {
        main(() -> {
            player = (CraftPlayer) Objects.requireNonNull(Bukkit.getPlayerExact(name));
            player.setInvulnerable(true);
            channel = player.getHandle().connection.connection.channel;
            player.setGameMode(GameMode.SURVIVAL);
        });
        getLogger().info("WIRE LOGIN " + name);
    }

    void main(Runnable op) throws Exception {
        if (bridge != null) {
            bridge.before();
            if (!bridge.server) return;
        }
        var done = new CompletableFuture<Void>();
        Bukkit.getScheduler().runTask(plugin, () -> {
            try { op.run(); done.complete(null); }
            catch (Throwable error) { done.completeExceptionally(error); }
        });
        done.get(6, TimeUnit.SECONDS);
        if (bridge != null) bridge.after();
    }

    void sync() throws Exception { sync(false); }

    private int frames;
    private int chestId;
    private ItemStack offhand = ItemStack.EMPTY;

    private void sync(boolean refresh) throws Exception {
        int id = ++marker;
        main(() -> {
            if (refresh) player.updateInventory();
            player.getHandle().connection.send(new ClientboundPingPacket(id));
        });
        if (serverOnly()) return;
        while (true) {
            var p = read();
            if (watchCreative && p instanceof ClientboundGameEventPacket game
                    && game.getEvent() == ClientboundGameEventPacket.CHANGE_GAME_MODE && game.getParam() == 1) {
                if (chestId != 0) checkDisplay(false, false);
                else {
                    visible(slots[10], false);
                    if (!cursor.isEmpty()) visible(cursor, false);
                }
                recordMode("creative");
                modeSeen = true;
            }
            if (p instanceof ClientboundPingPacket ping && ping.getId() == id) return;
            if (p instanceof ClientboundContainerSetContentPacket c) {
                frames++;
                if (c.containerId() == 0) {
                    offhand = c.items().get(45);
                    // A player-menu refresh must not replace the open menu's cursor or state ID.
                    if (chestId != 0) {
                        slots[28] = c.items().get(10);
                        slots[30] = c.items().get(12);
                        continue;
                    }
                }
                window = c.containerId();
                state = c.stateId();
                cursor = c.carriedItem();
                for (int i = 0; i < c.items().size(); i++) slots[i] = c.items().get(i);
            }
            if (p instanceof ClientboundSetPlayerInventoryPacket inv && inv.slot() == 40)
                offhand = inv.contents();
            if (p instanceof ClientboundContainerSetSlotPacket s && s.getContainerId() == window) {
                if (window == 0 && s.getSlot() == 45) offhand = s.getItem();
                state = s.getStateId();
                slots[s.getSlot()] = s.getItem();
            }
            if (p instanceof ClientboundSetCursorItemPacket c) cursor = c.contents();
        }
    }

    private void click(int slot, int button, ContainerInput input, int carry, int... changes) throws Exception {
        if (serverOnly()) {
            sync();
            sync();
            return;
        }
        var changed = new Int2ObjectOpenHashMap<HashedStack>();
        for (int i = 0; i < changes.length; i += 2) {
            int pos = changes[i], count = changes[i + 1];
            slots[pos] = count == 0 ? ItemStack.EMPTY : sample.copyWithCount(count);
            changed.put(pos, HashedStack.create(slots[pos], hashes));
        }
        cursor = carry == 0 ? ItemStack.EMPTY : sample.copyWithCount(carry);
        send(new ServerboundContainerClickPacket(window, state, (short)slot, (byte)button, input,
                changed, HashedStack.create(cursor, hashes)));
        sync();
        sync();
    }

    private ItemStack sample;

    private void visible(ItemStack stack, boolean translated) {
        if (serverOnly()) return;
        require(!stack.isEmpty(), "empty display stack");
        String title = stack.get(CUSTOM_NAME).getString();
        require(title.equals(translated ? "Test diamond" : "Synthetic Diamond"), "title " + title);
        var lore = stack.getOrDefault(LORE, net.minecraft.world.item.component.ItemLore.EMPTY).lines();
        require(translated ? lore.size() == 1 && lore.getFirst().getString().equals("Lookup only") : lore.size() == 3, "lore");
    }

    private void verify(String label, int dirt, int carried, int... expected) throws Exception {
        main(() -> {
            var view = player.getOpenInventory();
            int[] amounts = new int[46];
            for (int i = 0; i < expected.length; i += 2) amounts[expected[i]] = expected[i+1];
            for (int i = 1; i < 46; i++) {
                var stack = view.getItem(i);
                if (i == 1 && dirt > 0) {
                    require(stack != null && stack.getType() == Material.DIRT && stack.getAmount() == dirt, label + " ingredients");
                } else validate(stack, amounts[i], label + " slot " + i);
            }
            validate(player.getItemOnCursor(), carried, label + " cursor");
        });
        if (!clientOnly()) getLogger().info("WIRE PASS " + label);
    }

    void validate(org.bukkit.inventory.ItemStack item, int count, String stage) {
        if (count == 0) {
            require(item == null || item.isEmpty(), stage + " unexpected " + item);
            return;
        }
        require(item != null && item.getAmount() == count, stage + " expected " + count + " got " + item);
        var normalized = item.clone();
        normalized.setAmount(1);
        require(normalized.isSimilar(template) && Arrays.equals(template.serializeAsBytes(), normalized.serializeAsBytes()),
                stage + " metadata " + normalized);
    }

    private void blockedRecipe() throws Exception {
        // Legacy disallows the reinforced ingot in the vanilla workbench.
        main(() -> {
            player.getOpenInventory().setItem(9, new org.bukkit.inventory.ItemStack(Material.GRANITE));
            player.updateInventory();
        });
        sync();
        sync();
        sample = slots[9];
        click(9, 0, ContainerInput.PICKUP, 1, 9, 0);
        click(1, 0, ContainerInput.PICKUP, 0, 1, 1);
        main(() -> {
            var view = player.getOpenInventory();
            require(view.getItem(0) == null || view.getItem(0).isEmpty(), "restricted output");
        });
        click(0, 0, ContainerInput.QUICK_MOVE, 0);
        main(() -> {
            var view = player.getOpenInventory();
            require(view.getItem(1).getType() == Material.GRANITE && view.getItem(1).getAmount() == 1,
                    "blocked craft lost ingredient");
            for (int i = 2; i < 46; i++) validate(view.getItem(i), 0, "blocked craft " + i);
            validate(player.getItemOnCursor(), 0, "blocked cursor");
        });
        click(1, 0, ContainerInput.PICKUP, 1, 1, 0);
        click(9, 0, ContainerInput.PICKUP, 0, 9, 1);
        main(() -> {
            var stack = player.getOpenInventory().getItem(9);
            require(stack.getType() == Material.GRANITE && stack.getAmount() == 1, "ingredient recovery");
        });
        if (!clientOnly()) getLogger().info("WIRE PASS blocked recipe");
    }

    void paidPickup(int index) throws Exception {
        sync(true);
        int slot = index < 9 ? 36 + index : index;
        require(window == 0 && cursor.isEmpty() && slots[slot].getCount() == 3, "buyer inventory");
        sample = slots[slot];
        visible(sample, active);
        click(slot, 0, ContainerInput.PICKUP, 3, slot, 0);
        main(() -> {
            validate(player.getInventory().getItem(index), 0, "paid pickup");
            validate(player.getItemOnCursor(), 3, "paid cursor");
        });
        visible(cursor, active);
        click(slot, 0, ContainerInput.PICKUP, 0, slot, 3);
        main(() -> {
            validate(player.getInventory().getItem(index), 3, "paid return");
            validate(player.getItemOnCursor(), 0, "paid cursor returned");
        });
        getLogger().info("STORAGE PASS buyer pickup");
    }

    void roundTrip(org.bukkit.inventory.Inventory inv, int amount, String label) throws Exception {
        main(() -> {
            if (inv.getHolder() instanceof io.github.thebusybiscuit.slimefun4.api.player.PlayerBackpack bag) {
                var bp = (io.github.thebusybiscuit.slimefun4.implementation.items.backpacks.SlimefunBackpack)
                        io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem.getById("SMALL_BACKPACK");
                if (bp.hasResearch()) io.github.thebusybiscuit.slimefun4.api.player.PlayerProfile.find(player)
                        .orElseThrow().setResearched(bp.getResearch(), true);
                require(bp.canUse(player, false), "fixture cannot use backpack");
                var item = bp.getItem().clone();
                io.github.thebusybiscuit.slimefun4.api.player.PlayerBackpack.bindItem(item, bag);
                player.getInventory().setItemInMainHand(item);
                io.github.thebusybiscuit.slimefun4.implementation.Slimefun.getBackpackListener()
                        .openBackpack(player, player.getInventory().getItemInMainHand(), bp);
            } else player.openInventory(inv);
        });
        for (int i = 0; i < 12; i++) sync();
        sync();
        sync();
        require(window > 0, label + " missing container");
        main(() -> {
            var top = player.getOpenInventory().getTopInventory();
            if (inv.getHolder() instanceof io.github.thebusybiscuit.slimefun4.api.player.PlayerBackpack bag) {
                require(top.getHolder() instanceof io.github.thebusybiscuit.slimefun4.api.player.PlayerBackpack actual
                        && bag.getUniqueId().equals(actual.getUniqueId()), "wrong backpack identity");
            }
            validate(top.getItem(0), amount, label + " initial");
        });
        sample = slots[0];
        visible(sample, active);
        require(sample.getCount() == amount, label + " display amount");
        click(0, 0, ContainerInput.PICKUP, amount, 0, 0);
        main(() -> {
            validate(player.getOpenInventory().getTopInventory().getItem(0), 0, label + " source");
            validate(player.getItemOnCursor(), amount, label + " cursor");
        });
        visible(cursor, active);
        click(0, 0, ContainerInput.PICKUP, 0, 0, amount);
        main(() -> {
            validate(player.getOpenInventory().getTopInventory().getItem(0), amount, label + " restored");
            validate(player.getItemOnCursor(), 0, label + " empty cursor");
            player.closeInventory();
        });
        sync();
        sync();
        getLogger().info("STORAGE PASS " + label);
    }

    void ready() throws Exception {
        if (bridge != null) {
            for (int i = 0; i < 5; i++) sync();
            main(() -> require(attached() == active, "wrong backend handler"));
            return;
        }
        if (active) {
            boolean ready = false;
            for (int i = 0; i < 3600 && !ready; i++) {
                sync();
                ready = channel.pipeline().get("sft_english") != null;
            }
            require(ready, "missing outbound handler");
        }
    }

    private void requestDisplay(boolean french) {
        for (var stack : List.of(slots[10], slots[12], slots[13], cursor)) {
            if (stack.isEmpty()) continue;
            if (french && active) {
                var lines = stack.get(LORE).lines();
                require(stack.get(CUSTOM_NAME).getString().equals("Diamant synthétique")
                        && lines.size() == 1 && lines.getFirst().getString().equals("Aperçu seulement"),
                        "stale Canadian French view");
            } else visible(stack, active);
        }
    }

    // The other JVM accepts only a synthetic fixture and returns one Java pickup per request.
    private void requests() throws Exception {
        require(bridge == null && name.equals("SftWireTest") && SharedConstants.getProtocolVersion() == 777,
                "requires native 26.3 single-player fixture");
        var root = Files.createDirectories(plugin.getDataFolder().toPath());
        var dir = Files.createDirectory(root.resolve("requests"));
        captureRequests = true;
        int step = 0;
        for (int version : new int[]{2168, 2169, 2193, 2225, 2259}) {
            // Slot, button, remaining in 10, remaining in 12, carried.
            boolean french = false;
            for (int[] move : new int[][]{{12, 0, 6, 0, 1}, {10, 0, 7, 0, 0}, {10, 0, 0, 0, 7},
                    {12, 1, 0, 1, 6}, {10, 0, 6, 1, 0}}) {
                lastFull = null;
                if (step % 5 == 1 || step % 5 == 3) {
                    french = !french;
                    var info = ClientInformation.createDefault();
                    send(new ServerboundClientInformationPacket(new ClientInformation(french ? "fr_ca" : "en_us",
                            info.viewDistance(), info.chatVisibility(), info.chatColors(), info.modelCustomisation(),
                            info.mainHand(), info.textFilteringEnabled(), info.allowsListing(), info.particleStatus())));
                    for (int i = 0; i < 6; i++) sync();
                    // When enabled require the plugin's own full refresh while carrying a stack.
                    require(cursor.getCount() == (french ? 1 : 7), "cursor lost on locale change");
                    if (!active) sync(true);
                } else sync(true);
                requestDisplay(french);
                require(window == 0 && lastFull != null, "missing player contents");
                String id = version + "-" + step++;
                var input = dir.resolve(id + ".inventory");
                var result = dir.resolve(id + ".click");
                // A slot correction (e.g. crafting result) may advance the state after the full packet.
                var pending = dir.resolve("pending");
                try (var output = new DataOutputStream(Files.newOutputStream(pending))) {
                    output.writeInt(state);
                    output.write(lastFull);
                }
                Files.move(pending, input,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                for (int wait = 0; !Files.exists(result) && wait < 1000; wait++) Thread.sleep(10);
                require(Files.size(result) <= 65536, "oversize click");
                var buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(Files.readAllBytes(result)), registries);
                try {
                    var packet = ServerboundContainerClickPacket.STREAM_CODEC.decode(buf);
                    require(!buf.isReadable() && packet.containerId() == 0 && packet.stateId() == state
                            && packet.containerInput() == ContainerInput.PICKUP && packet.slotNum() == move[0]
                            && packet.buttonNum() == move[1], "unexpected translated click " + id);
                    send(packet);
                } finally {
                    buf.release();
                }
                sync();
                sync();
                verify("Geyser " + id, 0, move[4], 10, move[2], 12, move[3], 13, 1);
                sync(true);
                require(window == 0 && slots[10].getCount() == move[2] && slots[12].getCount() == move[3]
                        && cursor.getCount() == move[4] && slots[13].getCount() == 1, "readback " + id);
                requestDisplay(french);
            }
        }
        getLogger().info("GEYSER COMPLETE requests=" + step + " translation=" + active);
    }

    private void exercise() throws Exception {
        ready();
        if (Boolean.getBoolean("sft.cargo")) {
            new CargoFlow(this).run();
            return;
        }
        if (Boolean.getBoolean("sft.storage")) {
            main(() -> plugin.measuring = true);
            Class.forName("test.Storage").getDeclaredMethod("run", Wire.class).invoke(null, this);
            main(this::reportTicks);
            getLogger().info("STORAGE COMPLETE translation=" + active);
            return;
        }
        if (Boolean.getBoolean("sft.javaFixtures")) {
            require(bridge == null && name.equals("SftWireTest"), "unexpected Java fixture player");
            javaFrames = new LinkedHashMap<>();
        }
        if (Boolean.getBoolean("sft.resume")) {
            main(() -> player.updateInventory());
            sync();
            verify("persisted inventory", 0, 0, 10, 6, 12, 1, 13, 1);
            captureJava("persisted");
            sample = slots[10];
            visible(sample, active);
            click(10, 0, ContainerInput.PICKUP, 6, 10, 0);
            click(12, 0, ContainerInput.PICKUP, 0, 12, 7);
            click(13, 0, ContainerInput.PICKUP, 1, 13, 0);
            click(12, 0, ContainerInput.PICKUP, 0, 12, 8);
            verify("persisted merge", 0, 0, 12, 8);
            main(() -> {
                player.getOpenInventory().setItem(9, new org.bukkit.inventory.ItemStack(Material.DIRT));
                player.updateInventory();
            });
            sync();
            sync();
            sample = slots[9];
            click(9, 0, ContainerInput.PICKUP, 1, 9, 0);
            click(1, 0, ContainerInput.PICKUP, 0, 1, 1);
            captureJava("fresh");
            sample = slots[0];
            visible(sample, active);
            click(0, 0, ContainerInput.PICKUP, 4);
            click(12, 0, ContainerInput.PICKUP, 0, 12, 12);
            verify("old plus newly crafted", 0, 0, 12, 12);
            // The following suite starts a new, empty fixture after validating all 12.
            main(() -> player.getOpenInventory().setItem(12, null));
        } else {
            main(() -> player.getInventory().clear());
        }
        blockedRecipe();
        sync();
        main(() -> {
            plugin.measuring = true;
            player.getOpenInventory().setItem(1, null);
            player.getOpenInventory().setItem(9, new org.bukkit.inventory.ItemStack(Material.DIRT, 2));
            player.updateInventory();
        });
        sync();
        sync();
        sample = slots[9];
        click(9, 0, ContainerInput.PICKUP, 2, 9, 0);
        click(1, 0, ContainerInput.PICKUP, 0, 1, 2);
        sample = slots[0];
        visible(sample, active);
        click(0, 0, ContainerInput.PICKUP, 4);
        verify("craft", 1, 4);
        visible(cursor, active);
        click(44, 0, ContainerInput.PICKUP, 0, 44, 4);
        verify("deposit", 1, 0, 44, 4);
        click(0, 0, ContainerInput.QUICK_MOVE, 0, 44, 8);
        verify("shift craft merge", 0, 0, 44, 8);
        click(44, 0, ContainerInput.QUICK_MOVE, 0, 44, 0, 9, 8);
        verify("shift to storage", 0, 0, 9, 8);
        click(9, 0, ContainerInput.PICKUP, 8, 9, 0);
        click(-999, 0, ContainerInput.QUICK_CRAFT, 8);
        click(10, 1, ContainerInput.QUICK_CRAFT, 8);
        click(11, 1, ContainerInput.QUICK_CRAFT, 8);
        click(-999, 2, ContainerInput.QUICK_CRAFT, 0, 10, 4, 11, 4);
        verify("left drag", 0, 0, 10, 4, 11, 4);
        click(11, 0, ContainerInput.PICKUP, 4, 11, 0);
        click(-999, 4, ContainerInput.QUICK_CRAFT, 4);
        click(12, 5, ContainerInput.QUICK_CRAFT, 4);
        click(13, 5, ContainerInput.QUICK_CRAFT, 4);
        click(-999, 6, ContainerInput.QUICK_CRAFT, 2, 12, 1, 13, 1);
        verify("right drag", 0, 2, 10, 4, 12, 1, 13, 1);
        click(10, 0, ContainerInput.PICKUP, 0, 10, 6);
        verify("merge", 0, 0, 10, 6, 12, 1, 13, 1);
        captureJava("merged");
        if (javaFrames != null && active) modeFrames = new LinkedHashMap<>();
        if (Boolean.getBoolean("sft.bedrockFixtures") && active && bridge == null
                && name.equals("SftWireTest") && SharedConstants.getProtocolVersion() == 777)
            modeFrames = new LinkedHashMap<>();
        for (int i = 0; i < 3; i++) {
            lastFull = null;
            modeSeen = false;
            watchCreative = true;
            main(() -> player.setGameMode(GameMode.CREATIVE));
            sync();
            sync();
            if (!serverOnly()) require(modeSeen, "missing creative mode change");
            watchCreative = false;
            visible(slots[10], false);
            if (!serverOnly()) send(new ServerboundSetCreativeModeSlotPacket(10, slots[10]));
            sync();
            sync();
            verify("creative echo " + i, 0, 0, 10, 6, 12, 1, 13, 1);
            lastFull = null;
            main(() -> player.setGameMode(GameMode.SURVIVAL));
            sync();
            sync();
            recordMode("survival");
            visible(slots[10], active);
            verify("survival " + i, 0, 0, 10, 6, 12, 1, 13, 1);
        }
        click(13, 0, ContainerInput.PICKUP, 1, 13, 0);
        verify("holding before mode change", 0, 1, 10, 6, 12, 1);
        captureJava("holding");
        lastFull = null;
        modeSeen = false;
        watchCreative = true;
        main(() -> player.setGameMode(GameMode.CREATIVE));
        sync();
        sync();
        if (!serverOnly()) require(modeSeen, "missing transition with cursor");
        watchCreative = false;
        visible(cursor, false);
        verify("creative holding", 0, 1, 10, 6, 12, 1);
        lastFull = null;
        main(() -> player.setGameMode(GameMode.SURVIVAL));
        sync();
        sync();
        recordMode("survival");
        visible(cursor, active);
        click(13, 0, ContainerInput.PICKUP, 0, 13, 1);
        verify("survival restored", 0, 0, 10, 6, 12, 1, 13, 1);
        main(this::reportTicks);
        if (Boolean.getBoolean("sft.openViews")) openViews();
        if (javaFrames != null) {
            boolean resume = Boolean.getBoolean("sft.resume");
            require(javaFrames.size() == (resume ? 4 : 2), "missing inventory capture");
            if (active) {
                require(modeFrames.size() == 8, "missing mode changes");
                javaFrames.putAll(modeFrames);
            }
            String stage = !active ? "removed" : resume ? "restored" : "installed";
            var root = Files.createDirectories(plugin.getDataFolder().toPath().resolve("java-"
                    + SharedConstants.getProtocolVersion()));
            var dir = Files.createDirectory(root.resolve(stage));
            for (var frame : javaFrames.entrySet())
                Files.write(dir.resolve(frame.getKey() + ".bin"), frame.getValue());
            getLogger().info("JAVA CAPTURE " + stage + " frames=" + javaFrames.size());
        } else if (modeFrames != null) {
            require(modeFrames.size() == 8, "incomplete mode capture");
            var root = Files.createDirectories(plugin.getDataFolder().toPath());
            var dir = Files.createDirectory(root.resolve("bedrock"));
            for (var frame : modeFrames.entrySet())
                Files.write(dir.resolve(frame.getKey() + ".bin"), frame.getValue());
            getLogger().info("Captured eight inventory refreshes for Bedrock replay");
        }
        if (Boolean.getBoolean("sft.geyserRequests")) requests();
        if (bridge != null) bridge.finish();
        if (clientOnly()) getLogger().info("BRIDGE CLIENT PASS run=" + bridge.runId() + " protocol=" + SharedConstants.getProtocolVersion()
                + " translation=" + active + " resume=" + Boolean.getBoolean("sft.resume"));
        else getLogger().info("WIRE COMPLETE translation=" + active);
    }

    void measure(boolean enabled) { plugin.measuring = enabled; }

    boolean attached() { return channel.pipeline().get("sft_english") != null; }

    private void checkDisplay(boolean translated, boolean french) {
        require(window == chestId && slots[0].getCount() == 2 && slots[28].getCount() == 2
                && slots[30].getCount() == 1 && offhand.getCount() == 1 && cursor.getCount() == 2,
                "open inventory counts or menu changed");
        for (var item : List.of(slots[0], slots[28], slots[30], offhand))
            require(ItemStack.isSameItemSameComponents(item, cursor), "mixed display components");
        if (translated && french) {
            var lines = cursor.get(LORE).lines();
            require(cursor.get(CUSTOM_NAME).getString().equals("Diamant synthétique")
                    && lines.size() == 1 && lines.getFirst().getString().equals("Aperçu seulement"), "French cursor");
        } else visible(cursor, translated);
    }

    private void checkOpen(String step, boolean translated, boolean french) throws Exception {
        checkDisplay(translated, french);
        main(() -> {
            var view = player.getOpenInventory();
            require(view.getTopInventory().getSize() == 27, "closed chest");
            for (int i = 0; i < 27; i++) validate(view.getItem(i), i == 0 ? 2 : 0, step + " chest " + i);
            for (int i = 0; i < player.getInventory().getSize(); i++) {
                int expected = switch (i) { case 10 -> 2; case 12, 40 -> 1; default -> 0; };
                validate(player.getInventory().getItem(i), expected, step + " player " + i);
            }
            validate(player.getItemOnCursor(), 2, step + " cursor");
        });
        getLogger().info("OPEN VIEW " + step + " total=8");
    }

    private void openViews() throws Exception {
        main(() -> {
            var inv = player.getInventory();
            inv.setItemInOffHand(inv.getItem(13));
            inv.setItem(13, null);
            var chest = Bukkit.createInventory(null, 27);
            var stack = inv.getItem(10).clone();
            stack.setAmount(4);
            chest.setItem(0, stack);
            stack.setAmount(2);
            inv.setItem(10, stack);
            player.updateInventory();
            player.openInventory(chest);
        });
        sync();
        sync();
        require(window > 0, "missing chest");
        chestId = window;
        sample = slots[0];
        click(0, 1, ContainerInput.PICKUP, 2, 0, 2);
        checkOpen("initial", active, false);
        language("fr_ca");
        checkOpen("fr_ca", active, true);
        modeSeen = false;
        watchCreative = true;
        main(() -> player.setGameMode(GameMode.CREATIVE));
        sync();
        sync();
        watchCreative = false;
        require(modeSeen, "missing creative event with chest");
        checkOpen("creative", false, false);
        main(() -> player.setGameMode(GameMode.SURVIVAL));
        sync();
        sync();
        checkOpen("survival", active, true);
        language("en_us");
        checkOpen("en_us", active, false);
        sample = cursor;
        click(0, 0, ContainerInput.PICKUP, 0, 0, 4);
        click(0, 0, ContainerInput.PICKUP, 4, 0, 0);
        click(28, 0, ContainerInput.PICKUP, 0, 28, 6);
        main(() -> {
            for (var item : player.getOpenInventory().getTopInventory().getContents()) validate(item, 0, "drained");
            validate(player.getItemOnCursor(), 0, "merged cursor");
            var inv = player.getInventory();
            validate(inv.getItem(10), 6, "merged player");
            validate(inv.getItemInOffHand(), 1, "merged offhand");
            validate(inv.getItem(13), 0, "return slot");
            player.closeInventory();
            inv.setItem(13, inv.getItemInOffHand());
            inv.setItemInOffHand(null);
        });
        chestId = 0;
        verify("open views merged", 0, 0, 10, 6, 12, 1, 13, 1);
    }

    void french() throws Exception { language("fr_ca"); }

    private void language(String locale) throws Exception {
        var info = ClientInformation.createDefault();
        if (!serverOnly()) send(new ServerboundClientInformationPacket(new ClientInformation(locale, info.viewDistance(),
                info.chatVisibility(), info.chatColors(), info.modelCustomisation(), info.mainHand(),
                info.textFilteringEnabled(), info.allowsListing(), info.particleStatus())));
        for (int i = 0; i < 5; i++) sync();
    }

    void snapshot(int index) throws Exception {
        int previous = frames;
        sync(true);
        if (serverOnly()) return;
        require(frames > previous && window > 0 && cursor.isEmpty(), name + " missing chest snapshot");
        for (int i = 0; i < 54; i++) {
            var item = slots[i];
            require(item.getCount() == i + 1, name + " slot " + i);
            if (active && index % 2 == 1) {
                require("Diamant synthétique".equals(item.get(CUSTOM_NAME).getString()), name + " French name");
                var lines = item.get(LORE).lines();
                require(lines.size() == 1 && "Aperçu seulement".equals(lines.getFirst().getString()), name + " French lore");
            } else visible(item, active && index != 0);
        }
    }

    void contest() throws Exception {
        sample = slots[53];
        click(53, 0, ContainerInput.PICKUP, 54, 53, 0);
    }

    void confirmWinner(boolean winner) throws Exception {
        int previous = frames;
        sync(true);
        if (serverOnly()) return;
        require(frames > previous && window > 0 && slots[53].isEmpty(), name + " contested slot");
        require(cursor.getCount() == (winner ? 54 : 0), name + " contested cursor");
    }

    void pick(int index, boolean take) throws Exception {
        if (take) sample = slots[index];
        int amount = index + 1;
        click(index, 0, ContainerInput.PICKUP, take ? amount : 0, index, take ? 0 : amount);
        if (!serverOnly()) require(cursor.getCount() == (take ? amount : 0), name + " cursor count");
    }

    void switchLanguages(int amount) throws Exception {
        if (!Boolean.getBoolean("sft.locales")) return;
        var info = ClientInformation.createDefault();
        for (var language : List.of("fr_ca", "fr_fr", "de_de", "en_us")) {
            send(new ServerboundClientInformationPacket(new ClientInformation(language, info.viewDistance(),
                    info.chatVisibility(), info.chatColors(), info.modelCustomisation(), info.mainHand(),
                    info.textFilteringEnabled(), info.allowsListing(), info.particleStatus())));
            for (int i = 0; i < 8; i++) sync();
            int seen = 0;
            require(window > 0 && cursor.isEmpty(), "lost container");
            for (int i = 0; i < 27; i++) {
                var item = slots[i];
                if (item.isEmpty()) continue;
                var title = item.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME).getString();
                var lore = item.get(net.minecraft.core.component.DataComponents.LORE).lines();
                require(title.equals(language.startsWith("fr") ? "Diamant synthétique" : "Test diamond"),
                        language + " title " + title);
                require(lore.size() == 1 && lore.getFirst().getString().equals(
                        language.equals("fr_ca") ? "Aperçu seulement" : "Lookup only"), language + " lore");
                seen += item.getCount();
            }
            require(seen == amount, "locale count " + seen);
            getLogger().info("LOCALE PASS " + language + " count=" + seen);
        }
    }

    void checkCargoView(int amount) {
        require(window > 0 && cursor.isEmpty(), "cargo window or cursor");
        int seen = 0;
        for (int i = 0; i < 27; i++) {
            var item = slots[i];
            if (item.isEmpty()) continue;
            visible(item, active);
            seen += item.getCount();
        }
        require(seen == amount, "displayed " + seen + " expected " + amount);
    }

}
