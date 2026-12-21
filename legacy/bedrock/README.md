# Geyser inventory replay

Use two separate disposable Paper 26.3 servers bound to 127.0.0.1. Never install the probes on a shared server. The replay runs in temporary working directories with no Geyser listener, extensions, account or player login. It uses a mock session with real Geyser registries, component and bundle caches, item translation and stack comparisons. The fixtures and dependencies stay outside the Translation jar.

## Capture

1. Build with JDK 25 as in the [project instructions](../../README.md). On the first server, install Legacy, Translation and StackProbe with legacy/test/en.json. Use offline mode, an empty whitelist with enforcement enabled and no connected players. Start with `-Dsft.disposable=true -Dsft.bedrockFixtures=true`. Require the template, packet and load PASS lines. Stop and retain plugins/StackProbe/bedrock. These synthetic packets come from the actual outbound handler and Paper codecs.
2. On the second server, follow the [connected test](../wire/README.md) using legacy/wire/en.json and only the whitelisted SftWireTest player. Add `-Dsft.bedrockFixtures=true` to the native protocol 777 test. Keep the existing disposable and resume flags as instructed there. Require WIRE COMPLETE. After each enabled shutdown, move plugins/TranslationWireTest/bedrock to a distinct location before restarting. Keep the world, database and player data. The exporter refuses to reuse a capture directory.
3. Validate all three server logs with `python3 legacy/wire/check-runs.py native 26.3 installed.log removed.log restored.log`. The capture saves the latest complete inventory received before each creative event and after returning to survival. It strips the packet ID and preserves the received payload. The fourth round trip has an occupied cursor. The test never forces an extra refresh for the capture.
4. In a separate dependency directory, put [Geyser Standalone 2.12.2 build 1348](https://download.geysermc.org/v2/projects/geyser/versions/2.12.2/builds/1348/downloads/standalone) as Geyser-Standalone.jar and [SlimefunLegacyRP_Geyser.zip](https://github.com/wickidcow/Slimefun-Legacy/releases/download/v4.1.85/SlimefunLegacyRP_Geyser.zip). Include the Maven Central jars for org.mockito mockito-core 5.18.0, org.objenesis objenesis 3.3, net.bytebuddy byte-buddy and byte-buddy-agent 1.17.5. The script checks all six digests before compiling or running anything.
5. Run once per enabled capture with Bash, JDK 25, unzip and sha256sum.

```bash
bash legacy/bedrock/check.sh /path/to/StackProbe/bedrock /path/to/deps /path/to/wire-frames
```

Require five PASS lines with vanilla mappings, five with Legacy mappings and rejection of the deliberately stale creative frame. The check decodes Java slots, converts them to Bedrock items, writes Bedrock inventory slots and reads them with the corresponding Cloudburst client codec. Full Java inventories and cursors go through the Geyser item and stacking checks. Each connected refresh must have exactly eight diamonds with matching presentation across occupied slots and cursor. The synthetic slot checks also cover renaming, dynamic charge and ownership, non-display components, network IDs, counts and exact mapped identifiers.

## December 21, 2026

Paper 26.3 build 273, published Legacy 4.1.85 (SHA-256 `a82b1f0b55173f4321d7e76df17a2bcfe952c7a20c8a9579c97ea83113f14fc0`), preview `696468f67d599f649b3a5cfd7e63af7be333a9fcf07f9a8532c08ed33abdd5a1`. Both test plugins also compiled against Paper 26.4.1 build 81. The preview built identically.

- StackProbe checked 627 templates on every boot. Reinforced alloy, compressed carbon and steel merged on removal and restoration. The two enabled boots processed 110,000 synthetic display stacks in 143 and 120 ms. Across restarts the dynamic rune wire bytes differed only in the order of the same 18 hidden tooltip component IDs. The test never writes rendered items to storage.
- All 57 connected checks passed over the three boots. Both enabled captures passed replay on protocols 2168, 2169, 2193, 2225 and 2259 with default mappings and with the 22 item mapping files from the Legacy pack. Geyser registered 2,734 custom items. This checks the ingot, rune and synthetic diamond mappings. The skull mapping file needs remote texture downloads and was excluded. Paper version checks and Minecraft service discovery were unavailable in the isolated server environment.
- Geyser reported `mixedViewStackable=false` on every protocol. An original item and a translated copy have different presentation components and Geyser hashes. Matching views stacked. All 16 connected refreshes were consistent, and substituting the creative inventory for the synthetic survival refresh failed as expected. Keep the full refreshes on mode and locale changes. A stale client view could prevent a predicted merge even with intact server items.

These checks do not exercise live Bedrock requests, resource pack rendering, a graphical Java client or the final 4.1.86 bundle. Keep the preview out of distribution. A live Bedrock check still needs to cover cursor and open-container transitions, language switches, clicks, reconnection and server-side readback.

## Tick timing

These are short cold-start interaction windows, with three active processors and a 1,300 MiB maximum Java heap. The replay itself runs in a separate process after capture. The initial sequence used Serial GC. To investigate the long restored tick, two more resume pairs kept the same player data and added `-Xlog:gc,safepoint:file=pauses.log:time,uptime`. The last pair changed only the collector to G1.

| Run | Translation | Ticks | p95 ms | Maximum ms | Over 50 ms |
| --- | --- | ---: | ---: | ---: | ---: |
| Serial | Installed | 85 | 6.12 | 18.31 | 0 |
| Serial | Removed | 86 | 9.20 | 63.76 | 2 |
| Serial | Restored | 88 | 13.98 | 628.29 | 1 |
| Serial with logging | Removed | 87 | 7.18 | 66.16 | 1 |
| Serial with logging | Restored | 87 | 5.18 | 612.71 | 1 |
| G1 with logging | Removed | 87 | 8.29 | 23.93 | 0 |
| G1 with logging | Restored | 86 | 7.08 | 8.40 | 0 |

During the logged Serial GC restoration, a full collection at the JVM metadata threshold paused execution for 599.28 ms. With Translation removed, a 553.43 ms full collection occurred after the measurement window. There was no pause log for the original 628.29 ms tick, so its cause remains unconfirmed. Both additional pairs passed the resume checks, and their restored frames matched the first restored capture byte for byte. The G1 pair had no ticks over 50 ms in these windows. Repeat sustained load testing on the exact final binaries before release.

## Connected stack requests, December 21, 2026

The request test exercises the Geyser item stack request translator against an actual loopback Paper connection. A separate JVM uses the same pinned dependencies and Legacy item mappings as the replay. It supplies a simulated survival session and generates Bedrock requests using the client codecs. It does not run a Bedrock network listener or authenticate an account.

1. Follow the [single-player setup](../wire/README.md) for Paper 26.3 protocol 777. Use a new disposable server. Install legacy/wire/en.json and put fr.json and fr_ca.json from that directory into plugins/SlimefunLegacyTranslation/locales. Whitelist only SftWireTest. Leave the other probe plugins out.
2. Before each boot, start the following in another terminal. Use the directory containing the Paper server and its plugins folder. The helper checks the pinned dependencies and waits up to two minutes for the first inventory.
3. Start Paper with `-Dsft.disposable=true -Dsft.geyserRequests=true`. Follow the installed, removed, restored sequence, adding `-Dsft.resume=true` for both restarts. Require 25 REQUEST PASS lines from the helper and GEYSER COMPLETE and WIRE COMPLETE from the server. Stop cleanly and save each log. Move plugins/TranslationWireTest/requests aside after each run. Keep the same player data. The capture is for local testing only.
4. Check the stopped-server logs with the second command. The ordinary replay remains a separate check.

```bash
bash legacy/bedrock/check.sh --requests /path/to/deps /path/to/disposable-server
python3 legacy/wire/check-runs.py native 26.3 installed.log removed.log restored.log --requests
```

The wire client passes a complete inventory body and the latest observed state ID to the helper. A subsequent slot correction can advance that ID. The helper loads the fixture stacks and cursor into a Geyser player inventory, checks the mapped diamond and matching components, and translates each request. It checks the encoded response, including request ID, cursor and slot counts and network IDs. The connected test client accepts only the planned Java pickup for the current state, slot and button. Paper then processes that click. The server probe checks authoritative counts and normalized item bytes. The client separately requests a readback. These file exchanges happen on test workers outside the tick timing interval.

Each protocol picks up one diamond, merges it into six, picks up seven, splits off one and returns six. A separate diamond stays in slot 13. With Translation installed, changing to Canadian French with one on the cursor and returning to English with seven requires the plugin to refresh both the cursor and the occupied slots before the next request. The disabled control checks original text.

On Paper 26.3 build 273 and the published Legacy 4.1.85 core above, all 75 requests passed across three boots and five protocols, alongside the 57 ordinary native checks. All 20 enabled locale transitions with an occupied cursor passed. The log verifier rejected missing, duplicated, reordered and wrong-protocol requests, an incomplete total and the wrong activation state. The first development attempt used the state ID from the full inventory alone and stopped before sending its first click. The final test uses the latest observed ID and retains strict equality checks.

This covers scripted requests with full readbacks. Actual Bedrock transport, a physical client's predictions between refreshes, open storage menus and graphical rendering still need verification.

The [corrected English preview](../test/BUNDLE.md#supreme-english-corrections-december-21-2026) also passed all 57 native checks and 75 requests on a fresh Paper 26.3 build 273 world with the master 4.1.85 core. All six negative log checks failed as expected. A previous restoration attempt timed out while overlapping other server startups. That entire sequence was excluded. The clean repetition used only the Paper server and its helper JVM. The native checks had worst ticks of 24.61, 61.25 and 48.61 ms in boot order. The request phase followed those measurements.
