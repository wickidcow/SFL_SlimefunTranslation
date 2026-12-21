# Newer Java protocols through ViaVersion

This is a destructive test for two disposable, loopback-only Paper installations. Never run the test jars against a shared or public server. TranslationWireTest resets the fixture inventory, grants its preview permission, registers temporary recipes and changes game modes. Neither the test plugin nor ViaVersion is a dependency of the Translation jar.

## What the two JVMs do

The 26.3 server runs Legacy, Translation when enabled, ViaVersion and the test plugin. The newer JVM hosts the matching Paper codecs and registry. Its test client opens an ordinary Minecraft TCP connection to the 26.3 server. Only that client sends gameplay packets and checks what appears on the wire. Only the 26.3 server changes the fixture and verifies server inventories, counts, cursors and normalized item bytes. Both execute the same single-player script.

The separate loopback connection carries connection settings, a run ID and numbered synchronization steps. It carries no gameplay packets, item data or executable commands. The server checks the connected test player's reported protocol independently through ViaVersion. The checker pairs the two logs by run ID, protocol, activation state and resume mode. A server-only log cannot qualify a bridged run.

## Reproduction

1. Follow the [wire setup](README.md) for both installations with two different local game ports, offline whitelist restricted to SftWireTest, compression disabled and no other players. Keep both directories separate. Use the same Legacy build in both. Build the wire jar once per Paper version with that installation's PAPER_JAR and PAPER_LIBS. Copy each jar into its own plugins directory before building the next.
2. Install ViaVersion and the Translation preview only on the 26.3 backend. Copy legacy/wire/en.json to the backend's Translation directory. Keep the client-codec JVM free of Translation and ViaVersion.
3. Start the backend with `-Dsft.disposable=true -Dsft.bridge=server`. When BRIDGE READY appears, start the newer JVM within 100 seconds with `-Dsft.disposable=true -Dsft.bridge=client`. The default synchronization port is 25697. If needed, set the same free `-Dsft.barrierPort` on both. Do not combine this mode with the group, Cargo or storage tests.
4. Require BRIDGE VERIFIED, WIRE COMPLETE and BRIDGE CLIENT PASS, then stop both JVMs cleanly. Keep both logs. Remove only Translation from the backend. Add `-Dsft.resume=true` on **both** JVMs. Restart in the same order with the same backend player data. Restore Translation and repeat with resume still enabled.
5. Run the log checker using the correct newer version and the three server logs followed by their respective client logs. Repeat the sequence with the other client protocol. Only the initial non-resume boot resets the fixture without first checking persisted items.

```sh
python3 legacy/wire/check-runs.py native 26.3 server-start.log server-off.log server-on.log \
  --via 26.4.1 --clients client-start.log client-off.log client-on.log
```

Review warnings separately. A successful protocol exercise does not test rendered pixels, a modded client, Bedrock/Geyser, other proxies or other packet plugins. Keep the production candidate gated until the release combination has been verified.

## Verified pair, December 21, 2026

Paper 26.3 build 273, Legacy PR 799 reporting 4.1.85, Java 25 and [ViaVersion 5.13.2](https://github.com/ViaVersion/ViaVersion/releases/tag/5.13.2). The downloaded ViaVersion jar matched the SHA-256 value on its GitHub release. Each process used two active processors and an 860 MiB maximum heap. The client JVMs used Paper 26.4 build 71 and 26.4.1 build 81.

| Input | SHA-256 |
| --- | --- |
| Translation preview | `696468f67d599f649b3a5cfd7e63af7be333a9fcf07f9a8532c08ed33abdd5a1` |
| Legacy core | `472864b85732655a28b624247afdf0da041c57340a6d3cf843ba80a39442585b` |
| ViaVersion | `89272f936bc2248a0329a35962f1d8ef56ce0fb4f1bab203ecb6145502f4dc00` |

| Client | Verified protocol to backend | Installed | Removed | Restored | Worst measured backend tick |
| --- | --- | ---: | ---: | ---: | ---: |
| 26.4 | 778 to 777 | 17 passed | 20 passed | 20 passed | 19.98 ms |
| 26.4.1 | 779 to 777 | 17 passed | 20 passed | 20 passed | 16.45 ms |

Each sequence passed the blocked recipe, crafting, shift-click stacking, both drag buttons, merging, three creative echoes, a transition with an occupied cursor and survival restoration. Both restart boots merged saved stacks with newly crafted items. The original item bytes matched after normalizing counts. The client verified translated names and lore in survival and original text before creative input. ViaVersion's update service and Paper version checks were unavailable in this isolated setup.

The six interaction intervals covered 87 sampled ticks each. None exceeded 50 ms. They exclude startup and cannot predict production performance. The verifier also rejected 20 invalid log combinations including swapped sessions, missing checks, protocol mismatches and incomplete shutdown.

A native regression on Paper 26.4 build 71 with the same preview also passed 17, 20 and 20 checks using the updated test harness without a bridge role or ViaVersion. The worst measured interaction tick was 16.66 ms.

## Corrected Supreme English preview, December 21, 2026

The [updated preview and master core](QUALIFICATION.md#corrected-supreme-english-preview-december-21-2026) passed the same procedure using ViaVersion 5.13.2, G1, two active processors per JVM and 860 MiB maximum heap per JVM. The server ran Paper 26.3 build 273 and the two newer JVMs ran Paper 26.4 build 71 and 26.4.1 build 81. The protocol checks and log pairings passed on all six boots.

| Client | Protocol to backend | Installed | Removed | Restored | Worst tick in boot order, ms |
| --- | --- | ---: | ---: | ---: | --- |
| 26.4 | 778 to 777 | 17 | 20 | 20 | 47.53 / 32.75 / 47.78 |
| 26.4.1 | 779 to 777 | 17 | 20 | 20 | 56.02 / 25.97 / 13.91 |

One measured tick on the first 26.4.1 boot exceeded 50 ms. These timings cover the short inventory interaction window only. Neither a graphical client nor the eventual 4.1.86 pair was tested.
