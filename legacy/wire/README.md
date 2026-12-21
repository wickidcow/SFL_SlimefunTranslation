# Connected inventory test for Paper 26.3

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
