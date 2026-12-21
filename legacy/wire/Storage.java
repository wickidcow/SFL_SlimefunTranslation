package test;

import com.ghostchu.quickshop.QuickShop;
import com.ghostchu.quickshop.obj.QUserImpl;
import com.ghostchu.quickshop.shop.ContainerShop;
import com.ghostchu.quickshop.shop.SimpleInventoryTransaction;
import com.ghostchu.quickshop.shop.cache.SimpleShopInventoryCountCache;
import com.ghostchu.quickshop.shop.inventory.BukkitInventoryWrapper;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.player.PlayerBackpack;
import io.github.thebusybiscuit.slimefun4.core.networks.cargo.CargoNet;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.inventory.*;

final class Storage {
    private final Wire w;
    private final boolean payments = Boolean.getBoolean("sft.payments");
    private static final UUID SELLER = UUID.fromString("97707ad2-8e33-4318-9c6d-40f8e67a1571");
    private static final UUID MERCHANT = UUID.fromString("853a7085-e41b-3d59-be44-411edf1bb6a0");
    private final String phase = System.getProperty("sft.essentials");
    private final int x = Integer.getInteger("sft.storageX", 2);
    private final boolean resume = Boolean.getBoolean("sft.readback");
    private World world;
    private PlayerBackpack bag;
    private Inventory inv;
    private ContainerShop shop;
    private CargoNet net;
    private CompletableFuture<?> registration;

    Storage(Wire wire) { w = wire; }

    static void run(Wire wire) throws Exception {
        var s = new Storage(wire);
        wire.main(() -> {
            s.world = wire.player.getWorld();
            s.world.getChunkAt(s.x >> 4, 0).addPluginChunkTicket(wire.plugin);
        });
        int failures = 0;
        for (String test : s.payments && !Boolean.getBoolean("sft.allStorage") ? List.of("shop") : List.of("backpack", "cargo", "quantum", "shop")) {
            try {
                switch (test) {
                    case "backpack" -> s.backpack();
                    case "cargo" -> s.cargo();
                    case "quantum" -> s.quantum();
                    case "shop" -> s.shop();
                }
                wire.getLogger().info("STORAGE VERIFIED " + test + " restart=" + s.resume);
            } catch (Exception | LinkageError e) {
                failures++;
                wire.getLogger().log(Level.SEVERE, "STORAGE FAIL " + test, e);
                wire.main(() -> wire.player.closeInventory());
                wire.main(() -> wire.validate(wire.player.getItemOnCursor(), 0, "abort on occupied cursor"));
            }
        }
        check(failures == 0, "failed paths " + failures);
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new IllegalStateException(label);
    }

    private ItemStack stack(int count) {
        var result = w.template.clone();
        result.setAmount(count);
        return result;
    }

    private Block block(int z) { return world.getBlockAt(x, 104, z); }

    private Inventory barrel(int z) {
        var b = block(z);
        if (!resume) {
            check(b.isEmpty(), "choose an unused fixture column");
            b.setType(Material.BARREL, false);
        }
        return ((Barrel)b.getState()).getInventory();
    }

    private void place(int z, String id) {
        var b = block(z);
        check(b.isEmpty(), "fixture block occupied");
        b.setType(SlimefunItem.getById(id).getItem().getType(), false);
        var data = Slimefun.getDatabaseManager().getBlockDataController().createBlock(b.getLocation(), id);
        if (id.startsWith("CARGO")) data.setData("filter-type", "blacklist");
    }

    private void backpack() throws Exception {
        var db = Slimefun.getDatabaseManager().getProfileDataController();
        if (resume) {
            bag = db.getBackpackAsync(w.player, 1000+x).get(8, TimeUnit.SECONDS);
        } else {
            w.main(() -> {
                bag = db.createBackpack(w.player, "Wire", 1000+x, 9);
                bag.getInventory().setItem(0, stack(8));
            });
            var saved = new CompletableFuture<Void>();
            w.main(() -> db.saveBackpackInventoryAsync(bag).whenComplete((v,e) -> {
                if (e == null) saved.complete(null); else saved.completeExceptionally(e);
            }));
            saved.get(8, TimeUnit.SECONDS);
        }
        w.main(() -> {
            inv = bag.getInventory();
            w.validate(inv.getItem(0), 8, "bag initial");
        });
        w.roundTrip(inv, 8, "backpack");
    }

