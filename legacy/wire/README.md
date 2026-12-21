# Connected inventory tests for Slimefun Legacy

The optional [Java client replay](../client/README.md) uses the installed, removed and restored native runs to check tooltips, cursor and slot agreement, drag eligibility, saved-stack merges and creative echoes with the matching vanilla client libraries. It requires a fresh disposable fixture and `-Dsft.javaFixtures=true` on each boot.

See [ViaVersion tests](BRIDGE.md) for newer client protocols on the 26.3 server. The ordinary single-JVM mode uses the server's native protocol. Use the same Paper version for compiling and running each wire jar.

Use a disposable instance only. Never install TranslationWireTest on a shared server. It registers two temporary recipes, grants a fixture user preview access, changes game modes and resets the fixture inventory. It is built separately and excluded from the Translation jar.

1. Use the paths from the project README, JDK 25, Paper 26.3 build 273 and Slimefun Legacy. Run `bash legacy/build.sh` and `bash legacy/wire/build.sh`.
2. Use a private loopback server with server-ip=127.0.0.1, online-mode=false, white-list=true, a fixed local port and network-compression-threshold=-1. Whitelist only SftWireTest (offline UUID 034c5831-a238-36ae-8fb7-0043a26ad8f9). Use a new test world and no other players.
3. Install TranslationWireTest.jar and SlimefunLegacyTranslation-1.0.0-dev.jar from legacy/build alongside Legacy. Copy legacy/wire/en.json to plugins/SlimefunLegacyTranslation/en.json. Add the JVM flag `-Dsft.disposable=true` for this test only.
4. Wait for WIRE COMPLETE translation=true and disconnect, then stop cleanly. Preserve the world and player data. Remove only the translation jar, add `-Dsft.resume=true` and restart. Expect WIRE COMPLETE translation=false. Repeat with the translation jar restored and both flags. Require the saved-stack and fresh-craft merge checks on both resume runs. Treat exceptions or missing markers as failures.

The Java client runs on a worker thread over TCP using Paper's protocol codecs. It predicts changed slots and cursor hashes, sends inventory input packets, and checks actual server stacks independently on the server thread. The test uses a disposable dirt-to-Synthetic-Diamond recipe and a granite-to-Reinforced-Alloy-Ingot recipe rejected by Legacy. These test the normal inventory crafting path, not a multiblock. The server issues game mode changes and the client checks the order of original and translated content. Tick durations cover the main interaction sequence on a single client. They are not a production benchmark.

## Observed results

Paper 26.3 build 273, Legacy 4.1.83, JDK 25, three active processors, 1300 MB maximum heap. One loopback client. The Translation code under test was commit 562bced49df34912ad3fe0e7cb26a7d3057af57e.

| Resume run | Saved plus newly crafted | Ticks sampled | p95 tick | Longest tick | Over 50 ms |
| --- | --- | ---: | ---: | ---: | ---: |
| Translation removed | 8 + 4 = 12 | 86 | 11.45 ms | 15.55 ms | 0 |
| Translation restored | 8 + 4 = 12 | 86 | 7.12 ms | 15.26 ms | 0 |

Both runs passed normal and blocked crafting, shift crafting into an existing stack, shift transfer, even and one-per-slot dragging, merging, three creative round trips with a slot echo and one transition while holding an item. The test normalizes count on a clone and compares both similarity and serialized bytes. The short tick samples do not establish a performance difference. No real game UI, Geyser, ViaVersion, addon storage or multiplayer load was involved. External login discovery and Paper version checks could not reach the internet in the offline fixture.

The [storage test and results](STORAGE.md) cover a bound backpack, Cargo, placed Quantum Storage and QuickShop stock across restarts.

## Automatic Cargo and live language changes

Use a fresh disposable flat world with empty space at Y=145 and the loopback setup above. Set `-Dsft.cargo=true` alongside the disposable flag. The fixture creates four channels across a chunk boundary and waits for real Cargo ticks. Require CARGO PASS and 3,216 delivered. Stop cleanly. Keep the same world and database, add `-Dsft.cargoReadback=true` and restart without Translation. Repeat with Translation. For language coverage, copy fr.json and fr_ca.json from this directory into plugins/SlimefunLegacyTranslation/locales/ and add `-Dsft.locales=true` on the enabled run. Require all four LOCALE PASS messages as well as the final CARGO PASS. These tests write to the disposable world.

