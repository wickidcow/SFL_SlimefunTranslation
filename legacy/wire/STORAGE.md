# Storage round trips on Paper 26.3

These tests are destructive to the fixture. Use only a fresh disposable world and empty databases. The test grants research to SftWireTest, replaces its held item, creates a backpack and blocks, and registers a QuickShop listing. Never install TranslationWireTest or use these flags on a public server.

Use the [connected test setup](README.md) with Legacy 4.1.85, Networks 1.0.72 and QuickShop-Hikari 6.3.0.5 with its runtime libraries. Set NETWORKS_JAR and QUICKSHOP_JAR to absolute paths in addition to PAPER_JAR, PAPER_LIBS and LEGACY_JAR. Build with `bash legacy/wire/build.sh storage`. Use legacy/wire/en.json for the isolated translation configuration.

1. Start with Translation, `-Dsft.disposable=true -Dsft.storage=true -Dsft.storageX=8` and no resume flag. The column at x=8, y=104, z=3 through 9 must be unused. Use a new disposable fixture if a write run fails.
2. Require four STORAGE VERIFIED markers, STORAGE COMPLETE translation=true, and client disconnect. Stop cleanly. Preserve the entire server data directory.
3. Remove only the Translation jar. Add `-Dsft.readback=true` and boot again. Require all four restart=true markers and STORAGE COMPLETE translation=false. Stop cleanly.
4. Restore Translation and keep readback enabled. Require all four restart=true markers and STORAGE COMPLETE translation=true. Any exception in the tested paths or missing marker fails the run.

## Scope

- The wire client picks up and returns synthetic diamonds in the open inventory. The probe checks display name and lore on the wire and compares normalized serialized bytes, similarity and amounts on the server.
- Backpacks use the Legacy profile database, a bound Small Backpack, the backpack listener, and an identity check on the opened inventory.
- Cargo uses an input node, its filter and a barrel. The fixture invokes Legacy's withdrawal and insertion methods directly, waits for the filter to load and checks 8 → 5 → 8. It does not simulate a continuously ticking routed factory.
- Networks uses a placed Quantum Storage block with 80 units. Count the cache and output slot together. Check a fresh-stack merge, withdraw three units, run the client test on those units in a temporary inventory, then return them using Networks input and validate the remainder. This is not a test of every button in the Quantum Storage GUI.
- QuickShop registers a shop backed by a barrel and looks up the listing again on restart. It checks the configured matcher, listing, stock, inventory transactions both ways and direct restocking. There is no Vault payment settlement in this fixture.

## Recorded builds and controls

Paper 26.3 build 273, JDK 25, three active processors, 1300 MB maximum heap, one connected TCP test client. The Slimefun and Networks candidate artifact digests matched GitHub. External authentication discovery, update checks and language downloads were unavailable. QuickShop loaded with cached libraries and an empty test database. Vault was absent.