    private void cargo() throws Exception {
        w.main(() -> {
            inv = barrel(3);
            if (!resume) {
                place(4, "CARGO_NODE_INPUT");
                inv.setItem(0, stack(8));
            }
        });
        w.main(() -> {
            try {
                net = CargoNet.getNetworkFromLocationOrCreate(block(5).getLocation());
                var filter = net.getClass().getSuperclass().getDeclaredMethod("getItemFilter", Block.class);
                filter.setAccessible(true);
                filter.invoke(net, block(4));
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        });
        for (int i = 0; i < 20; i++) w.sync();
        w.main(() -> {
            try {

                var util = Class.forName(CargoNet.class.getPackageName()+".CargoUtils");
                var withdraw = util.getDeclaredMethod("withdrawFromVanillaInventory",
                        CargoNet.class.getSuperclass(), Block.class, ItemStack.class, Inventory.class);
                withdraw.setAccessible(true);
                var insert = util.getDeclaredMethod("insert", CargoNet.class.getSuperclass(), Map.class,
                        Block.class, Block.class, boolean.class, ItemStack.class, ItemStackWrapper.class);
                insert.setAccessible(true);
                w.validate(inv.getItem(0), 8, "cargo before");
                var taken = (ItemStack)withdraw.invoke(null, net, block(4), stack(3), inv);
                w.validate(taken, 3, "cargo withdrawn");
                w.validate(inv.getItem(0), 5, "cargo balance");
                var rest = (ItemStack)insert.invoke(null, net, new HashMap<>(), block(4), block(3),
                        true, taken, ItemStackWrapper.wrap(taken));
                w.validate(rest, 0, "cargo remainder");
                w.validate(inv.getItem(0), 8, "cargo merged");
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        });
        w.roundTrip(inv, 8, "cargo barrel");
    }

    private void quantum() throws Exception {
        if (!resume) w.main(() -> place(7, "NTW_QUANTUM_STORAGE_1"));
        for (int i = 0; i < 12; i++) w.sync();
        w.main(() -> {
            var loc = block(7).getLocation();
            var data = Slimefun.getDatabaseManager().getBlockDataController().getBlockDataFromCache(loc);
            var cache = NetworkQuantumStorage.getCaches().get(loc);
            check(cache != null && data != null, "quantum cache unavailable");
            if (!resume) NetworkQuantumStorage.setItem(data.getBlockMenu(), stack(1), 80L);
            var output = data.getBlockMenu().getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
            int buffered = output == null ? 0 : output.getAmount();
            w.validate(output, buffered, "quantum output");
            check(cache.getAmountLong() + buffered == 80, "quantum count " + cache.getAmountLong() + "+" + buffered);
            var test = Bukkit.createInventory(null, 9);
            check(test.addItem(cache.getItemStack().clone(), stack(1)).isEmpty(), "merge leftovers");
            w.getLogger().info("QUANTUM similar=" + cache.getItemStack().isSimilar(stack(1))
                    + " merged=" + test.getItem(0).getAmount() + " buffered=" + buffered);
            w.validate(cache.getItemStack(), 1, "quantum template");
            w.validate(test.getItem(0), 2, "quantum merged pair");
            for (int i = 1; i < test.getSize(); i++) w.validate(test.getItem(i), 0, "quantum split " + i);
            var take = cache.withdrawItem(3);
            w.validate(take, 3, "quantum withdrawal");
            check(cache.getAmountLong() + buffered == 77, "quantum balance");
            inv = Bukkit.createInventory(null, 9);
            inv.setItem(0, take);
        });
        w.roundTrip(inv, 3, "quantum withdrawal");
        w.main(() -> {
            var loc = block(7).getLocation();
            var cache = NetworkQuantumStorage.getCaches().get(loc);
            var menu = Slimefun.getDatabaseManager().getBlockDataController().getBlockDataFromCache(loc).getBlockMenu();
            var output = menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
            int buffered = output == null ? 0 : output.getAmount();
            w.validate(output, buffered, "quantum output after");
            w.getLogger().info("QUANTUM before return cache=" + cache.getAmountLong() + " output=" + buffered);
            var items = new ItemStack[]{inv.getItem(0)};
            NetworkQuantumStorage.tryInputItem(loc, items, cache);
            check(cache.getAmountLong() + buffered == 80 && items[0].getAmount() == 0, "quantum deposit amount=" + cache.getAmountLong() + " left=" + items[0].getAmount());
            w.validate(cache.getItemStack(), 1, "quantum after");
            NetworkQuantumStorage.syncBlock(loc, cache);
        });
    }

    private void paidTrade() throws Exception {
        var customer = new Inventory[1];
        w.main(() -> {
            var qs = QuickShop.getInstance();
            var economy = qs.getEconomyManager().provider();
            check(economy != null && economy.valid() && "SftTestLedger".equals(economy.providerName())
                    && "BuiltIn-Vault".equals(economy.name()), "requires isolated Vault ledger");
            var manager = qs.getShopManager();
            var actor = QUserImpl.createFullFilled(w.player);
            var owner = shop.getOwner();
            var dimension = world.getName();
            customer[0] = Bukkit.createInventory(null, 9);
            var view = new BukkitInventoryWrapper(customer[0]);
            var info = new com.ghostchu.quickshop.shop.SimpleInfo(shop.getLocation(),
                    com.ghostchu.quickshop.api.shop.ShopAction.PURCHASE_BUY, shop.getItem(), null, shop, false);
            check(!manager.actionSelling(w.player, view, economy, info, shop, 3)
                    && customer[0].isEmpty(), "unfunded purchase");
            w.validate(inv.getItem(0), 8, "unfunded stock");
            check(economy.balance(actor, dimension, null).signum() == 0
                    && economy.balance(owner, dimension, null).signum() == 0, "unfunded balances");
            check(economy.deposit(actor, dimension, null, java.math.BigDecimal.TEN), "fund test buyer");
            check(manager.actionSelling(w.player, view, economy, info, shop, 3), "purchase");
            w.validate(inv.getItem(0), 5, "paid stock");
            w.validate(customer[0].getItem(0), 3, "paid purchase");
            check(economy.balance(actor, dimension, null).doubleValue() == 7.0
                    && economy.balance(owner, dimension, null).doubleValue() == 3.0, "purchase balances");
            w.getLogger().info("VAULT purchase PASS buyer=7 seller=3 stock=5 received=3 decline=unfunded");
        });
        w.roundTrip(customer[0], 3, "paid goods");
        w.main(() -> {
            var qs = QuickShop.getInstance();
            var economy = qs.getEconomyManager().provider();
            var actor = QUserImpl.createFullFilled(w.player);
            var original = shop.shopType();
            try {
                shop.shopType(qs.getShopManager().shopTypeOrDefault("BUYING"));
                var info = new com.ghostchu.quickshop.shop.SimpleInfo(shop.getLocation(),
                        com.ghostchu.quickshop.api.shop.ShopAction.PURCHASE_SELL, shop.getItem(), null, shop, false);
                check(qs.getShopManager().actionBuying(w.player, new BukkitInventoryWrapper(customer[0]),
                        economy, info, shop, 3), "sell back");
            } finally {
                shop.shopType(original);
            }
            check(economy.balance(actor, world.getName(), null).doubleValue() == 10.0
                    && economy.balance(shop.getOwner(), world.getName(), null).signum() == 0, "sell balances");
            check(customer[0].isEmpty(), "inventory after sale");
            w.validate(inv.getItem(0), 8, "stock after sale");
            w.getLogger().info("VAULT sale PASS buyer=10 seller=0 stock=8");
        });
    }

    // Require both real Vault balances and all eight items before and after each phase.
    private int settlement(int buyer, int seller, int received) {
        var qs = QuickShop.getInstance();
        var economy = qs.getEconomyManager().provider();
        check(economy != null && economy.valid() && "BuiltIn-Vault".equals(economy.name())
                && "EssentialsX Economy".equals(economy.providerName()), "requires EssentialsX Economy");
        var actor = QUserImpl.createFullFilled(w.player);
        check(MERCHANT.equals(shop.getOwner().getUniqueId()) && !MERCHANT.equals(actor.getUniqueId())
                && Bukkit.getPlayer(MERCHANT) == null, "expected separate offline seller");
        check(economy.balance(actor, world.getName(), null).intValueExact() == buyer
                && economy.balance(shop.getOwner(), world.getName(), null).intValueExact() == seller,
                "unexpected account balances");
        w.validate(shop.getItem(), 1, "persistent listing");
        check(qs.getItemMatcher().matches(shop.getItem(), inv.getItem(0)), "persistent matcher");
        for (int i = 0; i < inv.getSize(); i++)
            w.validate(inv.getItem(i), i == 0 ? 8 - received : 0, "shop slot " + i);
        w.validate(w.player.getItemOnCursor(), 0, "buyer cursor");
        var contents = w.player.getInventory().getContents();
        int slot = -1;
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == null || contents[i].getType() != w.template.getType()) continue;
            check(slot == -1 && i < 36 && received > 0, "unexpected extra buyer stack");
            w.validate(contents[i], received, "buyer goods");
            slot = i;
        }
        check((slot < 0) == (received == 0), "missing purchased stack");
        return slot;
    }

