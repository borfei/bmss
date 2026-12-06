<p align="center"><img src="https://github.com/borfei/bmss/raw/master/BlueMapSkinSupport.png" alt="BlueMapSkinSupport icon" width="128"></p>

# BlueMapSkinSupport <!-- omit from toc -->

Adds support to BlueMap for acquiring skins from custom skin provider plugins, as well as offline-mode servers.

## Table of Contents <!-- omit from toc -->

- [What is this?](#what-is-this)
- [Supported custom skin providers](#supported-custom-skin-providers)
- [Commands](#commands)
- [Installation](#installation)
  - [Requirements](#requirements)
  - [Usage](#usage)
- [How do I build/compile this?](#how-do-i-buildcompile-this)
  - [Prerequsites](#prerequsites)
  - [Building (IntelliJ IDEA)](#building-intellij-idea)
  - [Building (CLI)](#building-cli)
- [Links](#links)
- [License](#license)

---

## What is this?

BlueMapSkinSupport is a plugin that allows [BlueMap](https://github.com/BlueMap-Minecraft/BlueMap/releases) to be able to acquire and display player heads for Minecraft servers (in both online-mode or offline-mode) that are using custom skin provider plugins for custom player-defined skins, as well as offline-mode Minecraft servers that have no custom skin provider plugins installed.

Player heads are generated in the exact same way as BlueMap's native player heads.

---

## Supported custom skin providers

- [Ely.by Skins System](https://docs.ely.by/en/skins-system.html)
- [SkinsRestorer 15.x and higher, or 14.x (minimum 14.1)](https://github.com/SkinsRestorer/SkinsRestorer/releases)
- [Geyser](https://geysermc.org/) via [Global Linking](https://geysermc.org/wiki/floodgate/linking/) or the [Floodgate API](https://geysermc.org/wiki/floodgate/api/) (the Global API provides converted skins)

The use of these plugins is _not_ required — BlueMapSkinSupport will work even without them, if you have some reason to want to do so.

Skin providers are tried in the order set by `skinProviders` in `config.yml` (SkinsRestorer, Mojang, Ely.by, then Geyser by default). This lets a skin explicitly set with SkinsRestorer take precedence over a player's Mojang skin, while Mojang still takes precedence over the other providers. Mojang is always tried, and is moved to the end if omitted from the list. Within the Geyser provider, linked accounts are checked first; if no linked skin is available, Floodgate's API is used to look up the connected Bedrock player's XUID. A converted Bedrock skin must be available through Geyser's Global API.

---

## Commands

| Command         | Description               | Permission                   |
| --------------- | ------------------------- | ---------------------------- |
| `/bmss`         | Manage BlueMapSkinSupport | None                         |
| `/bmss help`    | Show this help            | None                         |
| `/bmss reload`  | Reload configuration      | `bluemapskinsupport.reload`  |
| `/bmss refresh` | Refresh all player heads  | `bluemapskinsupport.refresh` |

---

## Installation

### Requirements

- [Paper](https://papermc.io/downloads) (recommended) / [Spigot](https://spigotmc.org/wiki/buildtools) / [CraftBukkit](https://spigotmc.org/wiki/buildtools/#compile-craftbukkit) for Minecraft 1.8 or higher
  - This should also work with any other Minecraft server software capable of loading Bukkit plugins.
  - If you are using [Waterfall](https://papermc.io/downloads#Waterfall) / [BungeeCord](https://spigotmc.org/wiki/bungeecord-installation), you will need to install this plugin on each individual backend Minecraft server.
- Java 25 LTS or newer to run this plugin
- [BlueMap 3.8 or higher](https://github.com/BlueMap-Minecraft/BlueMap/releases) (BlueMapAPI 2.3.0 or higher)
  - Support technically exists for versions all the way down to BlueMap 2.1 (API 2.0.0) if you have some reason you want to use such an old version of BlueMap. A minor source code modification (documented in the code itself) is required to facilitate this.
- Optionally, one of the supported custom skin provider plugins listed above

### Usage

1. Completely shut down your Minecraft server using `/stop`.
2. Download the latest *.jar file from the [GitHub releases page](https://github.com/borfei/bmss/releases).
3. Copy the *.jar file to your `/plugins/` directory.
4. If you want, you can change how BlueMapSkinSupport behaves by modifying its configuration file located at `/plugins/BlueMapSkinSupport/config.yml`.
5. Edit BlueMap's `plugin.conf` file and disable its built-in skin downloader to prevent it from overwriting BMSS-generated skins.
6. Start your server and enjoy having the correct player heads appear on BlueMap's web UI!

---

## How do I build/compile this?

### Prerequsites

- [IntelliJ IDEA](https://jetbrains.com/idea/download) (Community Edition is free!)
- If you're experienced enough with the CLI, you can just simply use the Maven CLI directly
  - `brew install maven` on macOS (requires [Homebrew](https://brew.sh/) to be installed)
  - `sudo apt install maven` on Debian-based Linux distributions
  - Follow [Maven's installation instructions](https://maven.apache.org/install.html) if you use Windows.
- [Adoptium Temurin 25 LTS OpenJDK + HotSpot JVM](https://adoptium.net/temurin/releases/?version=25) (or another JDK 25+ distribution)
  - Adoptium is the new name for AdoptOpenJDK.

### Building (IntelliJ IDEA)

1. Clone the Git repository by running `git clone https://github.com/borfei/bmss.git` in a Terminal instance, or use a Git frontend like [SourceTree](https://sourcetreeapp.com/).
2. Open the cloned project directory in IntelliJ IDEA.
3. Click on the Maven panel on the right side and go to "Lifecycle", then double-click on `package`.
4. You will find your newly-built JAR in the `/target/` folder.

### Building (CLI)

```shell
git clone https://github.com/borfei/bmss.git
cd bmss
mvn package
```

You will then find your newly-built JAR in the `/target/` folder.

---

## Links

- [GitHub Repository](https://github.com/borfei/bmss)
- [Original Project Page](https://github.com/akemin-dayo/BlueMapSkinSupport)

---

## License

Licensed under the [MIT License](https://opensource.org/licenses/MIT).
