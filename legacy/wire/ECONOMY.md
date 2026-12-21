# QuickShop settlement across restarts

Use only a fresh, private loopback test world, offline test identities and empty databases.
This fixture creates a shop, a barrel, player data and test balances. Never copy in a live
economy, whitelist, world, player data or permissions. Keep all probes out of distribution.

## Setup

1. Follow the [storage setup](STORAGE.md) for Legacy, Networks, QuickShop-Hikari and the English wire catalog. Compile the probe with `bash legacy/wire/build.sh storage`. Install Vault and EssentialsX instead of the in-memory SftTestLedger. Install Translation and TranslationWireTest. Configure QuickShop's basic tax rate to zero. In Essentials set the starting balance and minimum balance to zero and disable the starter kit. Leave other economy providers out.
2. Use a flat world with an unused column at x=8, a fixed loopback port, no compression, offline mode and an enforced whitelist. Allow only SftWireTest (`034c5831-a238-36ae-8fb7-0043a26ad8f9`) and SftMerchant (`853a7085-e41b-3d59-be44-411edf1bb6a0`). Both are scripted clients. The merchant connects once to create the account, then disconnects before checkout.
3. Keep `-Dsft.disposable=true -Dsft.storage=true -Dsft.storageX=8 -Dsft.payments=true` on all boots. Do not enable the combined storage, bridge, group or Cargo flags. Use the phases below in order. After each phase require ESSENTIALS PASS and STORAGE COMPLETE, wait for disconnect, then stop cleanly. Save logs/latest.log and a **separate local copy** of plugins/Essentials/userdata after shutdown. Do not publish account files. Preserve the same server data between phases. If interrupted, discard the fixture.

| Phase | Translation | Additional JVM flags | Buyer / merchant | Stock / purchased |
| --- | --- | --- | --- | --- |
| Initial purchase | Installed | `-Dsft.essentials=buy` | 7 / 3 | 5 / 3 |
| Sale back | Removed | `-Dsft.essentials=sell -Dsft.readback=true` | 10 / 0 | 8 / 0 |
| Final readback | Restored | `-Dsft.essentials=verify -Dsft.readback=true` | 10 / 0 | 8 / 0 |

The first purchase must fail with insufficient funds and leave all eight items and both balances untouched.
The only deposit gives ten test credits to the buyer. QuickShop's selling and buying paths use
a real player inventory, a separate offline seller and BuiltIn-Vault. The client picks up and
returns the purchased stack before shutdown and again after removal. The probe checks the
displayed text and compares normalized serialized bytes, similarity and counts on the server.
The second boot verifies the purchase before selling back. The last boot only verifies settlement.
The verifier checks the world and shop IDs, provider versions, completed phases and both saved balances.

```sh
python3 legacy/wire/check-runs.py essentials 26.4.1 buy.log sell.log verify.log \
  --balances accounts-buy accounts-sell accounts-verify
python3 legacy/wire/test_runs.py
```

## December 21, 2026

All three phases passed with the [corrected preview and master 4.1.85 core](QUALIFICATION.md#corrected-supreme-english-preview-december-21-2026),
Paper 26.4.1 build 81, Temurin 25, three active processors, G1, 1,300 MiB maximum heap and the
same Networks build as the combined storage test. The same shop survived both restarts.
Balances in the six stopped account files matched the expected values exactly.

| Additional component | SHA-256 |
| --- | --- |
| [QuickShop-Hikari 6.3.0.5](https://github.com/QuickShop-Community/QuickShop-Hikari/releases/tag/6.3.0.5) | `71426669cb38edd7dda09c2a969ae8288fc29790e859d972b4cb79b7f61e4294` |
| [Vault 1.7.3-b131](https://github.com/MilkBowl/Vault/releases/tag/1.7.3) | `a6b5ed97f43a5cf5bbaf00a7c8cd23c5afc9bd003f849875af8b36e6cf77d01d` |
| [EssentialsX 2.22.1-dev+42-1f02d08](https://ci.ender.zone/job/EssentialsX/1847/) | `9a62cf72473a03adcc8ae69b005ccd4d4cec8cd503b1862c8bd96d474ae424ac` |

The initial 2.22.0 trial reported an unsupported Paper version and was excluded. The newer
EssentialsX development build did not report that error. QuickShop warned that display logic
fell back to its last known implementation. Shop holograms and rendering remain unverified.
The short interaction windows included shop setup. The first had two ticks over 50 ms with a
maximum of 230.80 ms. The other maxima were 22.74 and 42.65 ms. These tests cover zero-tax
transactions and clean restarts. They do not establish checkout latency under load or cover
process failure during settlement, provider errors, tax splits or other economy providers.