    private void persistentTrade() throws Exception {
        int[] slot = {-1};
        w.main(() -> {
            var qs = QuickShop.getInstance();
            var manager = qs.getShopManager();
            var economy = qs.getEconomyManager().provider();
            if (phase.equals("buy")) {
                settlement(0, 0, 0);
                var view = new BukkitInventoryWrapper(w.player.getInventory());
                var info = new com.ghostchu.quickshop.shop.SimpleInfo(shop.getLocation(),
                        com.ghostchu.quickshop.api.shop.ShopAction.PURCHASE_BUY, shop.getItem(), null, shop, false);
                check(!manager.actionSelling(w.player, view, economy, info, shop, 3), "unfunded order");
                settlement(0, 0, 0);
                check(economy.deposit(QUserImpl.createFullFilled(w.player), world.getName(),
                        null, java.math.BigDecimal.TEN), "initial funding");
                settlement(10, 0, 0);
                check(manager.actionSelling(w.player, view, economy, info, shop, 3), "persistent purchase");
            }
            if (!phase.equals("verify")) slot[0] = settlement(7, 3, 3);
            else settlement(10, 0, 0);
        });
        if (slot[0] >= 0) w.paidPickup(slot[0]);
        w.main(() -> {
            if (phase.equals("sell")) {
                settlement(7, 3, 3);
                var qs = QuickShop.getInstance();
                var original = shop.shopType();
                try {
                    shop.shopType(qs.getShopManager().shopTypeOrDefault("BUYING"));
                    var info = new com.ghostchu.quickshop.shop.SimpleInfo(shop.getLocation(),
                            com.ghostchu.quickshop.api.shop.ShopAction.PURCHASE_SELL, shop.getItem(), null, shop, false);
                    check(qs.getShopManager().actionBuying(w.player, new BukkitInventoryWrapper(w.player.getInventory()),
                            qs.getEconomyManager().provider(), info, shop, 3), "persistent sale");
                } finally {
                    shop.shopType(original);
                }
            }
            boolean bought = phase.equals("buy");
            if (bought) settlement(7, 3, 3);
            else settlement(10, 0, 0);
            w.getLogger().info("ESSENTIALS PASS phase=" + phase + " world=" + world.getUID()
                    + " shop=" + shop.getShopId()
                    + (bought ? " buyer=7 seller=3 stock=5 received=3 decline=unfunded"
                              : " buyer=10 seller=0 stock=8 received=0"));
        });
    }

