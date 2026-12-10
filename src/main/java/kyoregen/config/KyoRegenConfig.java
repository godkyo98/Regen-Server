package kyoregen.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import kyoregen.KyoRegen;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public class KyoRegenConfig {
  private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
  private static final File CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("kyo_regen.json").toFile();

  public static ConfigData DATA = new ConfigData();

  public static class ConfigData {
    // --- 1. TAI SINH RUNG & QUAN XA MAT DAT (FOREST & BIOME FLORA) ---
    public boolean enableForestRegen = true;
    public double forestScanRadius = 96.0;
    public int saplingPlantDelayTicks = 60;
    public long saplingMinGrowthTicks = 12000L;
    public double shelfMushroomSproutChance = 0.25;
    public int biomeFloraAttemptsPerPlayer = 14;
    public double biomeFloraRegenChance = 0.30;
    public boolean enableLushCaveRegen = true;

    // --- 2. DIA CHAT, HANG DONG 26.4 & QUANG NUI CAO (ORE & CAVE REGEN) ---
    public boolean enableOreRegen = true;
    public int oreScanIntervalTicks = 200;
    public int oreScanRadius = 48;
    public int oreAttemptsPerPlayer = 16;
    public int oreMaxY = 32;
    public double oreTransformChance = 0.35;
    public boolean enableMountainOreRegen = true;
    public int mountainMinY = 64;
    public double mountainOreChance = 0.25;
    public boolean enableSpecialCaveRegen = true;
    public double specialCaveFeatureChance = 0.35;
    public boolean protectClaimedAreas = true;

    // --- 3. DAI DUONG & BIEN BANG (OCEAN & FROZEN OCEAN REGEN) ---
    public boolean enableOceanRegen = true;
    public int oceanScanIntervalTicks = 100;
    public int oceanScanRadius = 56;
    public int oceanAttemptsPerPlayer = 18;
    public int oceanItemDelayTicks = 60;
    public double coralReviveChance = 0.30;
    public double coralSproutChance = 0.25;
    public double coralCalcifyChance = 0.15;
    public double kelpSeagrassChance = 0.35;
    public double kelpGrowChance = 0.40;
    public boolean enableFrozenOceanRegen = true;
    public double frozenOceanIceChance = 0.30;

    // --- 4. TRUNG TU NO (EGG HATCH) ---
    public boolean enableEggHatch = true;
    public int eggHatchDelayTicks = 100;
    public double eggHatchChance = 0.125;

    // --- 5. DIA NGUC & THE END (NETHER & END REGEN) ---
    public boolean enableDimensionRegen = true;
    public boolean enableNetherRegen = true;
    public boolean enableEndRegen = true;
    public int dimensionScanIntervalTicks = 160;    // 8 giay quet 1 lan
    public int dimensionScanRadius = 56;
    public int dimensionAttemptsPerPlayer = 16;
    public int dimensionItemDelayTicks = 60;        // 3 giay cam re nam / hoa Chorus
    public long netherFungusGrowthTicks = 6000L;    // 5 phut u mam nam khong lo
    public double netherFloraChance = 0.30;         // Nylium, day leo, re cay, basalt
    public double netherOreChance = 0.30;           // Thach anh & Vang dia nguc
    public double ancientDebrisChance = 0.02;       // 2% ket tinh Ancient Debris o Y = 8..22
    public double endChorusChance = 0.35;           // Moc & phan nhanh cay Chorus
  }

  public static void load() {
    if (!CONFIG_FILE.exists()) {
      DATA = new ConfigData();
      save();
      KyoRegen.LOGGER.info("[Kyo Regen] Da tao file cau hinh mac dinh: config/kyo_regen.json");
      return;
    }

    try (FileReader reader = new FileReader(CONFIG_FILE)) {
      ConfigData loaded = GSON.fromJson(reader, ConfigData.class);
      if (loaded != null) {
        DATA = loaded;
      } else {
        DATA = new ConfigData();
      }
      save();
    } catch (IOException e) {
      KyoRegen.LOGGER.error("[Kyo Regen] Loi doc file cau hinh, su dung gia tri mac dinh!", e);
      DATA = new ConfigData();
    }
  }

  public static void save() {
    try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
      GSON.toJson(DATA, writer);
    } catch (IOException e) {
      KyoRegen.LOGGER.error("[Kyo Regen] Khong the luu file config/kyo_regen.json!", e);
    }
  }
}