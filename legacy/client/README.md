# Java client inventory replay

This offline test decodes full inventory packet bodies captured from the disposable SftWireTest player. It runs the matching vanilla Java client classes in a fresh JVM without Paper or Translation on the classpath. The client generates tooltip lines, checks whether a slot accepts a drag, merges items with Slot.safeInsert and encodes and decodes creative slot echoes. The connected [wire suite](../wire/README.md) checks the real server inventory independently.

## Reproduce

1. Use a new loopback world and the single-player wire instructions for one native Paper version. Install only Legacy, the test harness and the preview for the first boot. Use the English wire fixture. Set `-Dsft.disposable=true -Dsft.javaFixtures=true` on **all three** boots. Do not combine with the bridge, group, storage, Cargo or Bedrock tests.
2. Stop cleanly after each WIRE COMPLETE. Keep the same world and harness data directory. Remove only Translation on the second boot and restore it on the third. Set `-Dsft.resume=true` on the second and third boots. Save the three latest.log files. Expect JAVA CAPTURE counts of 10, 4 and 12. Captures are intentionally never overwritten. Use a fresh fixture for the next test.
3. Use Python 3.11 or newer and JDK 25. Supply the original version JSON, client jar and libraries directory from the matching Java installation. The checker verifies the version JSON against a pinned SHA-256 and uses its artifact sizes and digests to check the client and libraries. The libraries directory uses the relative Maven paths from the JSON. Platform-specific native classifiers are unnecessary. Keep the game binaries, logs and raw captures private.
4. Run from the repository root. The optional negative checks replace individual frames in temporary copies and require specific rejections. Require a successful exit, including those checks.

```sh
python3 legacy/client/check.py 26.4.1 "$VERSION_JSON" "$CLIENT_JAR" "$LIBRARIES" \
  "$TEST_SERVER/plugins/TranslationWireTest" installed.log removed.log restored.log --negative
```

Each replay examines 26 full inventories with 76 Synthetic Diamond stacks including occupied cursors. The original name and all three lore lines must return for creative mode and after plugin removal. Survival with the fixture enabled must display the English override. The item type, Legacy ID, counts and other components must match the control. The saved stack of eight must accept four newly crafted items after removal and again after restoration. On enabled boots, creative checks use the latest full inventory before each game-mode event. The harness requests separate snapshots for the merge, cursor, saved inventory and new crafting output.

The deliberate mixed-view control places an original and a translated copy together. **mixedStackable=false** means vanilla sees different components and declines to combine them. The replay checks that neither stack changes in that case. Real refreshes must keep slots and cursor consistent. A translated item reaching a creative echo, a stale cursor or a failed same-view merge must block release. No incoming stack is rewritten.

This test uses the client's vanilla component defaults and the fixture's diamond and dirt only. It cannot verify graphics, custom resource packs, every packet between snapshots, real input timing, third-party client mods or Bedrock transport. No client code or test tool belongs in the plugin jar.

## December 21, 2026 results

These tests used Temurin 25.0.5.1+2, the [master core reporting 4.1.85 and corrected preview](../test/BUNDLE.md#supreme-english-corrections-december-21-2026), and the single test player with no other addons. The preview built identically against all three Paper versions, SHA-256 `95d73c7065c18b0e2234a55623150250ee5cd73b5d3d0b27baebc92a1164b866`. Each version used a separate new flat world, G1, three active processors and a maximum heap of 1,300 MiB. The offline fixtures could not reach account services or the Paper version check.

| Java client | Paper build | Protocol | Connected checks installed / removed / restored | Tooltip checks | Creative echoes | Maximum ms installed / removed / restored |
| --- | ---: | ---: | --- | ---: | ---: | --- |
| 26.3 | 273 | 777 | 17 / 20 / 20 | 76 | 8 | 17.93 / 7.91 / 9.96 |
| 26.4 | 71 | 778 | 17 / 20 / 20 | 76 | 8 | 70.91 / 32.53 / 19.95 |
| 26.4.1 | 81 | 779 | 17 / 20 / 20 | 76 | 8 | 76.45 / 24.55 / 25.26 |

All 78 inventories passed. Every same-view merge, including the saved and freshly crafted items, produced the expected count. No unexpected non-text component difference appeared. Each client rejected the deliberate mixed-view merge. On 26.4.1 the checker also rejected a translated frame substituted for the first creative refresh, an unprojected recipe substituted after restoration, and an empty-cursor frame substituted while holding an item.

One tick exceeded 50 ms on each of the initial 26.4 and 26.4.1 boots. No other measured interaction tick exceeded 50 ms. These short windows include extra refreshes for capture. See the [separate load measurements](../wire/QUALIFICATION.md#separate-client-jvm-december-21-2026) for sustained traffic. Repeat with the actual release binaries before approval.
