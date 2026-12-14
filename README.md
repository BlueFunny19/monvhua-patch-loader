# Monvhua Patch Loader

English | [中文](README.zh.md)

Monvhua Patch Loader is a client-side Fabric mod for the Minecraft project *魔法少女的溃沦覆辙*.

It bundles patches for the modpack in **one JAR**. When a target class loads, each patch checks for the code that caused the bug. If the pattern has changed, the patch skips it. The original mod files stay intact.

## Installation

Use Minecraft 1.21.8 with Fabric Loader 0.18.3 or later and Java 21.

### Install the JAR

Place `monvhua-patch-loader-1.2.1.jar` in your instance's `mods/` directory and restart Minecraft. Keep the original mods and their dependencies. When upgrading, remove the previous Patch Loader JAR first.

### Build from source

Install JDK 21, then run the following commands.

```sh
git clone https://github.com/BlueFunny19/monvhua-patch-loader.git
cd monvhua-patch-loader
./gradlew build
```

On Windows, use `.\gradlew.bat build` for the last step. The build runs the tests and writes the JAR to `build/libs/`.

## Included patches

Each link opens a bug report in Chinese with reproduction steps and a suggested fix for the original mod.

- [Hiromagic](patch/hiromagic/unbound-keys/BUG.md) skips unbound wheel and cast keys to prevent repeated `Invalid key -1` errors.
- [Manosaba Title Screen](patch/manosaba-title-screen/menu-rendering/BUG.md) keeps the full menu visible and its click targets aligned as the window resizes and restores OpenGL state after drawing.
- [haidan1](patch/haidan1/missing-skin/BUG.md) warns once per missing skin file. It keeps checking for the file and uses the fallback skin until it loads.

## Reporting bugs

[Open an issue](https://github.com/BlueFunny19/monvhua-patch-loader/issues) with the versions of Patch Loader and the affected mod, steps to reproduce the problem, and the relevant lines from `logs/latest.log`. To see which patches were applied or skipped, start Minecraft with `-Dmonvhua.patch.verbose=true`.

## Contributing

For a new patch, include a minimal example that reproduces the bug and a test that shows the patch skips code already fixed upstream.

## Development

Each patch lives in [`patch/<modid>/<patch-name>/`](patch/) with its own code, tests, metadata, and `BUG.md`. See the [development guide](docs/development.zh.md) and [test results](docs/verification.zh.md) (both in Chinese).
