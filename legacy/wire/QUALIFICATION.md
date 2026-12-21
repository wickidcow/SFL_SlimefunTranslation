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

## Corrected Supreme English preview, December 21, 2026

These checks used Translation SHA-256 `95d73c7065c18b0e2234a55623150250ee5cd73b5d3d0b27baebc92a1164b866` and the [master build and bundle](../test/BUNDLE.md#supreme-english-corrections-december-21-2026) from run 50735397501. This core still reports 4.1.85. The same Translation jar built against the published 4.1.85 core and Paper 26.3 build 273, and against the master core on Paper 26.4 build 71 and 26.4.1 build 81. The only runtime source change since the previous preview is the exact-text English catalog correction.

### Paired inventory refresh

The full-bundle setup above ran installed first, then removed, on the same Paper 26.4.1 world. Supply the removed log first to the verifier. All 45 addons matched the manifest, enabled and disabled once on both boots. Translation loaded 10,923 entries without skips, three catalogs and 99 English rules including the wire fixtures.

| Translation | Ticks | Seconds | p95 ms | p99 ms | Max ms | Over 50 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Installed | 3,634 | 181.654 | 11.70 | 37.32 | 214.36 | 26 |
| Removed | 3,636 | 181.748 | 12.17 | 39.17 | 165.90 | 28 |

Each boot verified 28,800 snapshots, 1,555,200 displayed stacks, 160 individual slot clicks and ten contested pickups. Each race had exactly one winner. All 1,485 items returned to their slots with normalized bytes intact and personal inventory bytes matched. Average throughput was about 20 TPS on both boots. The installed run had the longer worst tick. Startup overlapped other fixture preparation on the first boot, but the two measured intervals ran separately with no other test server running. Both logs recorded repeated unavailable Minecraft profile requests for the offline clients. This is one three-minute pair with synthetic traffic. It cannot establish a production latency bound or attribute a stall to a particular plugin.

### Connected inventory and storage

Each native sequence used the same player data across installation, removal and restoration. Both restarts verified merging saved diamonds with freshly crafted ones. The checks covered rejected recipes, shift transfers, left and right drags, creative echoes and switching modes while holding items. They compared normalized serialized bytes and counts on the server.

| Paper | Checks passed | Worst tick installed | Removed | Restored |
| --- | ---: | ---: | ---: | ---: |
| 26.3 build 273 | 57 | 24.61 ms | 61.25 ms | 48.61 ms |
| 26.4 build 71 | 57 | 33.09 ms | 8.30 ms | 8.78 ms |
| 26.4.1 build 81 | 57 | 17.62 ms | 11.94 ms | 5.39 ms |

The 26.3 server also passed 75 [Geyser requests](../bedrock/README.md) after the measured interaction windows. A separate 26.3 StackProbe passed the outbound codec, 627 template comparisons and 110,000 display stack checks. With the restored capture, all five protocols passed both mapping sets. The replay suite rejected the stale control. These are protocol and packet tests. They do not cover graphical clients or live Bedrock transport.

The combined storage and payment test above used a fresh column at x=8 on 26.4.1 with the bundle's Networks 1.0.72 (`00ff1774483b243a9c0973c8dbcd0d9d62320621240b2c2ce898782322e09cf4`), QuickShop-Hikari 6.3.0.5 and Vault 1.7.3-b131. All three boots passed backpack, Cargo barrel, Quantum withdrawal and return, listing and shop checks. QuickShop selected BuiltIn-Vault on every boot. The isolated ledger rejected an unfunded order, transferred three credits and three items, then restored the initial eight items and balances of ten and zero on sale back. The tests used a zero tax rate and fresh test balances on each boot. They do not cover a persistent economy or provider failures. Each interaction interval had two ticks over 50 ms. Worst ticks were 179.24, 187.50 and 145.22 ms respectively, including setup.

The [closed database comparisons](STORAGE.md#matching-fresh-and-restarted-quantum-controls-december-21-2026) include a separate control that never ran Translation. All paired snapshots matched. A two-byte change to the Quantum display count after the first restart occurred with and without Translation. The reserve and physical output remained 16 and 64 in every snapshot.

On a separate fresh Paper 26.4.1 world, the automatic Cargo procedure at Y=147 delivered 3,216 items across a chunk boundary. The manager recorded 201 attempts, 16 rejected inserts and 44 release cycles. Counts and normalized bytes passed on all four lanes and both restart checks, with six cycles observed on removal and 14 on restoration. The first barrel retained all 768 items through four locale changes on each enabled boot. The 405 measured ticks had p95 3.61 ms, p99 6.07 ms and a maximum of 37.70 ms.

### Persistent economy and longer load control, December 21, 2026

The [persistent economy procedure](ECONOMY.md) verified a QuickShop purchase on the installed boot, sale back after removing Translation and final readback after restoring it. It checked both EssentialsX account files after each shutdown. The additional code runs only in the separate test tools. The preview SHA-256 stayed unchanged.

For the longer run use the full-bundle setup above in a fresh flat world with the same corrected preview, master core and r163 archive. Leave the economy fixtures out of this separate test. Use `-Dsft.rounds=12000` on both boots alongside the disposable, group and fullBundle flags. Keep all other settings unchanged. Run installed first and save the log after shutdown, then remove only Translation, restart and save the control log. Check the stopped server's plugins directory with both logs. The checker verifies every addon checksum, both sets of enable and disable events, matching versions, catalog readiness before login, elapsed time, all ten tick milestones and exact snapshot totals.

```sh
python3 legacy/test/check-bundle.py "$BUNDLE" "$PLUGINS" installed.log \
  --sha256 00e5c0a6f8508f0ed51996c52135197124caa2f400840944486587a58f3ba984 \
  --minecraft 26.4.1 --load-control removed.log --rounds 12000
```

| Translation | Ticks | Seconds | p95 ms | p99 ms | Max ms | Over 50 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Installed | 12,019 | 600.925 | 4.69 | 10.16 | 164.34 | 7 |
| Removed | 12,005 | 600.223 | 4.27 | 8.53 | 84.96 | 3 |

All 45 addons matched the r163 archive and both logs. The installed server prepared 10,923 entries, zero skips, three catalogs and 99 English rules before login. Each boot verified 96,000 snapshots and 5,184,000 displayed stacks. The subsequent 160 individual clicks and ten contested pickups per boot preserved the 1,485 shared items, normalized metadata and personal inventory bytes. Each contested pickup had one winner. The offline fixtures reported unavailable profile services on both boots.

Both measured refresh windows averaged approximately 20 TPS. The installed window had higher tail latency and four more ticks over budget. The largest logged JVM safepoints in the approximate measurement windows were 52.54 ms installed and 37.22 ms removed. Those pauses alone cannot explain the longest ticks. This single ordered comparison does not isolate the cause. Repeat on the release candidates with reversed boot order and profile the long ticks before drawing production conclusions.

### Reversed load order and tick profiling, December 21, 2026

For the repeat, copy the same **stopped** disposable full-bundle server twice, including world, test players, plugin data, library cache and wire catalogs. Preserve loopback binding, offline test whitelist, fixed heap, JVM and plugin settings from the longer run. Build the group harness with `bash legacy/wire/build.sh` against the target Paper server. Start the copy without Translation first, wait for GROUP PASS and a clean shutdown, then start the other copy with only the Translation jar added. Use separate working directories and keep the recordings private. Flight recordings can contain system details and server paths.

Add these JVM options on both boots before `-jar`. The opt-in tick recorder belongs only to TranslationWireTest. It requires an active JFR recording and server thread CPU timing. It emits one event per measured refresh tick, excluding startup, warmup and the later contested clicks.

```sh
-Xms1440M -Xmx1440M -XX:ActiveProcessorCount=3 -XX:+UseG1GC \
-XX:StartFlightRecording=filename=profile.jfr,settings=profile,dumponexit=true,maxsize=512m \
-Dsft.profileTicks=true -Dsft.disposable=true -Dsft.group=true -Dsft.fullBundle=true -Dsft.rounds=12000
```

Run the paired bundle check above against each stopped plugins directory using the same two logs. Then compare the recordings with JDK 25.

```sh
java -Xmx600m legacy/wire/TickProfile.java \
  removed/profile.jfr removed/logs/latest.log \
  installed/profile.jfr installed/logs/latest.log
```

The reader checks the recording state, tick sequence, counts, percentiles, maximum, over-budget count and elapsed time against the server summaries. Paper measures more of a tick than the interval between the two event handlers. CPU time and GC overlap in the slow tick rows cover that shorter interval. The aggregate GC and execution sample counts cover the full refresh window, including time between ticks. An execution sample counts once when any frame belongs to the Translation package. Sampling can miss short calls.

Both runs used the [corrected preview and master core](#corrected-supreme-english-preview-december-21-2026) with Paper 26.4.1 build 81, Temurin 25.0.5.1+2 and all 45 r163 addons. The copies came from the stopped world of the longer run. An earlier setup attempt lacked the server-level Kotlin cache, so InfinityExpansion2 and FastMachines failed to load. That copy was discarded before measurement. Both measured copies included the cached dependencies.

| Translation | Ticks | Seconds | Paper p95 ms | Paper p99 ms | Max ms | Over 50 ms | Thread CPU p99 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Removed | 12,006 | 600.265 | 4.00 | 7.84 | 54.31 | 1 | 5.89 |
| Installed | 12,028 | 601.277 | 4.41 | 10.73 | 117.11 | 10 | 8.12 |

Both copies passed the checksum and lifecycle checks. The installed copy loaded all 10,923 entries and prepared 99 English rules and three catalogs before login. Each copy verified 96,000 snapshots containing 5,184,000 displayed stacks. All 160 individual clicks and ten contested rounds per copy passed the shared item count, normalized metadata, personal inventory and single-winner checks. The JFR reader matched every measured tick and rejected swapped recordings, an incorrect over-budget count, a duplicate log and a missing completion record.

The slowest installed tick was the first measured refresh. It spent 116.97 ms between hooks with 64.33 ms of server thread CPU time. Nine further ticks exceeded 50 ms. No recorded GC pause overlapped any over-budget hook interval on either boot. Sampled server stacks included inventory synchronization and world ticking. None of the 1,481 installed server thread execution samples contained a Translation frame. Of 4,427 execution samples on other threads, 1,444 included Translation. In 1,394 of those the innermost Translation frame was the downstream Netty write at InventoryView.java line 149, which includes packet encoding. The remaining 50 contained a rendering or lookup frame. The control had no Translation frames.

Both windows averaged about 20 TPS. The installed tail was worse in both boot orders. These results leave the performance question open. The clients share the server JVM, JFR adds overhead and the sample counts cannot establish causation. Separate client decoding from server CPU and compare matched packet traffic with presentation enabled and bypassed before making production claims. Repeat against the exact 4.1.86 core, addon archive and final Translation build. Keep recordings and test plugins out of distribution.

### Separate client JVM, December 21, 2026

Use the reversed load procedure above with a second disposable Paper JVM for the eight native protocol clients. This separates client packet decoding, allocation and garbage collection from the measured JVM. Both processes must use loopback, different game ports, the test whitelist, the same Paper build and Legacy core, and identical TranslationWireTest jars. Keep network compression disabled. Use fresh copies of the same stopped server for both measurements, with the same test catalogs on disk. Start without Translation, then repeat with the preview added only on the backend. Keep the full bundle and its dependencies on the backend.

1. On the backend, add `-Dsft.groupRole=server` to the profiling options above. Wait for SPLIT READY.
2. Within 120 seconds start the second Paper instance. Its plugins are Legacy and TranslationWireTest only. Use `-Dsft.disposable=true -Dsft.group=true -Dsft.groupRole=client -Dsft.rounds=12000 -Xms960M -Xmx960M -XX:ActiveProcessorCount=3 -XX:+UseG1GC`. Do not enable profiling on the client. The client fixture hosts protocol codecs and opens eight real game connections to the backend.
3. Both processes use the same loopback control port (default 25697, configurable with `-Dsft.barrierPort`). Each client has its own numbered synchronization channel. The two sides check protocol, test length and client order. They share a run ID, the backend port, Translation state and contested winner flags. Items and clicks travel only over the game connections. The backend checks server inventories, counts and metadata. The client checks the decoded chest contents, locale-specific text and cursors against the predicted counts.
4. Require GROUP PASS and matching SPLIT PASS lines on both sides before shutting down cleanly. Keep the four latest.log files from the two pairs. Run the following from the repository root with paths set to the saved logs and stopped backend plugin directories. Use the same JFR reader as above with the two backend logs.

```sh
for plugins in "$REMOVED_PLUGINS" "$INSTALLED_PLUGINS"; do
  python3 legacy/test/check-bundle.py "$BUNDLE" "$plugins" installed.log \
    --sha256 "$BUNDLE_SHA256" --minecraft 26.4.1 --rounds 12000 \
    --load-control removed.log --load-clients removedclient.log installedclient.log || exit 1
done
```

The paired run used Paper 26.4.1 build 81, Temurin 25.0.5.1+2 and the [master 4.1.85 core, corrected development jar and r163 archive](../test/BUNDLE.md#supreme-english-corrections-december-21-2026). All four JVMs used identical Paper, Legacy and harness binaries. The backend used logical CPUs 0–2, the clients 3–5 on the same host. Both worlds used peaceful flat terrain, seed 813246, view distance 2 and simulation distance 2. The JVMs reported unavailable online services in the offline fixture. SlimeGlue registered its protection module on retry before the clients joined.

| Translation | Ticks | Seconds | Paper p95 ms | Paper p99 ms | Max ms | Over 50 ms | Thread CPU p99 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Removed | 12,003 | 600.128 | 4.89 | 10.07 | 44.96 | 0 | 5.42 |
| Installed | 12,009 | 600.426 | 4.34 | 9.09 | 87.96 | 2 | 5.20 |

Both backend directories matched all 45 addon digests. The installed backend prepared 10,923 entries with zero skips, three catalogs and 99 English overrides including the test fixtures. Each pair verified 96,000 snapshots, 5,184,000 displayed stacks, 160 individual clicks and ten single-winner contested pickups. All 1,485 items returned to their slots, normalized metadata matched and personal inventory bytes stayed unchanged. The log checker rejected missing, swapped and repeated client logs and an unrelated short run.

Both windows averaged about 20 TPS. The installed backend's two over-budget ticks were samples 16 and 35, at 87.96 and 51.12 ms. GC pauses overlapped the hook intervals by 73.41 and 30.46 ms, with 3.97 and 11.36 ms of server thread CPU time. None of the 534 server thread execution samples contained Translation. Of 977 samples on other threads containing Translation, 933 were at the downstream write and 44 included rendering or lookup.

The higher p95 and p99 seen in the shared JVM did not recur in this pair. The two slow ticks remain relevant, and this test cannot attribute GC pressure to any one plugin. These are eight scripted clients with a single shared chest. They do not establish performance at production concurrency, graphical rendering or compatibility with the final 4.1.86 binaries.

Two smaller checks used Legacy, the installed preview and the harness without the addon bundle. The split smoke test passed 40 rounds per player. The original single-JVM group mode passed its default 240 rounds per player with 1,920 snapshots, 103,680 stacks and ten contested pickups.

## Open chest and occupied cursor, December 21, 2026

The [Java replay](../client/README.md) showed that a stale original and a translated copy cannot merge on the client. This connected test checks whether the normal automatic refresh keeps all five stacks consistent while the player's inventory menu and a chest are both in use.

Follow the [single-player instructions](README.md) on a new whitelisted loopback fixture per version. Use the wire en.json and copy fr.json and fr_ca.json into plugins/SlimefunLegacyTranslation/locales/. Add `-Dsft.openViews=true` on all three boots. Keep the same world for removal and restoration. Use a separate fixture for Java capture, storage, Cargo, load, bridge and Bedrock runs. After each clean shutdown save latest.log. For example, run the following for 26.4.1.

```sh
python3 legacy/wire/check-runs.py native 26.4.1 installed.log removed.log restored.log --open-views
```

The fixture redistributes the eight existing Synthetic Diamonds between the chest, two player slots and the offhand. A right-click picks up half the chest stack. With two diamonds still on the cursor, the client selects Canadian French, enters creative, returns to survival and selects English. No test-triggered inventory refresh occurs between these transitions. The client keeps the chest cursor and state ID separate from the player menu. It checks stack components against the cursor, including the offhand, and requires original text before the creative mode packet takes effect. The server independently verifies the counts and normalized serialized bytes in the entire chest and player inventory plus cursor at each checkpoint. Real pickup packets merge the cursor back into the chest and the chest into the player stack. The fixture restores the offhand item to its original slot for the restart checks.

The ordinary wire timing window ends before the open-chest steps. These checks sample packet state at specific points. They do not measure rendering between packets, input latency or sustained server performance.

All nine boots used Temurin 25.0.5.1+2, the master Legacy 4.1.85 baseline (`2652256865f2f71b0ecdb3aabefd01745f6e04a7eaa85a8ac463fc7588074282`), the wire harness and no additional addons. All three builds of the development plugin matched `95d73c7065c18b0e2234a55623150250ee5cd73b5d3d0b27baebc92a1164b866`. Each server used G1, three active processors and a maximum heap of 1,300 MiB. External account and Paper version checks were unavailable.

| Native Paper build | Wire checks installed / removed / restored | Open chest checkpoints | Ordinary wire maximum ms installed / removed / restored |
| --- | --- | --- | --- |
| 26.3 build 273 | 18 / 21 / 21 | 15 / 15 | 17.59 / 23.71 / 10.38 |
| 26.4 build 71 | 18 / 21 / 21 | 15 / 15 | 17.81 / 13.87 / 14.33 |
| 26.4.1 build 81 | 18 / 21 / 21 | 15 / 15 | 23.56 / 43.90 / 10.23 |

All nine final merges and the six saved-plus-new crafting checks passed. No count or normalized byte change was observed outside the expected moves. None of the 774 ordinary interaction ticks exceeded 50 ms. Repeat with the exact release candidates. See the [separate load results](#separate-client-jvm-december-21-2026) for longer windows and outliers.

A separate 26.4.1 negative control kept the runtime identical and changed only a disposable client copy. The client ignored the offhand field of player-menu full updates while the chest was open. It passed the initial checkpoint and stopped on the first French switch with `mixed display components` before any merge. The log checker separately rejected modified 26.4 and 26.4.1 logs with a wrong count, an omitted creative checkpoint or a missing final merge.
