# Translation full-bundle check

Use a disposable loopback Paper 26.3 server with no players. Keep the test jar out of distribution. Install the matching core, all 45 official addon jars and their dependencies. Keep the original addon archive and its independently verified digest. Build the plugin and test jar with `bash legacy/build.sh probe` as described in the project README.

1. Install StackProbe.jar and the Translation preview. Use default English without en.json or extra locale files. The example overrides from the single-player test are intentionally artificial.
2. Start with `-Dsft.catalogTest=true`. Wait for the registry count, compiled rules and CATALOG PASS. The probe waits up to 3,600 ticks after its initial delay for the handler and checks at most 48 templates per tick. Stop cleanly. Save the complete startup and shutdown log.
3. Run the following with the original bundle, the server's plugin directory, the log and the digest from the build receipt. Use a fresh log for each run.

```bash
python3 legacy/test/check-bundle.py "$BUNDLE" "$PLUGINS" "$LOG" --sha256 "$BUNDLE_SHA256"
```

The checker requires all addon digests, one enable and disable per addon, zero skipped entries and matching registry, catalog and rule totals. It rejects startup errors except for the offline Paper version check. It also runs the English text scan.

The probe creates a private Netty channel using the actual English rules. Every registered template passes through a survival slot update. Unchanged entries must retain the original packet. Each changed packet is encoded and decoded using the server slot codec. The name and lore must match the effective English catalog. The count, type and all other components must match the input after excluding only the two display fields. The source packet must remain unchanged. This verifies template behavior on the native server. It cannot establish translation quality, live UI appearance or proxy behavior.

## r163 results

