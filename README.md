# Monvhua Patch

English | [中文](README.zh.md)

Monvhua Patch provides Fabric patches for both clients and dedicated servers in the Minecraft project *魔法少女的溃沦覆辙*.

It bundles patches for the modpack in **one JAR**. When a target class loads, each patch checks for the code that caused the bug. If the pattern has changed, the patch skips it. The original mod files stay intact.

## Installation

Use Minecraft 1.21.8 with Fabric Loader 0.18.3 or later and Java 21.

### Install the JAR

Place `monvhua-patch-1.5.0.jar` in the client or dedicated server's `mods/` directory and restart that instance. Keep the original mods and their dependencies. Version 1.5.0 keeps the Fabric ID `monvhua_patch_loader` and existing settings. Remove any older `monvhua-patch-loader-*.jar` before installing. Install Fabric API for client commands (tested with `0.136.1+1.21.8`). Without Fabric API, the loader still reads patch settings at startup.

### Build from source

Install JDK 21, then run the following commands.

```sh
git clone https://github.com/klfzmanosaba/monvhua-patch-loader.git monvhua-patch
cd monvhua-patch
./gradlew build
```

On Windows, use `.\gradlew.bat build` for the last step. The build runs the tests and writes the JAR to `build/libs/`.

## Included patches

[Online Player Tag Editor](patch/online_player_tag_editor/history-storage/BUG.md) (taghistory) protects score history on dedicated and integrated servers. Compatible with 2.6.0 and 2.6.1. Unchanged queries skip disk writes. If saving fails, the old file stays in place and the latest data stays in memory. For multiplayer, installing the patch on the server is sufficient.

The following patches run only on the client. Each link opens a bug report in Chinese.

- [mano_effect](patch/mano_effect/fall-dizziness/BUG.md) lets the server apply fall dizziness so a client-only effect cannot linger at zero.
- [Hiromagic](patch/hiromagic/unbound-keys/BUG.md) skips unbound wheel and cast keys to prevent repeated `Invalid key -1` errors.
- [Manosaba Title Screen](patch/manosaba-title-screen/menu-rendering/BUG.md) keeps the full menu visible and its click targets aligned as the window resizes and restores OpenGL state after drawing.
- [haidan1](patch/haidan1/missing-skin/BUG.md) warns once per missing skin file. It keeps checking for the file and uses the fallback skin until it loads.

## Managing patches

Run `/mpatch` in a world. Hover over a patch name for its description, click it for details, or click a bracketed option to change the setting. Commands run locally and support tab completion.

| Command | Action |
| --- | --- |
| `/mpatch list [mod_id]` | List patches, optionally filtered by target mod, e.g. `/mpatch list haidan1` |
| `/mpatch info <id>` | Show the target, description and activation timing |
| `/mpatch enable <id>`, `/mpatch disable <id>`, `/mpatch toggle <id>` | Set or toggle a patch |
| `/mpatch reset` | Preview the reset. Click to confirm or run `/mpatch reset confirm` to restore defaults |

Use `/mpatch` to manage all five patches locally. None registers a key binding. Changes to `dizziness`, `hiromagic` and `skin` apply immediately. The `dizziness` switch affects future falls and preserves existing effects and fracture blur. Disabling the other two can bring back invalid key errors or repeated skin warnings. The `title` and `taghistory` patches require a game restart. Switching back before restarting cancels the pending change.

All patches default to on. Only disabled IDs are saved in `config/monvhua-patch-loader.json`. The list shows actual patch status separately. Missing mods cannot be toggled. Already fixed or unrecognized targets are skipped.

Dedicated servers use their own startup configuration. To disable history protection, set `"taghistory": false` in that configuration and restart the server. Client commands only change the local instance.

## Reporting bugs

[Open an issue](https://github.com/klfzmanosaba/monvhua-patch-loader/issues) with the versions of Monvhua Patch and the affected mod, steps to reproduce the problem, and the relevant lines from `logs/latest.log`. To see which patches were applied or skipped, start Minecraft with `-Dmonvhua.patch.verbose=true`.

## Contributing

For a new patch, include a minimal example that reproduces the bug and a test that shows the patch skips code already fixed upstream.

## Development

Each patch lives in [`patch/<modid>/<patch-name>/`](patch/) with its own code, tests, metadata, and `BUG.md`. See the [development guide](docs/development.zh.md) and [test results](docs/verification.zh.md) (both in Chinese).
