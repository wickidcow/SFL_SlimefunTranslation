import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.cloudburstmc.nbt.NbtType;
import org.cloudburstmc.protocol.bedrock.data.inventory.ContainerSlotType;
import org.cloudburstmc.protocol.bedrock.data.inventory.FullContainerName;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemData;
import org.cloudburstmc.protocol.bedrock.packet.InventorySlotPacket;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.configuration.GeyserConfig;
import org.geysermc.geyser.configuration.GeyserRemoteConfig;
import org.geysermc.geyser.inventory.GeyserItemStack;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.geysermc.geyser.platform.standalone.GeyserStandaloneBootstrap;
import org.geysermc.geyser.registry.BlockRegistries;
import org.geysermc.geyser.registry.Registries;
import org.geysermc.geyser.registry.java.BuiltInJavaRegistries;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.session.cache.BundleCache;
import org.geysermc.geyser.session.cache.ComponentCache;
import org.geysermc.geyser.text.GeyserLocale;
import org.geysermc.geyser.translator.text.MessageTranslator;
import org.geysermc.geyser.util.InventoryUtils;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetContentPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetSlotPacket;
import static org.geysermc.mcprotocollib.protocol.data.game.item.component.DataComponentTypes.CUSTOM_NAME;
import static org.geysermc.mcprotocollib.protocol.data.game.item.component.DataComponentTypes.LORE;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class BedrockProbe {
    private static final class Bootstrap extends GeyserStandaloneBootstrap {
        private GeyserConfig config;
        @Override public GeyserConfig config() { return config; }
    }

    public static void main(String[] args) throws Exception {
        require(args.length == 2 && !GameProtocol.SUPPORTED_BEDROCK_PROTOCOLS.isEmpty(), "expected fixture and wire directories");
        var geyser = initialize();
        var root = Path.of(args[0]);
        require(Integer.parseInt(Files.readString(root.resolve("protocol"))) == GameProtocol.getJavaProtocolVersion(),
                "Java protocol mismatch");
        for (int protocol : GameProtocol.SUPPORTED_BEDROCK_PROTOCOLS) {
            var session = session(geyser, protocol);
            var probe = new BedrockProbe(root, session);
            var original = probe.slot("original", 17, "Reinforced Alloy Ingot");
            var english = probe.slot("english", 17, "English test ingot", "Lookup only");
            var edited = probe.slot("renamed", 17, "Renamed");
            var creative = probe.slot("creative", 17, "Reinforced Alloy Ingot");
            probe.slot("dynamic", 1, "Ancient Rune [Enchantment]", "Drop onto an item", "Charge: 27 J", "Owner: Test");
            var before = original.getComponents().clone();
            var after = english.getComponents().clone();
            before.remove(CUSTOM_NAME);
            after.remove(CUSTOM_NAME);
            before.remove(LORE);
            after.remove(LORE);
            require(before.equals(after), "non-display component changed");
            probe.full("baseline", original);
            probe.full("survival", english);
            probe.full("bypass", creative);
            probe.full("restored", english);
            require(InventoryUtils.canStack(creative, original), "creative view mismatch");
            require(!InventoryUtils.canStack(edited, original) && !InventoryUtils.canStack(edited, english),
                    "renamed stack lost distinction");
            probe.connected(Path.of(args[1]));
            System.out.println("PASS Bedrock " + protocol + " slots=5 full=4 connected=8 mixedViewStackable="
                    + InventoryUtils.canStack(original, english));
        }
    }

    static GeyserImpl initialize() {
        require(!Files.exists(Path.of("config.yml")) && !Files.exists(Path.of("extensions")),
                "run only in a fresh test directory");
        var bootstrap = new Bootstrap();
        GeyserLocale.init(bootstrap);
        bootstrap.config = bootstrap.loadConfig(GeyserRemoteConfig.class);
        var geyser = GeyserImpl.load(bootstrap);
        Registries.load();
        MessageTranslator.init();
        return geyser;
    }

    static GeyserSession session(GeyserImpl geyser, int protocol) {
        var session = mock(GeyserSession.class);
        when(session.getGeyser()).thenReturn(geyser);
        when(session.locale()).thenReturn("en_us");
        when(session.protocolVersion()).thenReturn(protocol);
        when(session.getItemMappings()).thenReturn(Registries.ITEMS.forVersion(protocol));
        when(session.getBlockMappings()).thenReturn(BlockRegistries.BLOCKS.forVersion(protocol));
        when(session.getMillisecondsPerTick()).thenReturn(50f);
        var cache = new ComponentCache(BuiltInJavaRegistries.PROVIDER);
        when(session.getComponentCache()).thenReturn(cache);
        var bundles = new BundleCache(session);
        when(session.getBundleCache()).thenReturn(bundles);
        return session;
    }

    static org.cloudburstmc.protocol.bedrock.codec.BedrockCodec clientCodec(int protocol) {
        return switch (protocol) {
            case 2168 -> org.cloudburstmc.protocol.bedrock.codec.v2168.Bedrock_v2168_hotfix4.CODEC;
            case 2169 -> org.cloudburstmc.protocol.bedrock.codec.v2169.Bedrock_v2169.CODEC;
            case 2193 -> org.cloudburstmc.protocol.bedrock.codec.v2193.Bedrock_v2193.CODEC;
            case 2225 -> org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225.CODEC;
            case 2259 -> org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259.CODEC;
            default -> throw new AssertionError("Missing client codec " + protocol);
        };
    }

    private final Path root;
    private final GeyserSession session;
    private int netId;

    private BedrockProbe(Path root, GeyserSession session) {
        this.root = root;
        this.session = session;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private void connected(Path frames) throws Exception {
        for (int i = 0; i < 8; i++) {
            boolean survival = (i & 1) != 0;
            boolean holding = i >= 6;
            String file = (survival ? "survival" : "creative") + i + ".bin";
            var buf = Unpooled.wrappedBuffer(Files.readAllBytes(frames.resolve(file)));
            try {
                var packet = new ClientboundContainerSetContentPacket(buf);
                var items = packet.getItems();
                require(!buf.isReadable() && packet.getContainerId() == 0 && items.length == 46, file);
                var first = GeyserItemStack.from(session, items[10]);
                var material = Boolean.getBoolean("sft.mapped") ? "geyser_custom:synthetic_diamond" : "minecraft:diamond";
                var data = first.getItemData(session);
                require(material.equals(data.getDefinition().getIdentifier()), "diamond mapping " + file);
                var display = data.getTag().getCompound("display");
                var name = survival ? "Test diamond" : "Synthetic Diamond";
                var lore = survival ? List.of("Lookup only") : List.of("", "This item can be used in a",
                        "workbench and acts like a normal Diamond");
                require(name.equals(plain(display.getString("Name"))) && lore.equals(
                        display.getList("Lore", NbtType.STRING).stream().map(BedrockProbe::plain).toList()),
                        "diamond display " + file + " " + display);
                for (int j = 0; j <= items.length; j++) {
                    var value = j == items.length ? packet.getCarriedItem() : items[j];
                    int count = j == 10 ? 6 : j == 12 || j == (holding ? items.length : 13) ? 1 : 0;
                    if (count == 0) {
                        require(InventoryUtils.isEmpty(value), "extra item " + file + " " + j);
                    } else {
                        var stack = GeyserItemStack.from(session, value);
                        require(stack.getAmount() == count && InventoryUtils.canStack(first, stack)
                                && data.getTag().equals(stack.getItemData(session).getTag()),
                                "mixed inventory " + file + " " + j);
                    }
                }
            } finally {
                buf.release();
            }
        }
    }

    private void full(String file, GeyserItemStack expected) throws Exception {
        var input = Unpooled.wrappedBuffer(Files.readAllBytes(root.resolve(file + ".bin")));
        try {
            var packet = new ClientboundContainerSetContentPacket(input);
            require(!input.isReadable() && packet.getContainerId() == 4 && packet.getStateId() == 78
                    && packet.getItems().length == 1 && packet.getItems()[0].getAmount() == 9
                    && packet.getCarriedItem().getAmount() == 2, "full inventory " + file);
            for (var item : List.of(packet.getItems()[0], packet.getCarriedItem())) {
                var stack = GeyserItemStack.from(session, item);
                require(InventoryUtils.canStack(expected, stack), "Geyser stacking " + file);
                require(expected.getItemData(session).getTag().equals(stack.getItemData(session).getTag()),
                        "Bedrock tag mismatch " + file);
            }
        } finally {
            input.release();
        }
    }

    private static String plain(String text) {
        return text.replaceAll("§.", "");
    }

    private GeyserItemStack slot(String file, int count, String name, String... lore) throws Exception {
        var input = Unpooled.wrappedBuffer(Files.readAllBytes(root.resolve(file + ".bin")));
        var wire = Unpooled.buffer();
        try {
            var java = new ClientboundContainerSetSlotPacket(input);
            require(!input.isReadable() && java.getContainerId() == 4 && java.getStateId() == 77
                    && java.getSlot() == 3 && java.getItem().getAmount() == count, "Java slot " + file);
            var stack = GeyserItemStack.from(session, java.getItem());
            stack.setNetId(++netId);
            var item = stack.getItemData(session);
            var packet = new InventorySlotPacket();
            packet.setContainerId(java.getContainerId());
            packet.setSlot(java.getSlot());
            packet.setContainerNameData(new FullContainerName(ContainerSlotType.INVENTORY, null));
            packet.setStorageItem(ItemData.AIR);
            packet.setItem(item);
            var codec = GameProtocol.getBedrockCodec(session.protocolVersion());
            var helper = codec.createHelper();
            helper.setItemDefinitions(session.getItemMappings());
            helper.setBlockDefinitions(session.getBlockMappings());
            codec.tryEncode(helper, wire, packet);
            var id = codec.getPacketDefinition(InventorySlotPacket.class).getId();
            // The receiver is a client. Geyser's server decoder rejects clientbound slots.
            var client = clientCodec(session.protocolVersion());
            var decoder = client.createHelper();
            decoder.setItemDefinitions(session.getItemMappings());
            decoder.setBlockDefinitions(session.getBlockMappings());
            var result = (InventorySlotPacket) client.tryDecode(decoder, wire, id);
            var decoded = result.getItem();
            boolean rune = file.equals("dynamic");
            String material = Boolean.getBoolean("sft.mapped")
                    ? (rune ? "geyser_custom:ancient_rune_enchantment" : "geyser_custom:reinforced_alloy_ingot")
                    : (rune ? "minecraft:firework_star" : "minecraft:iron_ingot");
            require(!wire.isReadable() && result.getContainerId() == 4 && result.getSlot() == 3
                    && decoded.getCount() == count && decoded.getNetId() == netId
                    && material.equals(decoded.getDefinition().getIdentifier())
                    && item.getTag().equals(decoded.getTag()),
                    "Bedrock slot " + file + " " + decoded.getDefinition().getIdentifier());
            var display = decoded.getTag().getCompound("display");
            var lines = display.getList("Lore", NbtType.STRING).stream().map(BedrockProbe::plain).toList();
            require(name.equals(plain(display.getString("Name"))) && lines.equals(List.of(lore)), "display " + file);
            return stack;
        } finally {
            input.release();
            wire.release();
        }
    }
}