Paper 26.3 build 273, Legacy 4.1.85, Networks 1.0.72 and QuickShop-Hikari 6.3.0.5. The English-only build delivered 96 stacks with 3,216 synthetic diamonds after full destinations, 16 cancelled inserts, one-stack smart fill and bulk transfer. The release phase took 41 manager cycles. Across 410 measured ticks p95 was 5.36 ms and the maximum was 30.06 ms. One connected client saw the destination inventory. The test checked totals by lane and compared serialized items with counts normalized. Readback passed without Translation. One restored run was killed by the environment. Retrying with 960 MiB heap and Serial GC passed.

The multilingual build then read the same world. The client changed language with the first barrel open. All 768 items displayed the expected name and lore for fr_ca, fr_fr, de_de and en_us, including inherited fields and English fallback. After the changes the server still held all 3,216 items with matching metadata. This checks packet contents for one client, without measuring a busy server or visual rendering.

## Connected regression on Legacy 4.1.85

The multilingual jar ran the crafting, shift, drag and mode-change sequence in the disposable Cargo world with Networks 1.0.72 and QuickShop-Hikari 6.3.0.5 present. Initial run, removal and restoration all passed. Both restarts merged eight saved diamonds with four fresh ones. No sampled interaction tick exceeded 50 ms. The initial 83 ticks had a 9.06 ms p95, the 86 removed ticks had a 21.40 ms p95 and the 82 restored ticks had a 7.16 ms p95. These samples exclude startup and do not establish a performance benefit.

## Eight clients sharing one chest

Use the same loopback setup on a separate disposable world. Keep all non-test players out. Add the offline users SftLoad0 through SftLoad7 to the whitelist, keep at least eight slots free and copy en.json from this directory into the Translation data directory and fr.json and fr_ca.json into its locales subdirectory. Use the normal wire build with `-Dsft.disposable=true -Dsft.group=true` and no other test flags. Run with and without the separate Translation jar, restarting between runs. The client connections start 480 ticks after enable. Let each run finish with GROUP PASS, check for failures and stop cleanly. Discard the fixture after a failed interaction.

The test opens the same 54-slot chest of 1,485 synthetic diamonds for all eight players. SftLoad0 has no preview permission. Three players get English overrides and four request Canadian French. Without Translation every player must see original text. First-join guides are preserved. The test compares serialized player inventories, each chest slot and the amounts and normalized serialized bytes on cursors. It requires a full packet on each requested refresh.

After 20 warm-up snapshots, each client requests 240 snapshots and checks all 54 names, lore and counts. The timed interval includes the local client decoding and scheduler load. Clients then make ten simultaneous pickup and return cycles on distinct slots. Finally all eight clients predict pickup of the same 54-item stack. Exactly one server cursor must hold it, and a full refresh must reconcile all eight client cursors before the winner returns the stack. This repeats ten times. Click checks and server-side byte comparisons are outside the measured refresh interval.

### Results on the pinned preview

Paper 26.3 build 273, published Legacy 4.1.85, Networks 1.0.72, three active processors and Java 25. Both runs used the same isolated flat world and fixed 960 MiB heap with G1. The development jar was built from 7594e06e3717 and matched the release staging checksum in STORAGE.md.

| Translation | Snapshots | Display stacks checked | Measured ticks | p95 ms | Max ms | Over 50 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Installed | 1,920 | 103,680 | 242 | 11.02 | 58.57 | 1 |
| Removed | 1,920 | 103,680 | 242 | 12.91 | 65.99 | 2 |

Both runs passed 160 individual slot clicks and ten contested pickups followed by returns. Each contested round had one winning cursor. After each return all 1,485 items were present with matching metadata. All eight personal inventories matched their starting bytes. The permission and language checks passed. The initial harness assumed empty inventories, which failed before measurement. The final version records and compares starting inventories instead.

Earlier refresh and individual-slot tests with Serial GC also passed. One tick exceeded 50 ms in each of those runs, with maxima of 73.48 ms installed and 111.98 ms removed. The results do not isolate GC, prove an improvement or establish sustained production TPS. There was no external latency, real game UI, protocol bridge or economy settlement. Keep this test plugin out of release assets.

The separate StackProbe on this server passed the codec and 914 template checks with three loaded language catalogs. It checked 110,000 outbound display copies in 157 ms on a worker thread. This microbenchmark excludes network encoding and is separate from the connected measurements above.

After separating connection state from the test plugin, the original one-client resume suite passed all 20 checks. Its 83 sampled ticks had a maximum of 9.11 ms. The Cargo readback again preserved 3,216 units and all four locale checks passed with 768 items visible.