    private void shop() throws Exception {
        w.main(() -> {
            var qs = QuickShop.getInstance();
            var manager = qs.getShopManager();
            inv = barrel(9);
            if (resume) {
                shop = (ContainerShop)Objects.requireNonNull(manager.getShop(block(9).getLocation()), "missing persisted listing");
            } else {
                var wrapper = new BukkitInventoryWrapper(inv);
                var provider = qs.getInventoryWrapperManager();
                var link = provider.mklink(wrapper);
                shop = new ContainerShop(qs, -1L, block(9).getLocation(), 1.0, stack(1),
                        payments ? QUserImpl.createFullFilled(phase == null ? SELLER : MERCHANT, "SftMerchant", false)
                                : QUserImpl.createFullFilled(w.player), false, manager.shopTypeOrDefault("SELLING"),
                        manager.shopStateOrDefault("normal"), new HashMap<>(), null, true, null,
                        qs.getInventoryWrapperRegistry().find(provider), link, "Wire",
                        new HashMap<>(), new com.ghostchu.quickshop.economy.QSBenefitProvider(), new SimpleShopInventoryCountCache());
                registration = manager.registerShop(shop, true);
            }
        });
        if (!resume) registration.get(8, TimeUnit.SECONDS);
        w.main(() -> {
            var qs = QuickShop.getInstance();
            check(shop.getShopId() > 0, "listing was not persisted");
            if (!resume) shop.add(stack(1), 8);
            if (phase != null) return;
            w.validate(inv.getItem(0), 8, "shop stock");
            w.validate(shop.getItem(), 1, "shop listing");
            check(qs.getItemMatcher().matches(shop.getItem(), inv.getItem(0)), "shop matcher");
            var customer = Bukkit.createInventory(null, 9);
            var customerView = new BukkitInventoryWrapper(customer);
            var purchase = new SimpleInventoryTransaction(shop.getInventory(), customerView, shop.getItem(), 3);
            check(purchase.failSafeCommit(), "stock transfer " + purchase.getLastError());
            w.validate(inv.getItem(0), 5, "shop after transfer");
            w.validate(customer.getItem(0), 3, "customer receives");
            var returned = new SimpleInventoryTransaction(customerView, shop.getInventory(), shop.getItem(), 3);
            check(returned.failSafeCommit(), "stock return " + returned.getLastError());
            w.validate(customer.getItem(0), 0, "customer returned");
            w.validate(inv.getItem(0), 8, "shop after return");
            shop.remove(stack(1), 3);
            w.validate(inv.getItem(0), 5, "shop withdrawal");
            shop.add(stack(1), 3);
            w.validate(inv.getItem(0), 8, "shop restock");
        });
        if (phase != null) {
            persistentTrade();
            return;
        }
        if (payments) paidTrade();
        w.roundTrip(inv, 8, "shop inventory");
        w.main(() -> w.validate(shop.getItem(), 1, "listing after"));
    }
}
