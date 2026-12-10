# Kyo Regen

![Minecraft](https://img.shields.io/badge/Minecraft-26.4-brightgreen?style=flat-square&logo=minecraft)
![Loader](https://img.shields.io/badge/Loader-Fabric-dbd0b4?style=flat-square)
![Environment](https://img.shields.io/badge/Environment-Server--Side-blue?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-yellow?style=flat-square)

**Kyo Regen** is a lightweight, **100% server-side** Fabric mod for **Minecraft 26.4** that transforms your world into a living, self-healing ecosystem. Forests replant themselves, depleted caves and mountains slowly replenish their mineral veins, coral reefs and frozen seas recover, and even the Nether and End naturally regenerate—all while protecting player builds, redstone contraptions, and claimed land.

Players do **not** need to install anything on their client to join a server running Kyo Regen.

---

## Key Features

### 1. Dynamic Forest & Surface Flora Regeneration (`KyoForestRegen`)
* **Autonomous Tree Reforestation:** Dropped saplings, azaleas, and mangrove propagules root themselves after lying on valid soil (or shallow water for mangroves) and mature into full trees overnight or at dawn.
* **Smart `1x1` & `2x2` Clustering:** Automatically gathers and arranges 4 matching saplings (such as Dark Oak and Pale Oak) into a `2x2` grid to regrow giant canopy trees.
* **26.3+ Woodland Ecology:** Supports Poplar saplings (`poplar_sapling`) and Shelf Mushrooms (`shelf_mushroom`), allowing dropped shelf mushrooms to re-attach to tree trunks and naturally sprout on newly grown trees.
* **Biome-Aware Regrowth:** Replenishes signature flora across Overworld biomes—including Lush Caves (Azaleas, Glow Berries, Moss, Small Dripleaf), Bamboo Jungles, Swamps & Rivers (Firefly Bushes), Deserts & Badlands (Cacti, Dead Bushes), Taigas (Sweet Berry Bushes), Meadows & Birch Forests (Wildflowers), Cherry Groves (Pink Petals), Dappled Forests (Red Shrubs), and Mushroom Fields.

### 2. Subterranean Geology, Special Caves & Mountain Ores (`KyoOreRegen`)
* **Player-Centric TPS Optimization:** Scans around active players on configurable intervals rather than iterating over every loaded chunk, keeping server tick times low.
* **Deep Underground Metamorphism (`Y <= 32`):** Stone and Deepslate adjacent to Lava, Water, or existing ore veins (`c:ores`) gradually crystallize back into Iron, Copper, Coal, Gold, Redstone, Lapis Lazuli, Emerald, and Diamond ores.
* **High-Altitude Mountain Veins (`Y >= 64`):** Exposed stone in mountain and hill biomes replenishes Emerald, Iron, and Coal deposits.
* **26.2 – 26.4 Cave Biomes:**
  * **Ice Caves (26.4):** Regrows hanging `Icicles` in low-light areas (`light < 5`), `Ice Crystals` on Packed Ice/Calcite floors, and `Brittle Ice` where water meets Blue Ice.
  * **Sulfur Caves (26.2):** Regenerates `Sulfur`, `Potent Sulfur`, and `Sulfur Spikes` near geothermal catalysts.
  * **Dripstone Caves:** Grows `Pointed Dripstone` (`SpeleothemThickness.TIP`) beneath water sources and mineralizes underlying stone into Copper and Iron ore.

### 3. Ocean, Coral Reef & Frozen Sea Recovery (`KyoOceanRegen`)
* **Coral Revival & Calcification:** Submerged dead coral blocks (`dead_*_coral_block`) revive into living coral; living coral blocks sprout coral plants, fans, wall fans, and sea pickles, and slowly expand reefs in Warm Oceans.
* **Kelp & Seagrass Restoration:** Dropped kelp and coral items root on the ocean floor, while depleted seabeds regrow Seagrass, Tall Seagrass, and Kelp (height-capped via `AGE_25` so boat navigation remains unobstructed).
* **Frozen Oceans & Rivers:** Restores surface `Ice` sheets and underwater `Packed Ice` / `Blue Ice` formations in freezing marine biomes.

### 4. Multi-Dimensional Regeneration (`KyoDimensionRegen`)
* **The Nether:**
  * Dropped Crimson and Warped Fungi root on Nylium and grow into huge Nether fungi; Weeping and Twisting Vines re-attach and extend.
  * Exposed Netherrack bordering Nylium regrows Crimson/Warped Nylium along with roots, sprouts, and Shroomlights; Basalt Deltas replenish Basalt and Blackstone columns near lava or magma.
  * Nether geology restores `Nether Quartz Ore`, `Nether Gold Ore`, and ultra-rare, fully buried `Ancient Debris` (`Y = 8..22`).
* **The End:** Dropped `Chorus Flowers` root on End Stone, while End Highlands and End Midlands naturally sprout and branch new Chorus plants.

### 5. Natural Fauna Hatching (`KyoEggHatch`)
* Uncollected chicken eggs resting on the ground have a configurable chance (`12.5%` / `1/8` by default) to hatch into baby chicks.

### 6. Multi-Layer Build & Claim Protection
* **Wilderness Filter:** Scans surrounding blocks before modifying terrain and aborts immediately if player-placed blocks (planks, bricks, glass, torches, lanterns, farmland, rails, pistons, redstone, portals, conduits, or block entities) are detected—keeping bases and cobblestone generators safe.
* **Kyo Claim Integration:** Automatically detects **Kyo Claim** (`kyoclaim.data.KyoClaimState`) at runtime via soft reflection and exempts all claimed player territories without requiring a hard mod dependency.

---

## Dimension & Biome Coverage

| Dimension | Biomes / Zones | Regenerated Resources |
| :--- | :--- | :--- |
| **Overworld (Surface)** | Forests, Dark Forest, Pale Garden, Dappled Forest, Cherry Grove, Meadow, Taiga, Jungle, Bamboo Jungle, Swamp, Mangrove Swamp, Desert, Badlands, Mushroom Fields | `1x1` & `2x2` Trees, Poplar, Shelf Mushrooms, Bamboo, Azalea, Firefly Bush, Cactus, Sweet Berries, Wildflowers, Pink Petals, Red Shrub, Giant Mushrooms |
| **Overworld (Caves & Peaks)** | Deep Caves (`Y <= 32`), Ice Caves (`26.4`), Sulfur Caves (`26.2`), Dripstone Caves, Lush Caves, Mountain Peaks (`Y >= 64`) | Coal, Copper, Iron, Gold, Redstone, Lapis, Emerald, Diamond, Icicles, Ice Crystals, Brittle Ice, Potent Sulfur, Sulfur Spikes, Pointed Dripstone, Glow Berries, Dripleaf |
| **Overworld (Oceans)** | Warm Ocean, Ocean, Deep Ocean, River, Frozen Ocean, Deep Frozen Ocean, Frozen River | Living Coral Blocks, Coral Plants & Fans, Sea Pickles, Kelp, Seagrass, Tall Seagrass, Surface Ice, Packed Ice, Blue Ice |
| **The Nether** | Crimson Forest, Warped Forest, Basalt Deltas, Nether Wastes (`Y = 8..22` deep layer) | Huge Crimson & Warped Fungi, Nylium, Weeping & Twisting Vines, Shroomlights, Basalt, Blackstone, Nether Quartz, Nether Gold, Ancient Debris |
| **The End** | End Highlands, End Midlands | Chorus Flowers & Branching Chorus Plants |

---

## Commands & Permissions

All administrative commands require **Gamemaster / Operator permissions** (`LEVEL_GAMEMASTERS` / OP Level 2+).

| Command | Description |
| :--- | :--- |
| `/kyoregen reload` | Hot-reloads `config/kyo_regen.json` from disk without restarting the server. |
| `/kyoregen status` | Displays the live enabled/disabled status of all regeneration modules. |

---

## Configuration

On first startup, Kyo Regen generates **`config/kyo_regen.json`**. Any new options added in future updates are automatically merged into your existing configuration file on load or reload.

```json
{
  "enableForestRegen": true,
  "forestScanRadius": 96.0,
  "saplingPlantDelayTicks": 60,
  "saplingMinGrowthTicks": 12000,
  "shelfMushroomSproutChance": 0.25,
  "biomeFloraAttemptsPerPlayer": 14,
  "biomeFloraRegenChance": 0.30,
  "enableLushCaveRegen": true,

  "enableOreRegen": true,
  "oreScanIntervalTicks": 200,
  "oreScanRadius": 48,
  "oreAttemptsPerPlayer": 16,
  "oreMaxY": 32,
  "oreTransformChance": 0.35,
  "enableMountainOreRegen": true,
  "mountainMinY": 64,
  "mountainOreChance": 0.25,
  "enableSpecialCaveRegen": true,
  "specialCaveFeatureChance": 0.35,
  "protectClaimedAreas": true,

  "enableOceanRegen": true,
  "oceanScanIntervalTicks": 100,
  "oceanScanRadius": 56,
  "oceanAttemptsPerPlayer": 18,
  "oceanItemDelayTicks": 60,
  "coralReviveChance": 0.30,
  "coralSproutChance": 0.25,
  "coralCalcifyChance": 0.15,
  "kelpSeagrassChance": 0.35,
  "kelpGrowChance": 0.40,
  "enableFrozenOceanRegen": true,
  "frozenOceanIceChance": 0.30,

  "enableEggHatch": true,
  "eggHatchDelayTicks": 100,
  "eggHatchChance": 0.125,

  "enableDimensionRegen": true,
  "enableNetherRegen": true,
  "enableEndRegen": true,
  "dimensionScanIntervalTicks": 160,
  "dimensionScanRadius": 56,
  "dimensionAttemptsPerPlayer": 16,
  "dimensionItemDelayTicks": 60,
  "netherFungusGrowthTicks": 6000,
  "netherFloraChance": 0.30,
  "netherOreChance": 0.30,
  "ancientDebrisChance": 0.02,
  "endChorusChance": 0.35
}
```
### Installation & Building
### Server Installation
1. Ensure your server is running Minecraft 26.4 with Fabric Loader (>=0.16.0), Java 21+, and Fabric API.

2. Drop kyo-regen-1.0.0.jar into your server's mods/ directory.

3. Start the server to generate config/kyo_regen.json and customize rates as needed.

### Building from Source
Bash
git clone [https://github.com/your-username/kyo-regen.git](https://github.com/your-username/kyo-regen.git)
cd kyo-regen
./gradlew build
The compiled server JAR will be output to build/libs/kyo-regen-1.0.0.jar.

### Ecosystem & License
Kyo Server Series: Built as a standalone modular companion to Kyo PvE, Kyo Claim, Kyo Economy, Kyo Scoreboard, Kyo Fishing, and Kyo Anvil.

License: Released under the MIT License.