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
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class KyoDimensionRegen {

  // Luu toa do nam Nether da cam re va moc gameTime luc trong
  private static final Map<ResourceKey<Level>, Map<BlockPos, Long>> PENDING_FUNGI = new ConcurrentHashMap<>();

  // Key quan xa Nether & The End
  private static final ResourceKey<Biome> CRIMSON_FOREST = biomeKey("crimson_forest");
  private static final ResourceKey<Biome> WARPED_FOREST = biomeKey("warped_forest");
  private static final ResourceKey<Biome> BASALT_DELTAS = biomeKey("basalt_deltas");
  private static final ResourceKey<Biome> END_HIGHLANDS = biomeKey("end_highlands");
  private static final ResourceKey<Biome> END_MIDLANDS = biomeKey("end_midlands");

  private static final ResourceKey<Feature> HUGE_CRIMSON_FUNGUS = ResourceKey.create(
          Registries.FEATURE,
          Identifier.fromNamespaceAndPath("minecraft", "crimson_fungus_planted")
  );
  private static final ResourceKey<Feature> HUGE_WARPED_FUNGUS = ResourceKey.create(
          Registries.FEATURE,
          Identifier.fromNamespaceAndPath("minecraft", "warped_fungus_planted")
  );

  private static boolean claimReflectionChecked = false;
  private static Method getServerStateMethod = null;
  private static Method isClaimedMethod = null;

  public static void init() {
    ServerTickEvents.END_SERVER_TICK.register(server -> {
      KyoRegenConfig.ConfigData cfg = KyoRegenConfig.DATA;
      if (!cfg.enableDimensionRegen) return;

      int tickCount = server.getTickCount();

      // 1. Quet vat pham roi & u mam nam khong lo Nether moi 1 giay
      if (tickCount % 20 == 0) {
        for (ServerLevel level : server.getAllLevels()) {
          if (level.dimension() == ServerLevel.NETHER) {
            tickDroppedNetherItems(level, cfg);
            processPendingNetherFungi(level, cfg);
          } else if (level.dimension() == ServerLevel.END) {
            tickDroppedEndItems(level, cfg);
          }
        }
      }

      // 2. Tai sinh dia chat & he sinh thai Nether / The End theo chu ky
      if (tickCount % Math.max(20, cfg.dimensionScanIntervalTicks) == 0) {
        for (ServerLevel level : server.getAllLevels()) {
          if (level.dimension() == ServerLevel.NETHER && cfg.enableNetherRegen) {
            tickNetherEnvironment(level, cfg);
          } else if (level.dimension() == ServerLevel.END && cfg.enableEndRegen) {
            tickEndEnvironment(level, cfg);
          }
        }
      }
    });
  }

  // =========================================================================
  // 1. XU LY VAT PHAM ROI TAI NETHER & THE END
  // =========================================================================

  private static void tickDroppedNetherItems(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    if (!cfg.enableNetherRegen) return;
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    long gameTime = level.getGameTime();
    Map<BlockPos, Long> fungiMap = PENDING_FUNGI.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>());

    Set<ItemEntity> scannedItems = new HashSet<>();
    for (ServerPlayer player : players) {
      AABB scanBox = player.getBoundingBox().inflate(cfg.dimensionScanRadius);
      scannedItems.addAll(level.getEntitiesOfClass(ItemEntity.class, scanBox, ItemEntity::isAlive));
    }

    for (ItemEntity itemEntity : scannedItems) {
      if (itemEntity.isRemoved() || itemEntity.getAge() < cfg.dimensionItemDelayTicks) continue;

      ItemStack stack = itemEntity.getItem();
      if (stack.isEmpty()) continue;

      BlockPos center = itemEntity.blockPosition();

      if (stack.is(Items.CRIMSON_FUNGUS) || stack.is(Items.WARPED_FUNGUS)) {
        Block fungusBlock = stack.is(Items.CRIMSON_FUNGUS) ? Blocks.CRIMSON_FUNGUS : Blocks.WARPED_FUNGUS;
        BlockPos plantPos = findValidPlantSpot(level, center, fungusBlock, cfg);
        if (plantPos != null) {
          level.setBlockAndUpdate(plantPos, fungusBlock.defaultBlockState());
          fungiMap.put(plantPos.immutable(), gameTime);
          consumeOneItem(itemEntity, stack);
          playNetherPlantEffects(level, plantPos);
        }
      } else if (stack.is(Items.TWISTING_VINES)) {
        BlockPos plantPos = findValidPlantSpot(level, center, Blocks.TWISTING_VINES, cfg);
        if (plantPos != null) {
          level.setBlockAndUpdate(plantPos, Blocks.TWISTING_VINES.defaultBlockState());
          consumeOneItem(itemEntity, stack);
          playNetherPlantEffects(level, plantPos);
        }
      } else if (stack.is(Items.WEEPING_VINES)) {
        BlockPos ceilingPos = findValidCeilingSpot(level, center, Blocks.WEEPING_VINES, cfg);
        if (ceilingPos != null) {
          level.setBlockAndUpdate(ceilingPos, Blocks.WEEPING_VINES.defaultBlockState());
          consumeOneItem(itemEntity, stack);
          playNetherPlantEffects(level, ceilingPos);
        }
      }
    }
  }

  private static void tickDroppedEndItems(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    if (!cfg.enableEndRegen) return;
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    Set<ItemEntity> scannedItems = new HashSet<>();
    for (ServerPlayer player : players) {
      AABB scanBox = player.getBoundingBox().inflate(cfg.dimensionScanRadius);
      scannedItems.addAll(level.getEntitiesOfClass(ItemEntity.class, scanBox, ItemEntity::isAlive));
    }

    for (ItemEntity itemEntity : scannedItems) {
      if (itemEntity.isRemoved() || itemEntity.getAge() < cfg.dimensionItemDelayTicks) continue;

      ItemStack stack = itemEntity.getItem();
      if (!stack.is(Items.CHORUS_FLOWER)) continue;

      BlockPos center = itemEntity.blockPosition();
      BlockPos plantPos = findValidPlantSpot(level, center, Blocks.CHORUS_FLOWER, cfg);
      if (plantPos != null && level.getBlockState(plantPos.below()).is(Blocks.END_STONE)) {
        level.setBlockAndUpdate(plantPos, Blocks.CHORUS_FLOWER.defaultBlockState());
        consumeOneItem(itemEntity, stack);
        level.sendParticles(ParticleTypes.PORTAL,
                plantPos.getX() + 0.5, plantPos.getY() + 0.5, plantPos.getZ() + 0.5,
                8, 0.25, 0.25, 0.25, 0.02);
      }
    }
  }

  private static void processPendingNetherFungi(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    Map<BlockPos, Long> fungiMap = PENDING_FUNGI.get(level.dimension());
    if (fungiMap == null || fungiMap.isEmpty()) return;

    long gameTime = level.getGameTime();
    RandomSource random = level.getRandom();
    var it = fungiMap.entrySet().iterator();

    while (it.hasNext()) {
      var entry = it.next();
      BlockPos pos = entry.getKey();
      long plantedTime = entry.getValue();

      if ((gameTime - plantedTime) < cfg.netherFungusGrowthTicks) continue;
      if (!level.hasChunkAt(pos)) continue;

      BlockState state = level.getBlockState(pos);
      boolean isCrimson = state.is(Blocks.CRIMSON_FUNGUS);
      boolean isWarped = state.is(Blocks.WARPED_FUNGUS);

      if (!isCrimson && !isWarped) {
        it.remove();
        continue;
      }

      it.remove();
      growHugeNetherFungus(level, pos, isCrimson, random);
    }
  }

  private static void growHugeNetherFungus(ServerLevel level, BlockPos pos, boolean isCrimson, RandomSource random) {
    ResourceKey<Feature> featureKey = isCrimson ? HUGE_CRIMSON_FUNGUS : HUGE_WARPED_FUNGUS;
    level.registryAccess()
            .lookupOrThrow(Registries.FEATURE)
            .get(featureKey)
            .ifPresent(holder -> holder.value().place(level, level.getChunkSource().getGenerator(), random, pos));
  }

  // =========================================================================
  // 2. QUET MOI TRUONG & DIA CHAT DIA NGUC (THE NETHER)
  // =========================================================================

  private static void tickNetherEnvironment(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    RandomSource random = level.getRandom();
    int minY = level.getMinY() + 5;
    int maxY = level.getMaxY() - 5;

    for (ServerPlayer player : players) {
      BlockPos center = player.blockPosition();

      for (int attempt = 0; attempt < cfg.dimensionAttemptsPerPlayer; attempt++) {
        int dx = random.nextInt(cfg.dimensionScanRadius * 2 + 1) - cfg.dimensionScanRadius;
        int dz = random.nextInt(cfg.dimensionScanRadius * 2 + 1) - cfg.dimensionScanRadius;

        // 35% quet tang sau (Y = 8..22) cho Ancient Debris / Quartz, 65% quet quanh nguoi choi
        int targetY;
        if (random.nextFloat() < 0.35F) {
          targetY = 8 + random.nextInt(15);
        } else {
          int dy = random.nextInt(37) - 18;
          targetY = Math.max(minY, Math.min(maxY, center.getY() + dy));
        }

        BlockPos candidate = new BlockPos(center.getX() + dx, targetY, center.getZ() + dz);
        if (!level.hasChunkAt(candidate)) continue;

        processNetherCandidate(level, candidate, random, cfg);
      }
    }
  }

  private static void processNetherCandidate(ServerLevel level, BlockPos pos, RandomSource random, KyoRegenConfig.ConfigData cfg) {
    BlockState state = level.getBlockState(pos);
    Holder<Biome> biome = level.getBiome(pos);

    // 1. Thuc day day leo dia nguc dang song moc dai them
    if (state.is(Blocks.WEEPING_VINES) || state.is(Blocks.TWISTING_VINES)) {
      if (random.nextDouble() <= cfg.netherFloraChance && !isProtectedLocation(level, pos, cfg)) {
        state.randomTick(level, pos, random);
      }
      return;
    }

    // 2. Netherrack -> Phu lai Nylium hoac tai sinh quang Dia Nguc
    if (state.is(Blocks.NETHERRACK) || state.is(Blocks.BLACKSTONE)) {
      if (isProtectedLocation(level, pos, cfg)) return;

      // A. Phu lai Crimson / Warped Nylium khi lo ra khong khi va nam canh Nylium
      if (state.is(Blocks.NETHERRACK) && level.getBlockState(pos.above()).isAir()) {
        if (random.nextDouble() <= cfg.netherFloraChance) {
          Block adjacentNylium = findAdjacentNylium(level, pos);
          if (adjacentNylium != null) {
            level.setBlockAndUpdate(pos, adjacentNylium.defaultBlockState());
            playNetherPlantEffects(level, pos.above());
            return;
          }
        }
      }

      // B. Tai sinh quang Dia Nguc (Quartz, Nether Gold, va Ancient Debris cuc hiem o Y = 8..22)
      if (random.nextDouble() <= cfg.netherOreChance && hasNetherCatalyst(level, pos)) {
        int y = pos.getY();
        if (y >= 8 && y <= 22 && isCompletelyBuried(level, pos) && random.nextDouble() <= cfg.ancientDebrisChance) {
          level.setBlockAndUpdate(pos, Blocks.ANCIENT_DEBRIS.defaultBlockState());
          level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6, 0.35, 0.35, 0.35, 0.01);
          return;
        }

        if (state.is(Blocks.NETHERRACK)) {
          BlockState ore = random.nextFloat() < 0.65F
                  ? Blocks.NETHER_QUARTZ_ORE.defaultBlockState()
                  : Blocks.NETHER_GOLD_ORE.defaultBlockState();
          level.setBlockAndUpdate(pos, ore);
          level.sendParticles(ParticleTypes.WAX_OFF, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.02);
        }
      }
      return;
    }

    // 3. Khong khi trong trong rung Nether / Basalt Deltas -> Moc tham thuc vat & cot da
    if (!state.isAir()) return;
    if (random.nextDouble() > cfg.netherFloraChance) return;
    if (isProtectedLocation(level, pos, cfg)) return;

    BlockState below = level.getBlockState(pos.below());
    BlockState above = level.getBlockState(pos.above());

    // Rung Do Tham (Crimson Forest)
    if (biome.is(CRIMSON_FOREST)) {
      if (below.is(Blocks.CRIMSON_NYLIUM)) {
        int roll = random.nextInt(10);
        BlockState flora = roll < 2 ? Blocks.CRIMSON_FUNGUS.defaultBlockState() : Blocks.CRIMSON_ROOTS.defaultBlockState();
        if (flora.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, flora);
          if (flora.is(Blocks.CRIMSON_FUNGUS)) {
            PENDING_FUNGI.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>())
                    .put(pos.immutable(), level.getGameTime());
          }
          return;
        }
      }
      if ((above.is(Blocks.NETHER_WART_BLOCK) || above.is(Blocks.CRIMSON_NYLIUM)) && random.nextFloat() < 0.35F) {
        if (Blocks.WEEPING_VINES.defaultBlockState().canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, Blocks.WEEPING_VINES.defaultBlockState());
          return;
        }
      }
      if (above.is(Blocks.NETHER_WART_BLOCK) && random.nextFloat() < 0.08F) {
        level.setBlockAndUpdate(pos, Blocks.SHROOMLIGHT.defaultBlockState());
        return;
      }
    }

    // Rung Ky Di (Warped Forest)
    if (biome.is(WARPED_FOREST)) {
      if (below.is(Blocks.WARPED_NYLIUM)) {
        int roll = random.nextInt(12);
        BlockState flora;
        if (roll < 2) {
          flora = Blocks.WARPED_FUNGUS.defaultBlockState();
        } else if (roll < 5) {
          flora = Blocks.TWISTING_VINES.defaultBlockState();
        } else if (roll < 9) {
          flora = Blocks.WARPED_ROOTS.defaultBlockState();
        } else {
          flora = Blocks.NETHER_SPROUTS.defaultBlockState();
        }

        if (flora.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, flora);
          if (flora.is(Blocks.WARPED_FUNGUS)) {
            PENDING_FUNGI.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>())
                    .put(pos.immutable(), level.getGameTime());
          }
          return;
        }
      }
      if (above.is(Blocks.WARPED_WART_BLOCK) && random.nextFloat() < 0.08F) {
        level.setBlockAndUpdate(pos, Blocks.SHROOMLIGHT.defaultBlockState());
        return;
      }
    }

    // Dong Bang Da Bazan (Basalt Deltas)
    if (biome.is(BASALT_DELTAS) && (below.is(Blocks.BASALT) || below.is(Blocks.BLACKSTONE) || below.is(Blocks.MAGMA_BLOCK))) {
      if (hasNearbyLavaOrMagma(level, pos) && random.nextFloat() < 0.35F) {
        BlockState col = random.nextFloat() < 0.70F ? Blocks.BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
        level.setBlockAndUpdate(pos, col);
      }
    }
  }

  // =========================================================================
  // 3. QUET MOI TRUONG VUNG DAT KET THUC (THE END - CHORUS PLANT)
  // =========================================================================

  private static void tickEndEnvironment(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    RandomSource random = level.getRandom();
    int minY = Math.max(level.getMinY() + 10, 30);
    int maxY = level.getMaxY() - 10;

    for (ServerPlayer player : players) {
      BlockPos center = player.blockPosition();

      for (int attempt = 0; attempt < cfg.dimensionAttemptsPerPlayer; attempt++) {
        int dx = random.nextInt(cfg.dimensionScanRadius * 2 + 1) - cfg.dimensionScanRadius;
        int dz = random.nextInt(cfg.dimensionScanRadius * 2 + 1) - cfg.dimensionScanRadius;
        int dy = random.nextInt(33) - 16;

        int targetY = Math.max(minY, Math.min(maxY, center.getY() + dy));
        BlockPos pos = new BlockPos(center.getX() + dx, targetY, center.getZ() + dz);
        if (!level.hasChunkAt(pos)) continue;

        BlockState state = level.getBlockState(pos);

        // 1. Thuc day Hoa Diep Khuc (Chorus Flower) dang song moc nhanh & ra hoa moi
        if (state.is(Blocks.CHORUS_FLOWER)) {
          if (state.hasProperty(BlockStateProperties.AGE_5) && state.getValue(BlockStateProperties.AGE_5) < 5) {
            if (random.nextDouble() <= cfg.endChorusChance && !isProtectedLocation(level, pos, cfg)) {
              state.randomTick(level, pos, random);
            }
          }
          continue;
        }

        // 2. Nay mam cay Diep Khuc moi tren dao End Highlands / End Midlands
        if (state.isAir() && level.getBlockState(pos.below()).is(Blocks.END_STONE)) {
          Holder<Biome> biome = level.getBiome(pos);
          if (!biome.is(END_HIGHLANDS) && !biome.is(END_MIDLANDS)) continue;
          if (random.nextDouble() > cfg.endChorusChance * 0.45) continue;
          if (isProtectedLocation(level, pos, cfg)) continue;

          if (canSproutNewChorusAt(level, pos)) {
            level.setBlockAndUpdate(pos, Blocks.CHORUS_FLOWER.defaultBlockState());
            level.sendParticles(ParticleTypes.PORTAL,
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    6, 0.25, 0.25, 0.25, 0.02);
          }
        }
      }
    }
  }

  private static boolean canSproutNewChorusAt(ServerLevel level, BlockPos pos) {
    // Giu khoang cach toi thieu 4 block giua cac goc Chorus de cay co khong gian phan nhanh
    for (BlockPos scan : BlockPos.betweenClosed(pos.offset(-4, -2, -4), pos.offset(4, 3, 4))) {
      BlockState st = level.getBlockState(scan);
      if (st.is(Blocks.CHORUS_PLANT) || st.is(Blocks.CHORUS_FLOWER)) {
        return false;
      }
    }
    return Blocks.CHORUS_FLOWER.defaultBlockState().canSurvive(level, pos);
  }

  // =========================================================================
  // 4. TIEN ICH & LOP BAO VE CONG TRINH / VUNG CLAIM
  // =========================================================================

  private static ResourceKey<Biome> biomeKey(String name) {
    return ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", name));
  }

  private static BlockPos findValidPlantSpot(ServerLevel level, BlockPos center, Block block, KyoRegenConfig.ConfigData cfg) {
    for (BlockPos candidate : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
      if (isProtectedLocation(level, candidate, cfg)) continue;
      if (!level.getBlockState(candidate).isAir()) continue;
      if (block.defaultBlockState().canSurvive(level, candidate)) {
        return candidate.immutable();
      }
    }
    return null;
  }

  private static BlockPos findValidCeilingSpot(ServerLevel level, BlockPos center, Block block, KyoRegenConfig.ConfigData cfg) {
    for (BlockPos candidate : BlockPos.betweenClosed(center.offset(-2, 0, -2), center.offset(2, 4, 2))) {
      if (isProtectedLocation(level, candidate, cfg)) continue;
      if (!level.getBlockState(candidate).isAir()) continue;
      if (block.defaultBlockState().canSurvive(level, candidate)) {
        return candidate.immutable();
      }
    }
    return null;
  }

  private static Block findAdjacentNylium(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.Plane.HORIZONTAL) {
      for (int dy = -1; dy <= 1; dy++) {
        BlockState adj = level.getBlockState(pos.relative(dir).above(dy));
        if (adj.is(Blocks.CRIMSON_NYLIUM)) return Blocks.CRIMSON_NYLIUM;
        if (adj.is(Blocks.WARPED_NYLIUM)) return Blocks.WARPED_NYLIUM;
      }
    }
    return null;
  }

  private static boolean hasNetherCatalyst(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.values()) {
      BlockState adj = level.getBlockState(pos.relative(dir));
      if (adj.getFluidState().is(FluidTags.LAVA)
              || adj.is(Blocks.MAGMA_BLOCK)
              || adj.is(Blocks.NETHER_QUARTZ_ORE)
              || adj.is(Blocks.NETHER_GOLD_ORE)
              || adj.is(Blocks.ANCIENT_DEBRIS)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isCompletelyBuried(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.values()) {
      BlockState adj = level.getBlockState(pos.relative(dir));
      if (adj.isAir() || !adj.isSolidRender()) {
        return false;
      }
    }
    return true;
  }

  private static boolean hasNearbyLavaOrMagma(ServerLevel level, BlockPos pos) {
    for (BlockPos scan : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 1, 2))) {
      BlockState st = level.getBlockState(scan);
      if (st.getFluidState().is(FluidTags.LAVA) || st.is(Blocks.MAGMA_BLOCK)) {
        return true;
      }
    }
    return false;
  }

  private static void consumeOneItem(ItemEntity entity, ItemStack stack) {
    stack.shrink(1);
    if (stack.isEmpty()) {
      entity.discard();
    } else {
      entity.setItem(stack);
    }
  }

  private static void playNetherPlantEffects(ServerLevel level, BlockPos pos) {
    level.sendParticles(ParticleTypes.CRIMSON_SPORE,
            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
            6, 0.3, 0.3, 0.3, 0.02);
    BuiltInRegistries.SOUND_EVENT
            .getOptional(Identifier.fromNamespaceAndPath("minecraft", "block.nylium.place"))
            .ifPresent(sound -> level.playSound(null, pos, sound, SoundSource.BLOCKS, 0.5F, 1.1F));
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
              || st.is(BlockTags.STONE_BRICKS)
              || st.is(BlockTags.DOORS)
              || st.is(BlockTags.WALLS)
              || st.is(BlockTags.FENCES)
              || st.is(BlockTags.RAILS)
              || st.is(Blocks.NETHER_BRICKS)
              || st.is(Blocks.RED_NETHER_BRICKS)
              || st.is(Blocks.POLISHED_BLACKSTONE_BRICKS)
              || st.is(Blocks.END_STONE_BRICKS)
              || st.is(Blocks.PURPUR_BLOCK)
              || st.is(Blocks.PURPUR_PILLAR)
              || st.is(Blocks.OBSIDIAN)
              || st.is(Blocks.CRYING_OBSIDIAN)
              || st.is(Blocks.NETHER_PORTAL)
              || st.is(Blocks.RESPAWN_ANCHOR)
              || st.is(Blocks.COBBLESTONE)
              || st.is(Blocks.GLASS)
              || st.is(Blocks.TORCH)
              || st.is(Blocks.SOUL_TORCH)
              || st.is(Blocks.LANTERN)
              || st.is(Blocks.SOUL_LANTERN)
              || st.is(Blocks.REDSTONE_WIRE)
              || st.is(Blocks.PISTON)) {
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