Paper 26.3 build 273, Temurin 25, Legacy [PR 799 artifact](https://github.com/wickidcow/Slimefun-Legacy/actions/runs/50717947906) from ab94258f691f and the [full-stack r163 bundle](https://github.com/wickidcow/Slimefun-Legacy/actions/runs/50717947763). WorldEdit 7.4.6-beta-02 and the offline Kotlin and Ryken runtime dependencies were present for the verified run. The initial incomplete boot lacked Ryken's Byte Buddy dependency and failed the log check. The rerun used the same world after fixing the fixture. The offline Paper version service remained unreachable.

| Input | SHA-256 |
| --- | --- |
| Legacy candidate | `472864b85732655a28b624247afdf0da041c57340a6d3cf843ba80a39442585b` |
| Inner r163 addon archive | `01a82943e7b4fb776ce95e9f7ec64ac6ee58584fc4b4e57f1ca111305cce390b` |
| Translation preview from 7594e06e3717 | `8c41ff5b5e15032dd6155e93d0ceaf10c38e3af5c17ed5408ad7afe35081c8ef` |

All 45 installed addon hashes matched. Each enabled and disabled once. Legacy initially logged 9,231 items. The settled registry, catalog and packet checks agreed on 10,888 templates. All 80 changes matched after codec round trips. The remaining 10,808 updates passed through unchanged. No template was skipped. The English scan reported zero findings and preserved five intentionally blank UI slots. No extra Translation locale files or test overrides were installed. This check is specific to these inputs and must be repeated on the final release pair.

## Exercising all tagged templates

The default English run only changes entries needing a correction. To check custom name and lore support on every template, first complete the default run and save its generated files, logs and results. Use a fresh isolated copy with no existing overrides. Generate unique placeholder text for each ID from the reference for that exact server version.

```bash
python3 legacy/test/synthetic_catalog.py "$PLUGINS/SlimefunLegacyTranslation/reference.json" > "$PLUGINS/SlimefunLegacyTranslation/en.json"
```

Repeat the catalog test, stop cleanly and run the checker before changing any files.

```bash
python3 legacy/test/check-bundle.py "$BUNDLE" "$PLUGINS" "$LOG" --sha256 "$BUNDLE_SHA256" --minecraft 26.4.1 --synthetic
```

Use the matching Minecraft version. Omit --synthetic for the default test. Only use these generated overrides in the disposable copy. The checker rejects mixed modes and mismatches between the fixture and current registry. The probe checks serialized template bytes, source packets, slot and state IDs, amounts, all non-display components and renamed copies. It uses the public persistent data API to check each ID independently of the renderer.

The ten untagged recipes in r163 are the four chainmail armor pieces, enchanted golden apple, elytra, trident, totem of undying, slimeball and gunpowder. They are available for catalog lookups. The probe requires unchanged packets for these vanilla stacks and fails on any other missing or mismatched ID. The synthetic test requires every tagged template to render. A synthetic pass measures coverage, not English quality.

## Paper 26.4.1 build 81 with r163

Used the PR 799 core and addon archive identified above, plus preview SHA-256 `696468f67d599f649b3a5cfd7e63af7be333a9fcf07f9a8532c08ed33abdd5a1`. This registry had 35 IDs absent from the 26.3 reference. The initial exploratory run used the older reference and missed 1,720 overrides. Investigation on 26.3 identified 1,710 tagged items without custom names and ten untagged vanilla recipes. An overlapping diagnostic boot on 26.4.1 was interrupted and excluded. The verified runs below used the matching reference, a clean shutdown per run and all 45 verified addon jars.

| Mode | Templates | Preserved | Rendered | Tagged without custom name | Vanilla | Failures |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Generated per-ID overrides | 10,923 | 10,923 | 10,913 | 1,738 | 10 | 0 |
| Default English | 10,923 | 10,923 | 80 | 1,738 | 10 | 0 |

Both runs had zero skips. The English scan had zero findings and retained the five blank UI placeholders in default mode. The reference now uses native English names for 1,748 templates formerly identified by internal IDs. The default English file from this fixture had SHA-256 `6f8829fb42c981352f8dc430c850ba8738a3422a9828d38f7c8167b322d7f152`. This digest is specific to the fixture. Regenerate the reference for other builds and addon configurations.

## Supreme English corrections, December 21, 2026

Tested the [master full-stack build](https://github.com/wickidcow/Slimefun-Legacy/actions/runs/50735397501) at `064fd52b135e540c2e6d5889d7825ecd0dab990d` on Paper 26.4.1 build 81, Temurin 25 and WorldEdit 7.4.7 snapshot build 7748. This core reports **4.1.85**. Use the digests to distinguish the artifacts from other builds with the same version or revision.

| Input | SHA-256 |
| --- | --- |
| Legacy full-stack core | `2652256865f2f71b0ecdb3aabefd01745f6e04a7eaa85a8ac463fc7588074282` |
| Inner r163 archive | `00e5c0a6f8508f0ed51996c52135197124caa2f400840944486587a58f3ba984` |
| Translation development preview | `95d73c7065c18b0e2234a55623150250ee5cd73b5d3d0b27baebc92a1164b866` |

The earlier check for Asian scripts missed Portuguese names and misspellings in Supreme. The expanded check flagged 19 fields on the previous preview. The corrected catalog changed exactly 13 names and seven lore lines on 16 IDs, including the sulfate card's related lore. The parsed reference remained identical across all 10,923 IDs. All 45 addon hashes matched. The default run verified 96 projected templates, up from 80. The packet audit verified renamed stacks passed through and preserved counts, original template bytes and all non-display components. Five blank MagicExpansion menu placeholders remained blank. No residual matches were found by the English checker. This check cannot certify every line's language or meaning.

In a second server copy, the synthetic override file specified a distinct name and lore for each ID. The generated English catalog matched all 10,923 overrides. The outbound packet test rendered all 10,913 tagged templates, including 1,738 without custom names, with zero failures. The ten untagged vanilla recipes retained ordinary item presentation. Their catalog text is available by ID, but no reliable ID reaches the packet handler. All 10,923 registered templates retained their bytes. This run also tested the built-in correction against a different ID, customized text, previously corrected text and dynamic charge and owner lines. The earlier interrupted synthetic attempt was discarded.
