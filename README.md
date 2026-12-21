# Slimefun Legacy Translation 1.0.0

The Legacy-only implementation lives in `legacy/`. The root Gradle project and its workflows still belong to the historical addon. Do not install their output for Legacy or merge this branch into the old publishing workflow.

## Build the release candidate

Use JDK 25 and absolute paths to a prepared Paper 26.3 installation and the matching Slimefun Legacy jar.

```bash
export PAPER_LIBS=/path/to/paper/libraries
export PAPER_JAR=/path/to/paper/versions/26.3/paper-26.3.jar
export LEGACY_JAR=/path/to/plugins/Slimefun.jar
bash legacy/build.sh
```

Until the candidate passes the exact 4.1.86 release checks, install `legacy/build/SlimefunLegacyTranslation-1.0.0.jar` only on an isolated test server. Remove the historical SlimefunTranslation plugin before starting. The addon checks the enabled core's main class, Legacy project URL and Legacy Doctor class. Other Slimefun distributions are unsupported. No ProtocolLib, PlaceholderAPI or resource pack is needed.

## English catalog

After startup, use `/sft status` and `/sft REINFORCED_ALLOY_INGOT`. The plugin reads registered templates in batches of at most 16 per tick, checking a soft 0.5 ms budget between items. A single read or initial registry copy can take longer. The task ends after one pass. JSON work runs off the server thread.

The generated `plugins/SlimefunLegacyTranslation/reference.json` contains plain text from registered templates, including addon entries present at scan time. When the template lacks a custom name, the reference uses the native item name, such as Stone for JEG_VANILLA_STONE. It may contain untranslated source text. Copy only entries needing English corrections to a separate `en.json` in the same directory and restart. For example,

```json
{
  "REINFORCED_ALLOY_INGOT": {
    "name": "Reinforced Alloy Bar"
  }
}
```

Omitted fields inherit built-in English corrections, then registered text. The plugin writes the effective English catalog to english.generated.json for auditing. Edit only en.json or the locale files. Built-in corrections cover chemical grenades, builder names, energy capacity, an empty Supreme Epic Shovel name and specific Supreme core, machine card and collector text. Supreme corrections match the exact item ID and source text. Five blank MagicExpansion UI placeholders stay blank. Lore is an array of strings. Lookups print up to 40 lore lines in chat. These are template lookups, never live charge, ownership or stored contents.

## Player languages

English is the default. Put additional UTF-8 overrides in `plugins/SlimefunLegacyTranslation/locales/` using the same format as en.json. For example, a player using Canadian French receives fields from fr_ca.json, then fr.json, then the English catalog, then the registered template. The entire lore array is one field. The console uses English. Changes to files require a restart. Players can change client language while connected. Test fixtures in legacy/wire are deliberately artificial and should stay off production servers.

Use lowercase filenames with two or three letters and an optional underscore plus two-letter region. The plugin reads up to 16 matching files in alphabetical order, each at most 8 MiB. Keep the primary en.json in the parent folder. Missing languages and invalid JSON fall back to the parent catalog. Check startup logs for warnings and use /sft status to list loaded languages.

## Inventory preview on native Paper 26.3, 26.4 and 26.4.1

Only these three server versions start the experimental renderer. See [native, payment and load tests](legacy/wire/QUALIFICATION.md) for the builds checked and remaining limits. Start on a disposable server. Grant `sft.inventory` to a test player and reconnect in survival after the log reports English inventory overrides ready. The permission defaults to false, including for operators. Remove the permission and reconnect to stop the preview. If every catalog matches the registered templates, no handler is installed. The plugin uses supplied translations and does not generate machine translations.

The outbound handler requires a matching Legacy ID, material and original custom name. A tagged template without a custom name can also be translated when its native item name still matches and no custom name has been added. A lore-only override keeps the native name. Untagged vanilla recipes remain available through /sft, but their inventory stacks keep Minecraft’s own text. Matching by material alone would also affect ordinary items. See the [full registry tests](legacy/test/BUNDLE.md). It sends a detached display copy for full contents, slot, cursor and player inventory updates. It skips renamed items. A changed lore length requires a complete match to the registered lore. For same-length translations, each line must match its registered position. Live counters that differ and appended lines stay intact. Avoid overriding variable lines even if their current value happens to match the default. Use plain text, up to 256 characters per field and 64 lore lines. Replacement text uses the root style, so complex formatting may differ.

Only survival is enabled. On a mode change the plugin suspends rendering and refreshes both the open inventory and underlying player slots. No inbound packet translation, database changes or item migration. The server still sees original stacks. Display changes can affect client click predictions and cause resyncs. Live client testing is required before deployment, especially shift clicks, creative transitions, reconnects, Geyser, ViaVersion, other packet plugins and high player counts.

## Repeatable test on an isolated server

Run `bash legacy/build.sh probe`. Install StackProbe.jar only in the disposable fixture. Copy `legacy/test/en.json` to `plugins/SlimefunLegacyTranslation/en.json` there. Boot with Legacy and the probe, then with Translation added, then with Translation removed. Retain the probe data folder. Wait for PASS before each shutdown. Check that the middle boot reports translation=true, two inventory overrides, packet and codec PASS, and the 110000-stack load check. Expect three MERGED lines on each subsequent boot.

The probe compares serialized registered templates within each boot and merges three representative pairs across boots in a temporary inventory. It uses an embedded Netty channel and Paper's full inventory codec. The synthetic load check exercises rendering on a worker thread, without real players or a network. It does not measure production TPS.

### Connected testing

The [separate loopback fixture](legacy/wire/README.md) exercises crafting, dragging, creative transitions and saved stacks across restarts. Keep the test plugin off live servers. Inventory rendering remains opt-in pending AlbionMC compatibility and load tests.

The [Geyser tests](legacy/bedrock/README.md) check Bedrock item conversion and stacking across creative transitions. The connected request test also sends translated pickup, merge and split actions to Paper during language changes. A real Bedrock client still needs to verify interaction and rendering.

## Checking English coverage

Use a fresh test instance. Confirm all intended addons loaded, wait for the catalog completion log, verify zero skipped entries and use the Current registry size logged after catalog generation. The earlier Legacy startup total may exclude late registrations. For a server reporting 914 items, run

```bash
python3 legacy/check-english.py /path/to/plugins/SlimefunLegacyTranslation 914
```

This flags count differences, stale override IDs, known Supreme translation gaps and likely remaining Chinese, Japanese or Korean text. Review flagged fields manually. A clean scan cannot establish translation quality or detect every language. Inspect the actual inventory view separately.
