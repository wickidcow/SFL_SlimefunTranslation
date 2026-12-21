import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.cloudburstmc.protocol.bedrock.data.inventory.ContainerSlotType;
import org.cloudburstmc.protocol.bedrock.data.inventory.FullContainerName;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.ItemStackResponseStatus;
import org.cloudburstmc.protocol.bedrock.packet.ItemStackRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemStackResponsePacket;
import org.geysermc.geyser.inventory.GeyserItemStack;
import org.geysermc.geyser.inventory.InventoryHolder;
import org.geysermc.geyser.inventory.PlayerInventory;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.geysermc.geyser.registry.java.BuiltInJavaRegistries;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.translator.inventory.InventoryTranslator;
import org.geysermc.geyser.util.InventoryUtils;
import org.geysermc.geyser.translator.protocol.bedrock.BedrockItemStackRequestTranslator;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.GameMode;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetContentPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.ServerboundContainerClickPacket;
import static org.mockito.Mockito.*;

public final class RequestProbe {
    private final GeyserSession session;
    private final PlayerInventory inventory;
    private final List<ServerboundContainerClickPacket> clicks = new ArrayList<>();
    private final List<ItemStackResponsePacket> replies = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        var dir = Path.of(args[0]);
        var geyser = BedrockProbe.initialize();
        int step = 0;
        for (int protocol : GameProtocol.SUPPORTED_BEDROCK_PROTOCOLS) {
            var probe = new RequestProbe(BedrockProbe.session(geyser, protocol));
            for (int action = 0; action < 5; action++) {
                String key = protocol + "-" + step++;
                Path file = dir.resolve(key + ".inventory");
                for (int i = 0; i < 12000 && !Files.exists(file); i++) Thread.sleep(10);
                if (Files.size(file) > 65536) throw new AssertionError("oversize inventory");
                byte[] result = probe.request(Files.readAllBytes(file), action);
                Files.move(Files.write(dir.resolve("response.tmp"), result), dir.resolve(key + ".click"),
                        StandardCopyOption.ATOMIC_MOVE);
                System.out.println("REQUEST PASS " + key);
            }
        }
    }

    private RequestProbe(GeyserSession session) {
        this.session = session;
        var ids = new AtomicInteger(1);
        when(session.getNextItemNetId()).thenAnswer(call -> ids.incrementAndGet());
        when(session.javaRegistries()).thenReturn(BuiltInJavaRegistries.PROVIDER);
        when(session.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(session.isEmulatePost1_16Logic()).thenReturn(true);
        when(session.takeInventoryClick()).thenReturn(true);
        inventory = new PlayerInventory(session);
        var holder = new InventoryHolder<PlayerInventory>(session, inventory, InventoryTranslator.PLAYER_INVENTORY_TRANSLATOR);
        when(session.getPlayerInventory()).thenReturn(inventory);
        when(session.getPlayerInventoryHolder()).thenReturn(holder);
        doReturn(holder).when(session).getInventoryHolder();
        doAnswer(call -> {
            if (call.getArgument(0) instanceof ItemStackResponsePacket response) replies.add(response);
            return null;
        }).when(session).sendUpstreamPacket(any());
        doAnswer(call -> {
            if (call.getArgument(0) instanceof ServerboundContainerClickPacket click) clicks.add(click);
            return null;
        }).when(session).sendDownstreamGamePacket(any());
    }

    private ItemStackRequestSlotData slot(int index) {
        var type = index == 0 ? ContainerSlotType.CURSOR : ContainerSlotType.INVENTORY;
        var stack = index == 0 ? inventory.getCursor() : inventory.getItem(index);
        return new ItemStackRequestSlotData(type, index, stack.getNetId(), new FullContainerName(type, null));
    }

    private byte[] request(byte[] frame, int action) throws Exception {
        var input = Unpooled.wrappedBuffer(frame);
        var buffer = Unpooled.buffer();
        try {
            int state = input.readInt();
            var full = new ClientboundContainerSetContentPacket(input);
            if (input.isReadable() || full.getContainerId() != 0 || full.getItems().length != 46)
                throw new AssertionError("expected player inventory");
            inventory.setStateId(state);
            inventory.resetNextStateId();
            for (int i : new int[]{10,12,13})
                inventory.setItem(i, GeyserItemStack.from(session, full.getItems()[i]), session);
            inventory.setCursor(GeyserItemStack.from(session, full.getCarriedItem()), session);
            var reference = inventory.getItem(13);
            var expectedTag = reference.getItemData(session).getTag();
            if (!"geyser_custom:synthetic_diamond".equals(reference.getItemData(session).getDefinition().getIdentifier()))
                throw new AssertionError("unmapped diamond");
            for (var stack : List.of(inventory.getItem(10), inventory.getItem(12), inventory.getCursor())) {
                if (!stack.isEmpty() && (!InventoryUtils.canStack(reference, stack)
                        || !expectedTag.equals(stack.getItemData(session).getTag())))
                    throw new AssertionError("inconsistent inventory and cursor presentation");
            }
            ItemStackRequestAction move = switch (action) {
                case 0 -> new TakeAction(1, slot(12), slot(0));
                case 1 -> new PlaceAction(1, slot(0), slot(10));
                case 2 -> new TakeAction(7, slot(10), slot(0));
                case 3 -> new PlaceAction(1, slot(0), slot(12));
                case 4 -> new PlaceAction(6, slot(0), slot(10));
                default -> throw new AssertionError(action);
            };
            var packet = new ItemStackRequestPacket();
            int id = -1 - action * 2;
            packet.getRequests().add(new ItemStackRequest(id, new ItemStackRequestAction[]{move}, new String[0]));
            var client = BedrockProbe.clientCodec(session.protocolVersion());
            var server = GameProtocol.getBedrockCodec(session.protocolVersion());
            client.tryEncode(client.createHelper(), buffer, packet);
            var decoded = (ItemStackRequestPacket) server.tryDecode(server.createHelper(), buffer,
                    client.getPacketDefinition(ItemStackRequestPacket.class).getId());
            if (buffer.isReadable()) throw new AssertionError("trailing request bytes");
            clicks.clear();
            replies.clear();
            new BedrockItemStackRequestTranslator().translate(session, decoded);
            if (clicks.size() != 1 || replies.size() != 1 || replies.getFirst().getEntries().size() != 1)
                throw new AssertionError("unexpected clicks " + clicks + " replies " + replies);
            buffer.clear();
            server.tryEncode(server.createHelper(), buffer, replies.getFirst());
            var reply = (ItemStackResponsePacket) client.tryDecode(client.createHelper(), buffer,
                    server.getPacketDefinition(ItemStackResponsePacket.class).getId());
            if (buffer.isReadable() || reply.getEntries().size() != 1) throw new AssertionError("bad response");
            var response = reply.getEntries().getFirst();
            if (response.getRequestId() != id || response.getResult() != ItemStackResponseStatus.OK
                    || response.getContainers().size() != 2) throw new AssertionError(response);
            int target = action == 0 || action == 3 ? 12 : 10;
            int remaining = new int[]{0, 7, 0, 1, 6}[action];
            int carried = new int[]{1, 0, 7, 6, 0}[action];
            boolean seenCursor = false, seenTarget = false;
            for (var container : response.getContainers()) {
                if (container.getItems().size() != 1) throw new AssertionError(response);
                var item = container.getItems().getFirst();
                boolean cursor = container.getContainer() == ContainerSlotType.CURSOR;
                if (cursor) seenCursor = true;
                else if (container.getContainer() == ContainerSlotType.INVENTORY) seenTarget = true;
                var predicted = cursor ? inventory.getCursor() : inventory.getItem(target);
                if (item.getSlot() != (cursor ? 0 : target) || item.getCount() != (cursor ? carried : remaining)
                        || predicted.getAmount() != item.getCount() || item.getStackNetworkId() != predicted.getNetId())
                    throw new AssertionError(response);
            }
            if (!seenCursor || !seenTarget) throw new AssertionError("missing cursor or inventory response");
            buffer.clear();
            clicks.getFirst().serialize(buffer);
            byte[] result = new byte[buffer.readableBytes()];
            buffer.readBytes(result);
            return result;
        } finally {
            input.release();
            buffer.release();
        }
    }
}
