# Slimefun Legacy Translation 1.0.0-dev

The Legacy-only implementation lives in `legacy/`. The root Gradle project and its workflows still belong to the historical addon. Do not install their output for Legacy or merge this branch into the old publishing workflow.

## Build the development plugin

Use JDK 25 and absolute paths to a prepared Paper 26.3 installation and the matching Slimefun Legacy jar.

```bash
export PAPER_LIBS=/path/to/paper/libraries
export PAPER_JAR=/path/to/paper/versions/26.3/paper-26.3.jar
export LEGACY_JAR=/path/to/plugins/Slimefun.jar
bash legacy/build.sh
```

Only install `legacy/build/SlimefunLegacyTranslation-1.0.0-dev.jar` on a test server. Remove the historical SlimefunTranslation plugin before starting. The addon checks the enabled core's main class, Legacy project URL and Legacy Doctor class. Other Slimefun distributions are unsupported. No ProtocolLib, PlaceholderAPI or resource pack is needed.

## English catalog

After startup, use `/sft status` and `/sft REINFORCED_ALLOY_INGOT`. The plugin reads registered templates in batches of at most 16 per tick, checking a soft 0.5 ms budget between items. A single read or initial registry copy can take longer. The task ends after one pass. JSON work runs off the server thread.

The generated `plugins/SlimefunLegacyTranslation/reference.json` contains plain text from registered templates, including addon entries present at scan time. It may contain untranslated source text. Copy only entries needing English corrections to a separate `en.json` in the same directory and restart. For example,

```json
{
  "REINFORCED_ALLOY_INGOT": {
    "name": "Reinforced Alloy Bar"
  }
}
```

Omitted fields retain registered text. Lore is an array of strings. Lookups print up to 40 lore lines in chat. These are template lookups, never live charge, ownership or stored contents.

## Inventory preview on Paper 26.3

This development build targets the native Paper 26.3 server classes. Start on a disposable server. Grant `sft.inventory` to a test player and reconnect in survival after the log reports English inventory overrides ready. The permission defaults to false, including for operators. Remove the permission and reconnect to stop the preview. No changed entries in `en.json` means no handler. This is an English override catalog, not automatic machine translation.

The outbound handler reads the Legacy ID and requires matching material and original custom name. It sends a detached display copy for full contents, slot, cursor and player inventory updates. It skips renamed items. A changed lore length requires a complete match to the registered lore. For same-length translations, each line must match its registered position. Live counters that differ and appended lines stay intact. Avoid overriding variable lines even if their current value happens to match the default. Use plain text, up to 256 characters per field and 64 lore lines. Replacement text uses the root style, so complex formatting may differ.

Only survival is enabled. On a mode change the plugin suspends rendering and refreshes both the open inventory and underlying player slots. No inbound packet translation, database changes or item migration. The server still sees original stacks. Display changes can affect client click predictions and cause resyncs. Live client testing is required before deployment, especially shift clicks, creative transitions, reconnects, Geyser, ViaVersion, other packet plugins and high player counts.

## Repeatable test on an isolated server

Run `bash legacy/build.sh probe`. Install StackProbe.jar only in the disposable fixture. Copy `legacy/test/en.json` to `plugins/SlimefunLegacyTranslation/en.json` there. Boot with Legacy and the probe, then with Translation added, then with Translation removed. Retain the probe data folder. Wait for PASS before each shutdown. Check that the middle boot reports translation=true, two inventory overrides, packet and codec PASS, and the 110000-stack load check. Expect three MERGED lines on each subsequent boot.

The probe compares serialized registered templates within each boot and merges three representative pairs across boots in a temporary inventory. It uses an embedded Netty channel and Paper's full inventory codec. The synthetic load check exercises rendering on a worker thread, without real players or a network. It does not measure production TPS.

### Connected testing

The [separate loopback fixture](legacy/wire/README.md) exercises crafting, dragging, creative transitions and saved stacks across restarts. Keep the test plugin off live servers. Inventory rendering remains opt-in pending AlbionMC compatibility and load tests.
