# Translation preview checks, December 20, 2026

Development binary SHA-256 `5b5a2bd79aeba8603433db3e756e69cbda2e5e0513f0f745b5c0e6856e640c6c`. The same source produced identical jars when compiled separately against the three Paper installations below with Temurin 25.0.5.1+2. Only the server version allowlist and rendering of matching lore changed in the runtime. Each rule now prepares static replacement lore once. Stacks still get detached copies, and partial matches with dynamic lines use a separate list.

Use only disposable loopback servers with the whitelist and flags in [the wire instructions](README.md). Never distribute the test plugins. Preserve each full console log through shutdown. Use the checker below for functional assertions, then review exceptions and timings separately. The offline fixtures could not reach external update, localization and authentication services.

## Native protocol

Run the single-player sequence from the wire instructions separately on each Paper build. Compile the wire harness against that build's classes and libraries. Use a fresh world for each version, then keep the same world for the two restarts. These runs used the Legacy build from [PR 799](https://github.com/wickidcow/Slimefun-Legacy/pull/799) reporting 4.1.85, SHA-256 `472864b85732655a28b624247afdf0da041c57340a6d3cf843ba80a39442585b`.

| Paper | Installed | Removed | Restored | Worst tick across the three runs |
| --- | ---: | ---: | ---: | ---: |
| 26.4 build 71 | 17 passed | 20 passed | 20 passed | 16.07 ms |
| 26.4.1 build 81 | 17 passed | 20 passed | 20 passed | 88.81 ms |

Both versions passed recipe rejection, crafting, shift transfers, left and right drags, cursor checks, creative echoes and survival restoration. Both restarts merged persisted items with newly crafted items and checked counts and normalized serialized bytes. On 26.4.1 a separate StackProbe run passed packet and codec assertions, 627 template comparisons and 110,000 display stack checks.

These are native TCP protocol clients using the matching Paper codecs. They do not cover graphical clients, Geyser or connections through ViaVersion to an older server.

## QuickShop settlement

Use the [storage setup](STORAGE.md) on Paper 26.3 build 273 with the same PR 799 core, Networks 1.0.72, QuickShop-Hikari 6.3.0.5 and Vault 1.7.3-b131. Set the basic shop tax rate to zero. Do not install any other economy. Set VAULT_JAR to the Vault jar's absolute path and run `bash legacy/wire/build.sh storage payments`. Install both test jars alongside Vault. Add `-Dsft.payments=true` to the storage flags. Use a new column and repeat with readback enabled, first removing and then restoring Translation. In this mode only the shop test runs.

The first exploratory call to the stock transfer service moved items without requesting payment. That world column was discarded. The committed fixture uses the manager's actionSelling and actionBuying checkout paths with a connected buyer, a separate seller, a registered barrel shop and an isolated customer inventory. QuickShop calls its BuiltIn-Vault provider. SftTestLedger keeps test balances in memory and starts empty on each boot.

All three runs passed the following sequence.

1. Reject the unfunded order. Check eight items in stock, an empty customer inventory and zero funds for both parties.
2. Deposit ten credits. Buy three items at one credit each. Check five remaining, three received and balances of seven and three. Pick up and return the paid items over TCP.
3. Sell the three back. Check eight in stock, an empty customer inventory and balances of ten and zero. Check the listing and move the stock to the cursor and back.

The listing and stock survived restarts. The ledger deliberately does not persist. This covers settlement through Vault with synthetic accounts. Tax splits, a production economy, failed provider commits and crash recovery remain separate tests. Each short checkout sequence had two ticks over 50 ms. Maxima were 259.26, 180.53 and 236.58 ms in boot order. They include initial shop and test setup and cannot establish checkout latency in isolation.

## Sustained inventory refresh

Use the eight-client setup from the wire instructions, adding `-Dsft.rounds=3600` on both boots. The default remains 240. Keep the same flat world, Paper 26.3 build 273, published Legacy 4.1.85, Networks 1.0.72, three active processors, G1 and fixed 960 MiB heap. After 20 warm-up refreshes per client the harness measures 3,600 per client. The click and contention checks follow the timed interval.

| Translation | Ticks | Seconds | p95 ms | p99 ms | Max ms | Over 50 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Earlier preview 7594e06 | 3,619 | 180.896 | 8.38 | 30.43 | 122.50 | 22 |
| Removed | 3,605 | 180.190 | 6.52 | 13.00 | 71.06 | 5 |
| Compiled lore | 3,605 | 180.202 | 6.44 | 11.93 | 66.09 | 3 |

Each run checked 28,800 snapshots containing 1,555,200 displayed stacks. The eight clients then completed 160 individual slot clicks and ten contested pickups with a single winner per round. The shared inventory returned to 1,485 items with normalized bytes intact, and the personal inventory bytes matched their starting values. One client lacked permission and the others exercised English and Canadian French views.

This is one three-minute sample per configuration on loopback. No production workload or latency was simulated. Ticks exceeding 50 ms occurred even without Translation. Compare repeated paired samples on the release candidate before attributing differences to the renderer. A functional pass alone does not qualify performance.

## Checking complete console logs

Run these commands from the repository root with the corresponding logs. Keep logs from the same fixture together. The checker cannot establish that two boots used the same world or jar. Verify those separately.

```sh
python3 legacy/wire/check-runs.py native 26.4 first.log removed.log restored.log
python3 legacy/wire/check-runs.py native 26.4.1 patch-first.log patch-removed.log patch-restored.log
python3 legacy/wire/check-runs.py payments 26.3 paid-first.log paid-removed.log paid-restored.log
python3 legacy/wire/check-runs.py load 26.3 control.log enabled.log
```

Repeat on the final Legacy candidate with the release addon set. Keep the development jar out of distribution.
