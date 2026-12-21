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

## Tagged-template preview on Paper 26.4.1

The following separate checks use build 81, the same PR 799 core as above and preview SHA-256 `696468f67d599f649b3a5cfd7e63af7be333a9fcf07f9a8532c08ed33abdd5a1`. See [full registry results](../test/BUNDLE.md) for the difference between custom names, tagged icons and vanilla recipes. Earlier results on this page describe a different jar.

### Connected inventory and storage

The native sequence passed 17 checks installed, 20 removed and 20 restored. The worst interaction tick on those three boots was 17.50 ms. Tests included saved-stack merges, crafting, shift transfers, both drag buttons, cursor contents and mode transitions.

For the combined storage test, use the payment setup above on 26.4.1 and add `-Dsft.allStorage=true`. Keep `-Dsft.storage=true -Dsft.payments=true -Dsft.disposable=true`, a fixed unused column and the same world and databases for the three boots. Enable readback on the second and third boots. Use the test catalog in legacy/wire, Networks 1.0.72 and QuickShop-Hikari 6.3.0.5 with the isolated Vault ledger. Keep the fixture out of distribution.

```sh
python3 legacy/wire/check-runs.py storage 26.4.1 installed.log removed.log restored.log
```

All three boots passed backpack, Cargo barrel withdrawal and reinsertion, placed Quantum and QuickShop checks. Quantum retained 80 units including its output buffer. The buffer began at zero on creation and 64 on both restarts. Each three-unit withdrawal left 13 cached and 64 buffered, and reinsertion restored 80. The template merged with a fresh item each time. QuickShop rejected the unfunded order, transferred three items for three credits and restored the initial balances and stock on sale back.

An earlier exploratory readback timed out during overlapping local server startup. That run and an interrupted catalog process were excluded. The verified sequence used a fresh column and serial server boots. The three short storage intervals had respectively one, two and two ticks above 50 ms, with maxima of 104.42, 236.77 and 225.89 ms. These measurements include fixture setup. They do not establish a production latency bound or cover automatic Cargo routing on this version.

### Full-bundle load, December 21, 2026

The candidate compiled byte-for-byte identically against Paper 26.3, 26.4 and 26.4.1. On 26.4.1 a separate StackProbe passed 627 template checks, three saved-item merges, the outbound codec and 110,000 display stack assertions. It also verified lore-only presentation without introducing a custom name, rejection of an incorrect rule ID, and passthrough for externally named and untagged copies.

For the paired eight-client run use the sustained protocol above with Paper 26.4.1 build 81, PR 799, the complete r163 bundle and its runtime dependencies. Remove StackProbe, install TranslationWireTest compiled against this Paper version and use the English and French fixtures from legacy/wire. Set `-Dsft.fullBundle=true` alongside the group and disposable flags and 3,600 rounds. This delays connections until 2,400 ticks after enable so the larger catalog can settle. Use a loopback flat world, three active processors, fixed 1,440 MiB heap and G1. Stop and restart between runs. Verify both logs with `python3 legacy/wire/check-runs.py load 26.4.1 control.log enabled.log`.

| Translation | Ticks | Seconds | p95 ms | p99 ms | Max ms | Over 50 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Removed | 3,603 | 180.122 | 5.21 | 10.53 | 52.75 | 1 |
| Installed | 3,603 | 180.111 | 6.50 | 13.23 | 62.72 | 2 |

All 45 addon binaries matched the manifest and enabled and disabled once per boot. The installed run reported 10,923 entries, zero skips, three catalogs and 83 English rules before login. Both runs passed 28,800 snapshots covering 1,555,200 stacks, 160 separate slot clicks and ten contested pickups with one winner each. Each return restored the 1,485 diamonds and personal inventory bytes matched. Both intervals averaged approximately 20 TPS. The higher enabled tail timings warrant repeat measurements on the final core. This single pair cannot predict a live server's behavior.

### Newer client protocols and automatic Cargo, December 21, 2026

The [two-JVM ViaVersion tests](BRIDGE.md) used the same tagged-template preview with Java 26.4 and 26.4.1 protocols on Paper 26.3 build 273. Both passed the three-boot inventory sequence. These results extend the earlier native checks. Real graphical clients and Geyser remain unverified.

For automatic Cargo, use the [Cargo setup](README.md) with Paper 26.4.1 build 81, PR 799, Networks 1.0.72, a clean flat world and a fixed unused height. This run used `-Dsft.cargoY=147`. Use the English, French and Canadian French test catalogs and enable `-Dsft.locales=true` on **both** Translation boots. Keep the same database and world on removal and restoration. Enable `-Dsft.cargoReadback=true` only on the two restarts.

```sh
python3 legacy/wire/check-runs.py cargo 26.4.1 initial.log removed.log restored.log
```

The four-lane manager crossed a chunk boundary and delivered 3,216 items from 96 stacks. The fixture checked full destinations, 16 cancelled inserts, a 64-item smart-fill cap per lane and the subsequent bulk transfer. It recorded 201 attempts and 44 cycles after release. The readbacks with Translation removed and restored observed 6 and 14 live manager cycles respectively, with empty sources and the same totals. All four language changes preserved 768 visible items in the first barrel on both enabled boots. The probe compared normalized item bytes and counts per lane. The 408 measured transfer ticks had p95 3.49 ms, p99 15.23 ms and one tick over 50 ms at 78.73 ms. This was a functional transfer test without a matched performance control.
