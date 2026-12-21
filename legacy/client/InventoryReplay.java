import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

import static net.minecraft.core.component.DataComponents.*;

/** Standalone Java client check. All packets come from the disposable SftWireTest fixture. */
public final class InventoryReplay {
    private static final List<String> ORIGINAL = List.of("Synthetic Diamond", "",
            "This item can be used in a", "workbench and acts like a normal Diamond");
    private static final List<String> PREVIEW = List.of("Test diamond", "Lookup only");
    private final RegistryAccess registry = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    private ItemStack original;
    private ItemStack translated;
    private int frames;
    private int tooltips;
    private int echoes;

    // 26.4 added a section argument. Use the public constructor from the client being tested.
    private static Slot inventorySlot() {
        var inventory = new SimpleContainer(1);
        try {
            if (SharedConstants.getProtocolVersion() == 777)
                return Slot.class.getConstructor(Container.class, int.class, int.class, int.class)
                        .newInstance(inventory, 0, 0, 0);
            var section = Class.forName("net.minecraft.world.inventory.Slot$Section");
            return Slot.class.getConstructor(Container.class, int.class, int.class, int.class, section)
                    .newInstance(inventory, 0, 0, 0, section.getField("INVENTORY").get(null));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Unexpected client slot API", error);
        }
    }

    private static void insert(Slot target, ItemStack stack, Path file) {
        check(AbstractContainerMenu.canItemQuickReplace(target, stack, false), "Drag rejected " + file);
        check(target.safeInsert(stack.copy()).isEmpty(), "Unmerged item " + file);
    }

    private static void check(boolean ok, String detail) {
        if (!ok) throw new IllegalStateException(detail);
    }

    private ClientboundContainerSetContentPacket decode(Path file) throws IOException {
        check(Files.size(file) > 0 && Files.size(file) <= 65536, "Unexpected fixture size " + file);
        var buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(Files.readAllBytes(file)), registry);
        try {
            var packet = ClientboundContainerSetContentPacket.STREAM_CODEC.decode(buf);
            check(!buf.isReadable() && packet.containerId() == 0 && packet.items().size() == 46,
                    "Incomplete or unexpected inventory " + file);
            return packet;
        } finally {
            buf.release();
        }
    }

    private void echo(ItemStack stack, Path file) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registry);
        try {
            var codec = ServerboundSetCreativeModeSlotPacket.STREAM_CODEC;
            codec.encode(buf, new ServerboundSetCreativeModeSlotPacket(10, stack.copy()));
            var decoded = codec.decode(buf);
            check(!buf.isReadable() && decoded.slotNum() == 10
                    && ItemStack.matches(decoded.itemStack(), original.copyWithCount(6)), "Creative echo " + file);
            echoes++;
        } finally {
            buf.release();
        }
    }

    private static ItemStack withoutText(ItemStack stack) {
        var copy = stack.copyWithCount(1);
        copy.remove(CUSTOM_NAME);
        copy.remove(LORE);
        return copy;
    }

    private void diamond(ItemStack stack, int count, boolean preview, Path file) {
        check(stack.getItem() == Items.DIAMOND && stack.getCount() == count, "Diamond count " + file);
        var values = stack.get(CUSTOM_DATA).copyTag().getCompound("PublicBukkitValues").orElseThrow();
        check("SYNTHETIC_DIAMOND".equals(values.getStringOr("slimefun:slimefun_item", "")), "Legacy ID " + file);
        var lines = stack.getTooltipLines(Item.TooltipContext.EMPTY, null, TooltipFlag.NORMAL)
                .stream().map(Component::getString).toList();
        check(lines.equals(preview ? PREVIEW : ORIGINAL), "Wrong tooltip " + file);
        check(ItemStack.matches(withoutText(stack), withoutText(original)), "Non-text component drift " + file);
        check(ItemStack.isSameItemSameComponents(stack, preview ? translated : original), "Stack mismatch " + file);
        tooltips++;
    }

    private void frame(Path dir, String stage, boolean preview, boolean holding) throws IOException {
        Path file = dir.resolve(stage + ".bin");
        var packet = decode(file);
        boolean fresh = stage.equals("fresh");
        var inventory = inventorySlot();
        for (int slot = 0; slot < packet.items().size(); slot++) {
            var stack = packet.items().get(slot);
            if (fresh && slot == 1) {
                check(stack.getItem() == Items.DIRT && stack.getCount() == 1, "Input " + file);
                continue;
            }
            int count = fresh ? (slot == 0 ? 4 : slot == 12 ? 8 : 0) : switch (slot) {
                case 10 -> 6;
                case 12 -> 1;
                case 13 -> holding ? 0 : 1;
                default -> 0;
            };
            if (count == 0) {
                check(stack.isEmpty(), "Unexpected slot " + slot + " in " + file);
                continue;
            }
            diamond(stack, count, preview, file);
            if (!fresh || slot != 0) insert(inventory, stack, file);
        }
        if (fresh) {
            // Predict taking the four-item recipe output into the eight saved items.
            insert(inventory, packet.items().getFirst(), file);
        }
        if (holding) {
            diamond(packet.carriedItem(), 1, preview, file);
            insert(inventory, packet.carriedItem(), file);
        } else check(packet.carriedItem().isEmpty(), "Unexpected cursor " + file);
        check(inventory.getItem().getCount() == (fresh ? 12 : 8), "Total " + file);
        if (stage.startsWith("creative")) echo(packet.items().get(10), file);
        frames++;
    }

    private void run(Path root) throws IOException {
        original = decode(root.resolve("removed/merged.bin")).items().get(10).copy();
        translated = decode(root.resolve("installed/merged.bin")).items().get(10).copy();
        for (String boot : List.of("installed", "removed", "restored")) {
            var dir = root.resolve(boot);
            boolean active = !boot.equals("removed");
            if (!boot.equals("installed")) {
                frame(dir, "persisted", active, false);
                frame(dir, "fresh", active, false);
            }
            frame(dir, "merged", active, false);
            frame(dir, "holding", active, true);
            if (active) {
                for (int i = 0; i < 8; i += 2) {
                    frame(dir, "creative" + i, false, i == 6);
                    frame(dir, "survival" + (i + 1), true, i == 6);
                }
            }
        }
        check(frames == 26 && tooltips == 76 && echoes == 8, "Incomplete replay");
        var mixed = inventorySlot();
        mixed.set(original.copy());
        boolean compatible = AbstractContainerMenu.canItemQuickReplace(mixed, translated, false);
        var remainder = mixed.safeInsert(translated.copy());
        check(!compatible && ItemStack.matches(remainder, translated) && ItemStack.matches(mixed.getItem(), original),
                "Expected stale and refreshed copies to remain distinct");
        System.out.println("JAVA REPLAY PASS protocol=" + SharedConstants.getProtocolVersion()
                + " frames=" + frames + " tooltips=" + tooltips + " creative=" + echoes
                + " mixedStackable=" + compatible);
    }

    public static void main(String[] args) throws IOException {
        SharedConstants.tryDetectVersion();
        check(args.length == 2 && SharedConstants.getCurrentVersion().id().equals(args[0]), "Wrong client version");
        check(InventoryReplay.class.getResource("/net/minecraft/client/Minecraft.class") != null
                && InventoryReplay.class.getResource("/org/bukkit/Bukkit.class") == null, "Use only client libraries");
        Bootstrap.bootStrap();
        var lookup = VanillaRegistries.createWorldLookup();
        for (var pending : BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)) pending.apply();
        new InventoryReplay().run(Path.of(args[1]).resolve("java-" + SharedConstants.getProtocolVersion()));
    }
}
