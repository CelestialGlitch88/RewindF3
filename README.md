# RewindF3

A lightweight client-side Fabric mod for **Minecraft: Java Edition 26.4** that reverts the redesigned F3 debug overlay back to the classic 26.3 per-line appearance.

## What It Changes

Minecraft 26.4 overhauled the F3 debug screen into boxed panels with dark group headers, colored screen-edge stripes, and two-column aligned tables. **RewindF3** hooks `DebugGroupContents#extract` to restore the familiar 26.3 look while keeping 26.4's debug options and custom visualizers intact:

* Removes boxed group panels, dark title headers, colored screen-edge accent stripes, and two-column fact alignment
* Restores tight per-line `#90505050` backgrounds, `2px` screen margins, `9px` line spacing, and uniform `#E0E0E0` unshadowed text
* Right-aligns each line individually in the right column
* Formats targeted entries in classic style (`Targeted Block: x, y, z`, `Targeted Fluid: x, y, z`, `Targeted Entity`, green/red boolean state values), `<dimension> FC: <n>`, and `Day #<n>`
* Keeps F3+F6 Debug Options, custom profiles, and 26.4 custom renderers (lightmap, chunk load/section maps, color swatches) working

## Requirements

* **Minecraft**: 26.4 (Java Edition)
* **Mod Loader**: Fabric Loader `>=0.18.0`
* **Java**: Java 25+
* **Dependencies**: None (Fabric API is not required)
* **Environment**: Client-side only

## Installation

1. Install [Fabric Loader](https://fabricmc.net/) for Minecraft 26.4.
2. Download latest `.jar` either from [Github releases](https://github.com/CelestialGlitch88/RewindF3/releases) or [Modrinth](https://modrinth.com/mod/rewindf3)
3. Place the `.jar` file into your `.minecraft/mods` folder.
4. Launch the game and press `F3`.

## Building from Source

Requires **Java 25** and **Gradle 9.8.0**.

```bash
gradle clean build
```

The compiled mod JAR is output to `build/libs/rewindf3-1.1.0+mc26.4.jar`.

## License

This project is licensed under the [MIT License](https://www.google.com/search?q=LICENSE).

---

*Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.*
