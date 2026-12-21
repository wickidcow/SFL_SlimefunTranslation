package test;

import java.lang.reflect.Proxy;
import java.util.*;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/** Disposable, in-memory Vault economy. No databases or real balances. */
public final class Ledger extends JavaPlugin {
    private final Map<UUID, Double> accounts = new HashMap<>();

    public void onEnable() {
        if (!Boolean.getBoolean("sft.disposable") || !Boolean.getBoolean("sft.payments")
                || !Bukkit.getIp().equals("127.0.0.1") || Bukkit.getOnlineMode()
                || !Bukkit.getOnlinePlayers().isEmpty()
                || Bukkit.getServicesManager().load(Economy.class) != null) {
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        Economy economy = (Economy) Proxy.newProxyInstance(Economy.class.getClassLoader(),
                new Class<?>[]{Economy.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getName", "toString" -> "SftTestLedger";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "isEnabled", "hasAccount", "createPlayerAccount" -> true;
                    case "hasBankSupport" -> false;
                    case "fractionalDigits" -> 2;
                    case "currencyNamePlural", "currencyNameSingular" -> "credit";
                    case "format" -> args[0].toString();
                    case "getBalance", "has", "depositPlayer", "withdrawPlayer" -> apply(method.getName(), args);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        Bukkit.getServicesManager().register(Economy.class, economy, this, ServicePriority.Normal);
    }

    private synchronized Object apply(String method, Object[] args) {
        UUID id = ((OfflinePlayer) args[0]).getUniqueId();
        double balance = accounts.getOrDefault(id, 0.0);
        if (method.equals("getBalance")) return balance;
        double amount = (Double) args[args.length - 1];
        if (method.equals("has")) return balance >= amount;
        boolean debit = method.equals("withdrawPlayer");
        if (!Double.isFinite(amount) || amount < 0 || (debit && balance < amount))
            return new EconomyResponse(0, balance, EconomyResponse.ResponseType.FAILURE, "Declined");
        double updated = balance + (debit ? -amount : amount);
        accounts.put(id, updated);
        return new EconomyResponse(amount, updated, EconomyResponse.ResponseType.SUCCESS, null);
    }
}