| Component | Build | SHA-256 |
| --- | --- | --- |
| [Legacy](https://github.com/wickidcow/Slimefun-Legacy/actions/runs/50700522465) | 4.1.85 | efc54c62f7e511b423c5959007055ea326c5b69a8df8cd91dfba6021138521c9 |
| [Networks](https://github.com/wickidcow/SF_NetworksExp/actions/runs/50676054848) | 1.0.72 | 48f9794cb55b90c498e275bf9f40a0cf48204f02931ccb71de89a3a04e09365c |
| QuickShop-Hikari | 6.3.0.5 | 71426669cb38edd7dda09c2a969ae8288fc29790e859d972b4cb79b7f61e4294 |

Legacy 4.1.83 with Networks 1.0.70 failed the Quantum restart check. With Translation absent on both boots, the original template merged before restart. After restart all 80 units were accounted for, but the cache template had reformatted lore. Bukkit similarity was false and two single items stayed separate. The test stops before withdrawing a mismatched template. No repairs are attempted. This control excludes Translation as a necessary cause. Both core and Networks changed for the next run, so it does not isolate which change fixed fresh storage.

| Fresh 4.1.85 and 1.0.72 fixture | All four paths | Ticks | p95 ms | Max ms | Over 50 ms |
| --- | --- | ---: | ---: | ---: | ---: |
| Translation enabled | Pass | 133 | 17.65 | 45.91 | 0 |
| Restart with Translation removed | Pass | 133 | 28.34 | 51.82 | 1 |
| Restart with Translation restored | Pass | 135 | 9.73 | 69.62 | 1 |

The 50 ms threshold is the budget for 20 ticks per second. These are short samples of complete server ticks including test setup, plugin work and storage initialization. One tick exceeded budget with Translation removed and one exceeded it after restoration. The data cannot attribute those ticks to any individual plugin or establish loaded-server TPS.

## Upgrade check

The same older fixture that had already failed on 4.1.83 and 1.0.70 was loaded on 4.1.85 and 1.0.72 with Translation enabled. Backpack, Cargo and QuickShop passed. Quantum still had 16 cached plus 64 buffered, but the cached item failed similarity and stayed separate in the merge test. Upgrading did not reverse existing lore differences. Keep this case separate from fresh-storage results. Translation must never rewrite stored items to conceal the problem.

For the older control use a separate disposable world, run the initial and readback steps with Translation absent, then upgrade both jars, restore Translation and rerun readback on the same data. The test fails closed at the cached template comparison. Do not use the fixture for recovery.

## Multilingual build regression

On the 4.1.85 fixture at x=8, the multilingual development jar with just the English test catalog passed all four readback checks. Quantum reported a successful two-item merge and a 64-item buffer. Of 132 ticks, p95 was 14.92 ms and the longest was 69.73 ms. One tick exceeded 50 ms. This run did not exercise Vault settlement or repair older Quantum stock.

## Historical Quantum recovery on a disposable copy

A separate test used the original failed 4.1.83 / 1.0.70 fixture after its unsuccessful upgrade. Only the independent copy received the explicit Doctor correction. Translation has no repair code. Untreated older stacks can still differ from fresh items.

Tested on Paper 26.3 build 273, Java 25, 960 MiB maximum heap, Serial GC and three processors. The candidate builds still identify as 4.1.85 and 1.0.72. Use their exact digests to distinguish them from published jars.

| Component | Source | SHA-256 |
| --- | --- | --- |
| Legacy | [PR 799, ab94258f691f](https://github.com/wickidcow/Slimefun-Legacy/actions/runs/50717947906) | `472864b85732655a28b624247afdf0da041c57340a6d3cf843ba80a39442585b` |
| Networks | [PR 170, 307e13fa741f](https://github.com/wickidcow/SF_NetworksExp/actions/runs/50717962033) | `91cf8f2d2ce63164fe4fa2b30245ccbf65e95322ef8d80b16f48edc068430300` |
| Translation preview | 7594e06e3717 | `8c41ff5b5e15032dd6155e93d0ceaf10c38e3af5c17ed5408ad7afe35081c8ef` |

1. Preserve the stopped original. Use a disposable copy containing both the failed Synthetic Diamond store at x=7 and the known-good control at x=8, each at y=104, z=7 with 16 in reserve and 64 in output. Keep players and transfers out. Install the paired candidate jars. Leave both Translation and the test plugin out for the repair.
2. On that copy with the chunk loaded, the console preview `sf doctor update quantum lore world 7 104 7` identified only historical lore and preserved the output. Confirming this single preview through Networks returned a verified save. Stop cleanly. Keep this repaired snapshot separate.
3. Compare closed SQLite files. The first command below requires exactly one display-slot change matching the fresh control. The second requires zero changes between the repaired snapshot and each subsequent stopped copy. These checks cover the stored inventory blobs of all placed Quantum units in this fixture, not unrelated tables. They do not edit any database.
4. Use the storage readback test above at x=7 with the paired candidates, QuickShop-Hikari 6.3.0.5 and Translation installed, removed, then restored. Always use readback mode. Verify all four paths and compare with the repaired snapshot after each clean shutdown.

```bash
python3 legacy/wire/check-quantum.py original.db repaired.db --doctor 'world;7:104:7' 'world;8:104:7'
python3 legacy/wire/check-quantum.py repaired.db restarted.db
```

Only the target display slot 4 changed during the independent repair. Output slot 7 stayed byte-identical. All three connected runs passed backpack, Cargo, Quantum and QuickShop inventory checks. Fresh and cached diamonds merged into one stack of two. Each three-unit withdrawal and return conserved 80 units. All 14 Quantum slots across seven stores matched the repaired snapshot byte for byte after each restart. The original fixture stayed untouched. Negative checks rejected an unapproved display change, a missing repair, a modified output and a missing slot.

| Translation | Ticks | p95 ms | Max ms | Over 50 ms |
| --- | ---: | ---: | ---: | ---: |
| Installed | 132 | 8.95 | 71.38 | 1 |
| Removed | 140 | 36.99 | 104.78 | 6 |
| Restored | 134 | 12.99 | 58.01 | 1 |

Storage started earlier on the removed run because no handler needed to attach. These short samples include startup work. Do not use them to attribute delays or certify production TPS. Repeat with final release binaries.

## Matching fresh and restarted Quantum controls, December 21, 2026

The [corrected preview test](QUALIFICATION.md#corrected-supreme-english-preview-december-21-2026) used two fresh 26.4.1 worlds with the same core, Networks, QuickShop, Vault and isolated test ledger. The first followed the combined storage steps in QUALIFICATION.md. In the second world, omit Translation on both boots. Use the same x=8 column, initialize on boot one and add readback on boot two. Stop cleanly before copying each block-storage.db. Do not use live data.

The strict comparison between creation and the first restart flagged slot 4. In **both** worlds its decompressed display item changed by exactly two bytes, the stored-count text from 80 to 16. Slot 7 remained byte-identical. The stored reserve was 16, the output count was 64 and voiding was false in all five snapshots. Both controls passed a fresh-stack merge and withdrawal and return of three. The display difference therefore occurs without Translation. Keep it visible in comparisons across different lifecycle stages. The same-stage comparisons below all passed with zero changes to either slot, the stored amount or the void setting.

```sh
python3 legacy/wire/test_quantum.py
python3 legacy/wire/check-quantum.py installed.db control-created.db
python3 legacy/wire/check-quantum.py removed.db control-restarted.db
python3 legacy/wire/check-quantum.py restored.db control-restarted.db
python3 legacy/wire/check-quantum.py removed.db restored.db
```

The verifier reads closed SQLite files only and now also checks stored_amount and void_excess. The unit tests use temporary synthetic databases. No Doctor command, stock repair or database rewrite was used on the test worlds.
