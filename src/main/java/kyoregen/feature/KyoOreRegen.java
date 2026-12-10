package kyoregen.feature;

import kyoregen.config.KyoRegenConfig;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SpeleothemThickness;

import java.lang.reflect.Method;
import java.util.List;

public class KyoOreRegen {

  private static final TagKey<Block> COMMON_ORES = TagKey.create(
          Registries.BLOCK,
          Identifier.fromNamespaceAndPath("c", "ores")
  );

  // Quan xa hang dong 26.2 / 26.4 & Nui cao
  private static final ResourceKey<Biome> ICE_CAVES = ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "ice_caves"));
  private static final ResourceKey<Biome> SULFUR_CAVES = ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "sulfur_caves"));
  private static final ResourceKey<Biome> DRIPSTONE_CAVES = ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "dripstone_caves"));

  private static final TagKey<Biome> IS_MOUNTAIN = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_mountain"));
  private static final TagKey<Biome> IS_HILL = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_hill"));

  private static boolean claimReflectionChecked = false;
  private static Method getServerStateMethod = null;
  private static Method isClaimedMethod = null;

  public static void init() {
    ServerTickEvents.END_SERVER_TICK.register(server -> {
      KyoRegenConfig.ConfigData cfg = KyoRegenConfig.DATA;
      if (!cfg.enableOreRegen) return;
      if (server.getTickCount() % Math.max(20, cfg.oreScanIntervalTicks) != 0) return;

      for (ServerLevel level : server.getAllLevels()) {
        if (level.dimension() == ServerLevel.OVERWORLD) {
          tickOreAndCaveRegen(level, cfg);
        }
      }
    });
  }

  private static void tickOreAndCaveRegen(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    RandomSource random = level.getRandom();
    int minY = level.getMinY() + 5;
    int maxWorldY = level.getMaxY() - 5;

    for (ServerPlayer player : players) {
      BlockPos center = player.blockPosition();

      for (int attempt = 0; attempt < cfg.oreAttemptsPerPlayer; attempt++) {
        int dx = random.nextInt(cfg.oreScanRadius * 2 + 1) - cfg.oreScanRadius;
        int dz = random.nextInt(cfg.oreScanRadius * 2 + 1) - cfg.oreScanRadius;

        // 70% quet tang sau (minY -> oreMaxY), 30% quet quanh do cao nguoi choi (hang dong trung / nui cao)
        int targetY;
        if (random.nextFloat() < 0.70F && cfg.oreMaxY > minY) {
          targetY = minY + random.nextInt(cfg.oreMaxY - minY + 1);
        } else {
          int dy = random.nextInt(49) - 24;
          targetY = Math.max(minY, Math.min(maxWorldY, center.getY() + dy));
        }

        BlockPos candidate = new BlockPos(center.getX() + dx, targetY, center.getZ() + dz);
        if (!level.hasChunkAt(candidate)) continue;

        processGeologyCandidate(level, candidate, random, cfg);
      }
    }
  }

  private static void processGeologyCandidate(ServerLevel level, BlockPos pos, RandomSource random, KyoRegenConfig.ConfigData cfg) {
    BlockState state = level.getBlockState(pos);
    Holder<Biome> biome = level.getBiome(pos);

    // 1. Xu ly dac thu hang dong (Ice Caves 26.4, Sulfur Caves 26.2, Dripstone Caves)
    if (cfg.enableSpecialCaveRegen) {
      if (biome.is(ICE_CAVES)) {
        if (random.nextDouble() <= cfg.specialCaveFeatureChance && !isProtectedLocation(level, pos, cfg)) {
          if (tryRegenerateIceCaveFeature(level, pos, state, random)) return;
        }
      } else if (biome.is(SULFUR_CAVES)) {
        if (random.nextDouble() <= cfg.specialCaveFeatureChance && !isProtectedLocation(level, pos, cfg)) {
          if (tryRegenerateSulfurCaveFeature(level, pos, state, random)) return;
        }
      }

      // Thach nhu Dripstone (moc dai & nho giot khoang hoa da)
      if (state.is(Blocks.POINTED_DRIPSTONE)) {
        if (random.nextDouble() <= cfg.specialCaveFeatureChance && !isProtectedLocation(level, pos, cfg)) {
          tryGrowAndMineralizeDripstone(level, pos, state, random);
        }
        return;
      }
    }

    // 2. Tai sinh quang nui cao (Emerald, Iron, Coal o Y >= 64)
    boolean isStone = state.is(Blocks.STONE);
    boolean isDeepslate = state.is(Blocks.DEEPSLATE);
    if (!isStone && !isDeepslate) return;

    if (cfg.enableMountainOreRegen && pos.getY() >= cfg.mountainMinY && (biome.is(IS_MOUNTAIN) || biome.is(IS_HILL))) {
      if (random.nextDouble() <= cfg.mountainOreChance && hasExposedAirOrWater(level, pos)) {
        if (isProtectedLocation(level, pos, cfg)) return;
        BlockState mountainOre = pickMountainOre(random);
        level.setBlockAndUpdate(pos, mountainOre);
        playMineralParticles(level, pos);
      }
      return;
    }

    // 3. Tai sinh quang tang sau (Y <= oreMaxY) ke Nuoc / Lava / Mach quang
    if (pos.getY() > cfg.oreMaxY) return;
    if (!hasCatalyst(level, pos)) return;
    if (random.nextDouble() > cfg.oreTransformChance) return;
    if (isProtectedLocation(level, pos, cfg)) return;

    BlockState newOre = pickOreByDepth(pos.getY(), isDeepslate, random);
    level.setBlockAndUpdate(pos, newOre);
    playMineralParticles(level, pos);
  }

  // =========================================================================
  // 1. HANG BANG 26.4 (ICE CAVES: ICICLE, ICE CRYSTAL, BRITTLE ICE)
  // =========================================================================

  private static boolean tryRegenerateIceCaveFeature(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
    if (!state.isAir()) return false;
    // Chi moc nhu bang o noi toi (light < 5) dung co che 26.4
    if (level.getRawBrightness(pos, 0) >= 5) return false;

    BlockState above = level.getBlockState(pos.above());
    BlockState below = level.getBlockState(pos.below());

    // Tran bang nen / Calcite -> Moc Icicle
    if (above.is(Blocks.PACKED_ICE) || above.is(Blocks.BLUE_ICE) || above.is(Blocks.CALCITE)) {
      Block icicle = findBlockByNames("icicle", "icicles");
      if (icicle != null) {
        BlockState icicleState = icicle.defaultBlockState();
        if (icicleState.hasProperty(BlockStateProperties.VERTICAL_DIRECTION)) {
          icicleState = icicleState.setValue(BlockStateProperties.VERTICAL_DIRECTION, Direction.DOWN);
        }
        if (icicleState.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, icicleState);
          level.sendParticles(ParticleTypes.SNOWFLAKE, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 5, 0.3, 0.3, 0.3, 0.01);
          return true;
        }
      }
    }

    // Nen bang nen / Calcite -> Moc Ice Crystal (26.4)
    if (below.is(Blocks.PACKED_ICE) || below.is(Blocks.BLUE_ICE) || below.is(Blocks.CALCITE)) {
      Block iceCrystal = findBlockByNames("ice_crystal", "ice_crystals");
      if (iceCrystal != null) {
        BlockState crystalState = iceCrystal.defaultBlockState();
        if (crystalState.hasProperty(BlockStateProperties.FACING)) {
          crystalState = crystalState.setValue(BlockStateProperties.FACING, Direction.UP);
        }
        if (crystalState.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, crystalState);
          level.sendParticles(ParticleTypes.SNOWFLAKE, pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5, 5, 0.3, 0.3, 0.3, 0.01);
          return true;
        }
      }
    }

    // Nuoc ngang tiep xuc Blue Ice -> Tao Brittle Ice (26.4)
    for (Direction dir : Direction.Plane.HORIZONTAL) {
      if (level.getBlockState(pos.relative(dir)).is(Blocks.BLUE_ICE) && below.isSolidRender()) {
        Block brittleIce = findBlockByNames("brittle_ice");
        if (brittleIce != null && random.nextFloat() < 0.35F) {
          level.setBlockAndUpdate(pos, brittleIce.defaultBlockState());
          return true;
        }
      }
    }

    return false;
  }

  // =========================================================================
  // 2. HANG LUU HUYNH 26.2 (SULFUR CAVES: POTENT SULFUR & SULFUR SPIKE)
  // =========================================================================

  private static boolean tryRegenerateSulfurCaveFeature(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
    Block sulfurBlock = findBlockByNames("sulfur");
    Block potentSulfur = findBlockByNames("potent_sulfur");
    Block sulfurSpike = findBlockByNames("sulfur_spike", "sulfur_spikes");

    // 1. Bien da gan dung nham / luu huynh thanh Sulfur hoac Potent Sulfur
    if ((state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE) || state.is(Blocks.TUFF)) && hasCatalyst(level, pos)) {
      if (sulfurBlock != null) {
        Block target = (potentSulfur != null && random.nextFloat() < 0.25F) ? potentSulfur : sulfurBlock;
        level.setBlockAndUpdate(pos, target.defaultBlockState());
        playMineralParticles(level, pos);
        return true;
      }
    }

    // 2. Moc Sulfur Spike tren khoi Sulfur
    if (state.isAir() && sulfurBlock != null && sulfurSpike != null) {
      if (level.getBlockState(pos.above()).is(sulfurBlock)) {
        BlockState spike = sulfurSpike.defaultBlockState();
        if (spike.hasProperty(BlockStateProperties.VERTICAL_DIRECTION)) {
          spike = spike.setValue(BlockStateProperties.VERTICAL_DIRECTION, Direction.DOWN);
        }
        if (spike.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, spike);
          return true;
        }
      } else if (level.getBlockState(pos.below()).is(sulfurBlock)) {
        BlockState spike = sulfurSpike.defaultBlockState();
        if (spike.hasProperty(BlockStateProperties.VERTICAL_DIRECTION)) {
          spike = spike.setValue(BlockStateProperties.VERTICAL_DIRECTION, Direction.UP);
        }
        if (spike.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, spike);
          return true;
        }
      }
    }

    return false;
  }

  // =========================================================================
  // 3. HANG THACH NHU (DRIPSTONE GROWTH & MINERALIZATION)
  // =========================================================================

  private static void tryGrowAndMineralizeDripstone(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
    if (!state.hasProperty(BlockStateProperties.VERTICAL_DIRECTION)) return;
    if (state.getValue(BlockStateProperties.VERTICAL_DIRECTION) != Direction.DOWN) return;

    // Kiem tra co nguon nuoc phia tren dinh thach nhu khong
    BlockPos scanUp = pos.above();
    int length = 1;
    while (level.getBlockState(scanUp).is(Blocks.POINTED_DRIPSTONE) && length < 7) {
      scanUp = scanUp.above();
      length++;
    }
    boolean hasWaterAbove = level.getBlockState(scanUp.above()).getFluidState().is(FluidTags.WATER);
    if (!hasWaterAbove) return;

    // Moc dai them 1 dot xuong duoi neu la dinh nhon (TIP) va chieu dai < 5
    if (state.hasProperty(BlockStateProperties.SPELEOTHEM_THICKNESS)
            && state.getValue(BlockStateProperties.SPELEOTHEM_THICKNESS) == SpeleothemThickness.TIP
            && length < 5
            && level.getBlockState(pos.below()).isAir()) {
      BlockState newTip = Blocks.POINTED_DRIPSTONE.defaultBlockState()
              .setValue(BlockStateProperties.VERTICAL_DIRECTION, Direction.DOWN)
              .setValue(BlockStateProperties.SPELEOTHEM_THICKNESS, SpeleothemThickness.TIP);
      level.setBlockAndUpdate(pos.below(), newTip);
      return;
    }

    // Nho giot nuoc khoang hoa khoi da ben duoi thanh Quang Dong / Sat
    for (int drop = 1; drop <= 6; drop++) {
      BlockPos belowPos = pos.below(drop);
      BlockState belowState = level.getBlockState(belowPos);
      if (belowState.isAir()) continue;

      if ((belowState.is(Blocks.STONE) || belowState.is(Blocks.DEEPSLATE)) && random.nextFloat() < 0.30F) {
        boolean deep = belowState.is(Blocks.DEEPSLATE);
        BlockState ore = random.nextFloat() < 0.65F
                ? (deep ? Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState() : Blocks.COPPER_ORE.defaultBlockState())
                : (deep ? Blocks.DEEPSLATE_IRON_ORE.defaultBlockState() : Blocks.IRON_ORE.defaultBlockState());
        level.setBlockAndUpdate(belowPos, ore);
        playMineralParticles(level, belowPos);
      }
      break;
    }
  }

  // =========================================================================
  // 4. PHAN BO QUANG NUI CAO & TANG SAU + LOP BAO VE
  // =========================================================================

  private static BlockState pickMountainOre(RandomSource random) {
    int roll = random.nextInt(100);
    if (roll < 25) return Blocks.EMERALD_ORE.defaultBlockState();
    if (roll < 65) return Blocks.IRON_ORE.defaultBlockState();
    return Blocks.COAL_ORE.defaultBlockState();
  }

  private static BlockState pickOreByDepth(int y, boolean isDeepslate, RandomSource random) {
    int roll = random.nextInt(100);

    if (y <= -32) {
      if (roll < 10) return isDeepslate ? Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState() : Blocks.DIAMOND_ORE.defaultBlockState();
      if (roll < 30) return isDeepslate ? Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState() : Blocks.REDSTONE_ORE.defaultBlockState();
      if (roll < 50) return isDeepslate ? Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState() : Blocks.GOLD_ORE.defaultBlockState();
      if (roll < 68) return isDeepslate ? Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState() : Blocks.LAPIS_ORE.defaultBlockState();
      if (roll < 72) return isDeepslate ? Blocks.DEEPSLATE_EMERALD_ORE.defaultBlockState() : Blocks.EMERALD_ORE.defaultBlockState();
      return isDeepslate ? Blocks.DEEPSLATE_IRON_ORE.defaultBlockState() : Blocks.IRON_ORE.defaultBlockState();
    } else {
      if (roll < 40) return isDeepslate ? Blocks.DEEPSLATE_IRON_ORE.defaultBlockState() : Blocks.IRON_ORE.defaultBlockState();
      if (roll < 70) return isDeepslate ? Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState() : Blocks.COPPER_ORE.defaultBlockState();
      if (roll < 90) return isDeepslate ? Blocks.DEEPSLATE_COAL_ORE.defaultBlockState() : Blocks.COAL_ORE.defaultBlockState();
      return isDeepslate ? Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState() : Blocks.GOLD_ORE.defaultBlockState();
    }
  }

  private static boolean hasCatalyst(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.values()) {
      BlockState adjState = level.getBlockState(pos.relative(dir));
      if (adjState.getFluidState().is(FluidTags.LAVA)
              || adjState.getFluidState().is(FluidTags.WATER)
              || adjState.is(COMMON_ORES)) {
        return true;
      }
    }
    return false;
  }

  private static boolean hasExposedAirOrWater(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.values()) {
      BlockState adj = level.getBlockState(pos.relative(dir));
      if (adj.isAir() || adj.getFluidState().is(FluidTags.WATER)) {
        return true;
      }
    }
    return false;
  }

  private static Block findBlockByNames(String... names) {
    for (String name : names) {
      var opt = BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("minecraft", name));
      if (opt.isPresent()) return opt.get();
    }
    return null;
  }

  private static void playMineralParticles(ServerLevel level, BlockPos pos) {
    level.sendParticles(ParticleTypes.WAX_OFF,
            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
            4, 0.35, 0.35, 0.35, 0.02);
  }

  private static boolean isProtectedLocation(ServerLevel level, BlockPos pos, KyoRegenConfig.ConfigData cfg) {
    if (hasArtificialStructuresNearby(level, pos)) return true;
    return cfg.protectClaimedAreas && isInsidePlayerClaim(level, pos);
  }

  private static boolean hasArtificialStructuresNearby(ServerLevel level, BlockPos center) {
    for (BlockPos scan : BlockPos.betweenClosed(center.offset(-2, -2, -2), center.offset(2, 2, 2))) {
      BlockState st = level.getBlockState(scan);
      if (st.hasBlockEntity()
              || st.is(BlockTags.PLANKS)
              || st.is(BlockTags.LOGS)
              || st.is(BlockTags.STONE_BRICKS)
              || st.is(BlockTags.DOORS)
              || st.is(BlockTags.WALLS)
              || st.is(BlockTags.FENCES)
              || st.is(Blocks.COBBLESTONE)
              || st.is(Blocks.COBBLED_DEEPSLATE)
              || st.is(Blocks.TORCH)
              || st.is(Blocks.WALL_TORCH)
              || st.is(Blocks.LANTERN)
              || st.is(Blocks.SOUL_LANTERN)
              || st.is(Blocks.PISTON)
              || st.is(Blocks.STICKY_PISTON)
              || st.is(Blocks.REDSTONE_WIRE)
              || st.is(Blocks.HOPPER)
              || st.is(Blocks.GLASS)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isInsidePlayerClaim(ServerLevel level, BlockPos pos) {
    try {
      if (!claimReflectionChecked) {
        claimReflectionChecked = true;
        Class<?> stateClass = Class.forName("kyoclaim.data.KyoClaimState");
        getServerStateMethod = stateClass.getMethod("getServerState", MinecraftServer.class);
        for (Method m : stateClass.getMethods()) {
          if ((m.getName().equals("isClaimed") || m.getName().equals("getClaimAt"))
                  && m.getParameterCount() == 1
                  && m.getParameterTypes()[0] == BlockPos.class) {
            isClaimedMethod = m;
            break;
          }
        }
      }

      if (getServerStateMethod != null && isClaimedMethod != null) {
        Object state = getServerStateMethod.invoke(null, level.getServer());
        Object result = isClaimedMethod.invoke(state, pos);
        if (result instanceof Boolean b) return b;
        return result != null;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }
}