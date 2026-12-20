# Slimefun Legacy Translation 1.0.0-dev

The Legacy-only implementation lives in `legacy/`. The root Gradle project and its workflows still belong to the historical addon. Do not install their output for Legacy or merge this branch into the old publishing workflow.

## Build the development plugin

Use JDK 25 and absolute paths to a prepared Paper 26.3 installation and the matching Slimefun Legacy jar.

```bash
export PAPER_LIBS=/path/to/paper/libraries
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
    "name": "Reinforced Alloy Ingot"
  }
}
```

Omitted fields retain registered text. Lore is an array of strings. Lookups print up to 40 lore lines in chat. These are template lookups, never live charge, ownership or stored contents. No inventory tooltip translation is enabled. This build has no inventory listeners, packet handlers, item repair, or storage migration.

## Repeatable test on an isolated server

Run `bash legacy/build.sh probe`. Install StackProbe.jar only in the disposable fixture. Boot with Legacy and the probe, then with Translation added, then with Translation removed. Retain the probe data folder. Wait for PASS before each shutdown. Check that the middle boot reports translation=true, catalog completion with no skips, and expected English text. Expect three MERGED lines on each subsequent boot.

The probe compares serialized registered templates within each boot, then compares three representative items across boots and merges each pair in a temporary inventory. It does not test player crafting, creative clicks, third-party storage, or load. Keep packet rendering disabled until those paths have independent regression coverage.
