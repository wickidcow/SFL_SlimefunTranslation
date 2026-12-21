package dev.albionmc.translation;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.GameType;
import static net.minecraft.core.component.DataComponents.*;

/** One outbound handler per connection. Never consult Bukkit or inventories on Netty. */
final class InventoryView extends ChannelOutboundHandlerAdapter {
    record Rule(Item type, Component original, Component name, List<Component> before, ItemLore replacement) {
        static Rule build(ItemStack base, String name, List<String> lore) {
            Component original = base.get(CUSTOM_NAME);
            if (original == null || name.isBlank() || name.length() > 256 || lore.size() > 64
                    || lore.stream().anyMatch(s -> s.length() > 256)) return null;
            var before = base.getOrDefault(LORE, ItemLore.EMPTY).lines();
            var after = new ArrayList<Component>();
            for (int i = 0; i < lore.size(); i++) {
                after.add(i < before.size() ? replace(before.get(i), lore.get(i)) : Component.literal(lore.get(i)));
            }
            return new Rule(base.getItem(), original, replace(original, name), List.copyOf(before),
                    before.equals(after) ? null : new ItemLore(List.copyOf(after)));
        }

        private static Component replace(Component source, String text) {
            return source.getString().equals(text) ? source : Component.literal(text).setStyle(source.getStyle());
        }

        ItemStack apply(ItemStack input) {
            if (input.getItem() != type || !original.equals(input.get(CUSTOM_NAME))) return input;
            // Reuse only the compiled text. Stacks and per-item lore stay isolated.
            ItemLore updated = null;
            if (replacement != null) {
                var lines = input.getOrDefault(LORE, ItemLore.EMPTY).lines();
                if (lines.equals(before)) {
                    updated = replacement;
                } else if (before.size() == replacement.lines().size() && lines.size() >= before.size()) {
                    var after = replacement.lines();
                    List<Component> partial = null;
                    // Preserve charge, counters and third-party lines verbatim.
                    for (int i = 0; i < before.size(); i++) {
                        if (before.get(i).equals(lines.get(i)) && !before.get(i).equals(after.get(i))) {
                            if (partial == null) partial = new ArrayList<>(lines);
                            partial.set(i, after.get(i));
                        }
                    }
                    if (partial != null) updated = new ItemLore(partial);
                }
            }
            if (updated == null && name == original) return input;
            ItemStack copy = input.copy();
            if (name != original) copy.set(CUSTOM_NAME, name);
            if (updated != null) copy.set(LORE, updated);
            return copy;
        }
    }

    private final String key;
    private volatile Map<String, Rule> rules;

    boolean select(Map<String, Rule> next) {
        if (rules == next) return false;
        rules = next;
        return true;
    }
    private boolean survival;
    volatile boolean suspended;
    volatile boolean failed;

    InventoryView(String key, Map<String, Rule> rules, boolean survival) {
        this.key = key;
        this.rules = rules;
        this.survival = survival;
    }

    private ItemStack render(ItemStack stack, Map<String, Rule> rules) {
        if (stack.isEmpty()) return stack;
        var data = stack.get(CUSTOM_DATA);
        if (data == null) return stack;
        var values = data.getUnsafe().getCompound("PublicBukkitValues").orElse(null);
        if (values == null) return stack;
        var rule = rules.get(values.getStringOr(key, ""));
        return rule == null ? stack : rule.apply(stack);
    }

    private Object project(Object msg) {
        if (msg instanceof ClientboundGameEventPacket game && game.getEvent() == ClientboundGameEventPacket.CHANGE_GAME_MODE)
            survival = game.getParam() == GameType.SURVIVAL.getId();
        if (msg instanceof ClientboundRespawnPacket respawn)
            survival = respawn.commonPlayerSpawnInfo().gameType() == GameType.SURVIVAL;
        if (!survival || suspended) return msg;
        var selected = rules;
        if (msg instanceof ClientboundContainerSetSlotPacket p) {
            var item = render(p.getItem(), selected);
            if (item != p.getItem()) return new ClientboundContainerSetSlotPacket(p.getContainerId(), p.getStateId(), p.getSlot(), item);
        } else if (msg instanceof ClientboundSetCursorItemPacket p) {
            var item = render(p.contents(), selected);
            if (item != p.contents()) return new ClientboundSetCursorItemPacket(item);
        } else if (msg instanceof ClientboundSetPlayerInventoryPacket p) {
            var item = render(p.contents(), selected);
            if (item != p.contents()) return new ClientboundSetPlayerInventoryPacket(p.slot(), item);
        } else if (msg instanceof ClientboundContainerSetContentPacket p) {
            List<ItemStack> items = null;
            for (int i = 0; i < p.items().size(); i++) {
                var old = p.items().get(i);
                var item = render(old, selected);
                if (item != old) {
                    if (items == null) items = new ArrayList<>(p.items());
                    items.set(i, item);
                }
            }
            var cursor = render(p.carriedItem(), selected);
            if (items != null || cursor != p.carriedItem())
                return new ClientboundContainerSetContentPacket(p.containerId(), p.stateId(),
                        items == null ? p.items() : items, cursor);
        }
        return msg;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        Object out = msg;
        if (!failed) {
            try {
                out = project(msg);
            } catch (RuntimeException | LinkageError ex) {
                failed = true;
                System.getLogger("SlimefunLegacyTranslation").log(System.Logger.Level.WARNING,
                        "Inventory rendering disabled for this connection", ex);
            }
        }
        ctx.write(out, promise);
    }
}
