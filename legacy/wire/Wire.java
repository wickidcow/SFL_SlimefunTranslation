package test;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.*;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;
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
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.java.JavaPlugin;
import static net.minecraft.core.component.DataComponents.*;

public final class Wire extends JavaPlugin implements Listener {
    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent e) {
        if (name.equals(e.getPlayer().getName())) e.getPlayer().addAttachment(this, "sft.inventory", true);
    }
    private final List<Double> ticks = new ArrayList<>();
    private boolean measuring;
    @EventHandler
    public void tick(com.destroystokyo.paper.event.server.ServerTickEndEvent event) {
        if (measuring) ticks.add(event.getTickDuration());
    }

    private final String name = "SftWireTest";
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

    @Override public void onEnable() {
        if (!Boolean.getBoolean("sft.disposable") || !Bukkit.getIp().equals("127.0.0.1")
                || Bukkit.getOnlineMode() || !Bukkit.getOnlinePlayers().isEmpty()) return;
        Bukkit.getPluginManager().registerEvents(this, this);
        active = Bukkit.getPluginManager().isPluginEnabled("SlimefunLegacyTranslation");
        Bukkit.getScheduler().runTaskLater(this, () -> {
            template = SlimefunItem.getById("SYNTHETIC_DIAMOND").getItem().clone();
            template.setAmount(1);
            var result = template.clone();
            result.setAmount(4);
            require(Bukkit.addRecipe(new ShapelessRecipe(new NamespacedKey(this, "test"), result)
                    .addIngredient(Material.DIRT)), "recipe");
            var ingot = SlimefunItem.getById("REINFORCED_ALLOY_INGOT").getItem().clone();
            require(Bukkit.addRecipe(new ShapelessRecipe(new NamespacedKey(this, "blocked"), ingot)
                    .addIngredient(Material.GRANITE)), "blocked recipe");
            int port = Bukkit.getPort();
            var registry = ((CraftServer) Bukkit.getServer()).getServer().registryAccess();
            Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                try (var socket = new Socket("127.0.0.1", port)) {
                    socket.setSoTimeout(9000);
                    socket.setTcpNoDelay(true);
                    in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                    out = socket.getOutputStream();
                    login(port, registry);
                    exercise();
                } catch (Throwable t) {
                    getLogger().log(Level.SEVERE, "WIRE FAIL", t);
                }
            });
        }, 65);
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
        main(() -> {
            player = (CraftPlayer) Objects.requireNonNull(Bukkit.getPlayerExact(name));
            player.setInvulnerable(true);
            channel = player.getHandle().connection.connection.channel;
            player.setGameMode(GameMode.SURVIVAL);
        });
        getLogger().info("WIRE LOGIN " + name);
    }

    void main(Runnable op) throws Exception {
        var done = new CompletableFuture<Void>();
        Bukkit.getScheduler().runTask(this, () -> {
            try { op.run(); done.complete(null); }
            catch (Throwable error) { done.completeExceptionally(error); }
        });
        done.get(6, TimeUnit.SECONDS);
    }

    void sync() throws Exception {
        int id = ++marker;
        main(() -> player.getHandle().connection.send(new ClientboundPingPacket(id)));
        while (true) {
            var p = read();
            if (watchCreative && p instanceof ClientboundGameEventPacket game
                    && game.getEvent() == ClientboundGameEventPacket.CHANGE_GAME_MODE && game.getParam() == 1) {
                visible(slots[10], false);
                if (!cursor.isEmpty()) visible(cursor, false);
                modeSeen = true;
            }
            if (p instanceof ClientboundPingPacket ping && ping.getId() == id) return;
            if (p instanceof ClientboundContainerSetContentPacket c) {
                window = c.containerId();
                state = c.stateId();
                cursor = c.carriedItem();
                for (int i = 0; i < c.items().size(); i++) slots[i] = c.items().get(i);
            }
            if (p instanceof ClientboundContainerSetSlotPacket s && s.getContainerId() == window) {
                state = s.getStateId();
                slots[s.getSlot()] = s.getItem();
            }
            if (p instanceof ClientboundSetCursorItemPacket c) cursor = c.contents();
        }
    }

    private void click(int slot, int button, ContainerInput input, int carry, int... changes) throws Exception {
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
        getLogger().info("WIRE PASS " + label);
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
        getLogger().info("WIRE PASS blocked recipe");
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

    private void exercise() throws Exception {
        if (active) {
            boolean ready = false;
            for (int i = 0; i < 600 && !ready; i++) {
                sync();
                ready = channel.pipeline().get("sft_english") != null;
            }
            require(ready, "missing outbound handler");
        }
        if (Boolean.getBoolean("sft.cargo")) {
            new CargoFlow(this).run();
            return;
        }
        if (Boolean.getBoolean("sft.storage")) {
            main(() -> measuring = true);
            Class.forName("test.Storage").getDeclaredMethod("run", Wire.class).invoke(null, this);
            main(this::reportTicks);
            getLogger().info("STORAGE COMPLETE translation=" + active);
            return;
        }
        if (Boolean.getBoolean("sft.resume")) {
            main(player::updateInventory);
            sync();
            verify("persisted inventory", 0, 0, 10, 6, 12, 1, 13, 1);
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
            measuring = true;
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
        for (int i = 0; i < 3; i++) {
            modeSeen = false;
            watchCreative = true;
            main(() -> player.setGameMode(GameMode.CREATIVE));
            sync();
            sync();
            require(modeSeen, "missing creative mode change");
            watchCreative = false;
            visible(slots[10], false);
            send(new ServerboundSetCreativeModeSlotPacket(10, slots[10]));
            sync();
            sync();
            verify("creative echo " + i, 0, 0, 10, 6, 12, 1, 13, 1);
            main(() -> player.setGameMode(GameMode.SURVIVAL));
            sync();
            sync();
            visible(slots[10], active);
            verify("survival " + i, 0, 0, 10, 6, 12, 1, 13, 1);
        }
        click(13, 0, ContainerInput.PICKUP, 1, 13, 0);
        verify("holding before mode change", 0, 1, 10, 6, 12, 1);
        modeSeen = false;
        watchCreative = true;
        main(() -> player.setGameMode(GameMode.CREATIVE));
        sync();
        sync();
        require(modeSeen, "missing transition with cursor");
        watchCreative = false;
        visible(cursor, false);
        verify("creative holding", 0, 1, 10, 6, 12, 1);
        main(() -> player.setGameMode(GameMode.SURVIVAL));
        sync();
        sync();
        visible(cursor, active);
        click(13, 0, ContainerInput.PICKUP, 0, 13, 1);
        verify("survival restored", 0, 0, 10, 6, 12, 1, 13, 1);
        main(this::reportTicks);
        getLogger().info("WIRE COMPLETE translation=" + active);
    }

    void measure(boolean enabled) { measuring = enabled; }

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

    void reportTicks() {
        measuring = false;
        Collections.sort(ticks);
        getLogger().info("WIRE ticks=" + ticks.size() + " p95ms=" + ticks.get((int)(ticks.size()*0.95))
                + " maxms=" + ticks.getLast() + " over50ms=" + ticks.stream().filter(t -> t > 50).count());
    }
}
