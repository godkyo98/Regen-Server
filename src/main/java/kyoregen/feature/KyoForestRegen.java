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
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.AzaleaBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class KyoForestRegen {

  private static final Map<ResourceKey<Level>, Map<BlockPos, Long>> PENDING_SAPLINGS = new ConcurrentHashMap<>();
  private static final Map<ResourceKey<Level>, Long> LAST_DAY_CYCLE = new ConcurrentHashMap<>();

  // Key quan xa Overworld
  private static final ResourceKey<Biome> LUSH_CAVES = biomeKey("lush_caves");
  private static final ResourceKey<Biome> BAMBOO_JUNGLE = biomeKey("bamboo_jungle");
  private static final ResourceKey<Biome> MANGROVE_SWAMP = biomeKey("mangrove_swamp");
  private static final ResourceKey<Biome> SWAMP = biomeKey("swamp");
  private static final ResourceKey<Biome> MUSHROOM_FIELDS = biomeKey("mushroom_fields");
  private static final ResourceKey<Biome> DARK_FOREST = biomeKey("dark_forest");
  private static final ResourceKey<Biome> DESERT = biomeKey("desert");
  private static final ResourceKey<Biome> MEADOW = biomeKey("meadow");
  private static final ResourceKey<Biome> CHERRY_GROVE = biomeKey("cherry_grove");
  private static final ResourceKey<Biome> DAPPLED_FOREST = biomeKey("dappled_forest");

  private static final TagKey<Biome> IS_TAIGA = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_taiga"));
  private static final TagKey<Biome> IS_BADLANDS = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_badlands"));
  private static final TagKey<Biome> IS_JUNGLE = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_jungle"));
  private static final TagKey<Biome> IS_BIRCH_FOREST = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_birch_forest"));
  private static final TagKey<Biome> IS_RIVER = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_river"));

  private static Block cachedShelfMushroomBlock = null;
  private static boolean shelfMushroomSearched = false;

  private static boolean claimReflectionChecked = false;
  private static Method getServerStateMethod = null;
  private static Method isClaimedMethod = null;

  public static void init() {
    ServerTickEvents.END_SERVER_TICK.register(server -> {
      KyoRegenConfig.ConfigData cfg = KyoRegenConfig.DATA;
      if (!cfg.enableForestRegen) return;

      for (ServerLevel level : server.getAllLevels()) {
        if (level.dimension() == ServerLevel.OVERWORLD) {
          tickForestAndBiomeRegen(level, cfg);
        }
      }
    });
  }

  private static void tickForestAndBiomeRegen(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    long gameTime = level.getGameTime();
    if (gameTime % 20L != 0) return;

    ResourceKey<Level> dimKey = level.dimension();
    Map<BlockPos, Long> plantedMap = PENDING_SAPLINGS.computeIfAbsent(dimKey, k -> new ConcurrentHashMap<>());

    // 1. Quet choi non, Azalea, Mang truc, Nam & Nam ke roi quanh nguoi choi
    List<ServerPlayer> players = level.players();
    if (!players.isEmpty()) {
      Set<ItemEntity> scannedItems = new HashSet<>();
      for (ServerPlayer player : players) {
        AABB scanBox = player.getBoundingBox().inflate(cfg.forestScanRadius);
        scannedItems.addAll(level.getEntitiesOfClass(ItemEntity.class, scanBox, ItemEntity::isAlive));
      }

      for (ItemEntity itemEntity : scannedItems) {
        if (itemEntity.isRemoved() || itemEntity.getAge() < cfg.saplingPlantDelayTicks) continue;

        ItemStack stack = itemEntity.getItem();
        if (stack.isEmpty()) continue;

        if (stack.is(Items.BAMBOO)) {
          handleDroppedBamboo(level, itemEntity, cfg);
        } else if (stack.is(Items.CACTUS)) {
          handleDroppedCactus(level, itemEntity, cfg);
        } else if (stack.is(Items.RED_MUSHROOM) || stack.is(Items.BROWN_MUSHROOM)) {
          handleDroppedMushroom(level, itemEntity, plantedMap, gameTime, cfg);
        } else if (isSaplingOrAzaleaItem(stack)) {
          handleDroppedSapling(level, itemEntity, plantedMap, gameTime, cfg);
        } else if (isShelfMushroomItem(stack)) {
          handleDroppedShelfMushroom(level, itemEntity);
        }
      }
    }

    // 2. Chu ky Binh Minh / Qua Dem -> Vuon cay, Azalea & Nam khong lo
    long currentDayCycle = gameTime / 24000L;
    long previousDayCycle = LAST_DAY_CYCLE.getOrDefault(dimKey, currentDayCycle);
    boolean newDawnArrived = currentDayCycle > previousDayCycle;
    if (newDawnArrived) {
      LAST_DAY_CYCLE.put(dimKey, currentDayCycle);
    }

    if (!plantedMap.isEmpty()) {
      processSaplingGrowth(level, plantedMap, gameTime, newDawnArrived, cfg);
    }

    // 3. Tai sinh thuc vat dac trung theo quan xa (Lush Caves, Bamboo, Swamp, Desert, Taiga, Meadow...)
    if (!players.isEmpty() && gameTime % 100L == 0) {
      tickBiomeFloraRegen(level, players, cfg);
    }
  }

  // =========================================================================
  // 1. XU LY CHOI NON, AZALEA, MANG TRUC, NAM & XUONG RONG ROI
  // =========================================================================

  private static void handleDroppedSapling(ServerLevel level, ItemEntity itemEntity, Map<BlockPos, Long> plantedMap, long gameTime, KyoRegenConfig.ConfigData cfg) {
    ItemStack stack = itemEntity.getItem();
    Block saplingBlock = resolveSaplingBlock(stack);
    if (saplingBlock == null) return;

    BlockPos dropPos = itemEntity.blockPosition();

    if (requires2x2Cluster(saplingBlock)) {
      tryPlant2x2Cluster(level, itemEntity, saplingBlock, dropPos, plantedMap, gameTime, cfg);
      return;
    }

    boolean allowShallowWater = isMangrovePropagule(saplingBlock);
    BlockPos plantPos = findSinglePlantSpot(level, dropPos, saplingBlock, allowShallowWater, cfg);
    if (plantPos != null) {
      BlockState plantState = saplingBlock.defaultBlockState();
      if (plantState.hasProperty(BlockStateProperties.WATERLOGGED)) {
        plantState = plantState.setValue(BlockStateProperties.WATERLOGGED, level.getBlockState(plantPos).is(Blocks.WATER));
      }
      level.setBlockAndUpdate(plantPos, plantState);
      plantedMap.put(plantPos.immutable(), gameTime);

      consumeOneItem(itemEntity, stack);
      playPlantEffects(level, plantPos);
    }
  }

  private static void handleDroppedBamboo(ServerLevel level, ItemEntity itemEntity, KyoRegenConfig.ConfigData cfg) {
    BlockPos center = itemEntity.blockPosition();
    for (BlockPos candidate : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
      if (isProtectedLocation(level, candidate, cfg)) continue;
      BlockState current = level.getBlockState(candidate);
      if (!current.isAir() && !current.canBeReplaced()) continue;
      if (!current.getFluidState().isEmpty()) continue;

      BlockState shootState = Blocks.BAMBOO_SAPLING.defaultBlockState();
      if (shootState.canSurvive(level, candidate)) {
        level.setBlockAndUpdate(candidate, shootState);
        consumeOneItem(itemEntity, itemEntity.getItem());
        playPlantEffects(level, candidate);
        return;
      }
    }
  }

  private static void handleDroppedCactus(ServerLevel level, ItemEntity itemEntity, KyoRegenConfig.ConfigData cfg) {
    BlockPos center = itemEntity.blockPosition();
    for (BlockPos candidate : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
      if (isProtectedLocation(level, candidate, cfg)) continue;
      if (!level.getBlockState(candidate).isAir()) continue;

      BlockState cactusState = Blocks.CACTUS.defaultBlockState();
      if (cactusState.canSurvive(level, candidate)) {
        level.setBlockAndUpdate(candidate, cactusState);
        consumeOneItem(itemEntity, itemEntity.getItem());
        playPlantEffects(level, candidate);
        return;
      }
    }
  }

  private static void handleDroppedMushroom(ServerLevel level, ItemEntity itemEntity, Map<BlockPos, Long> plantedMap, long gameTime, KyoRegenConfig.ConfigData cfg) {
    ItemStack stack = itemEntity.getItem();
    Block mushroomBlock = stack.is(Items.RED_MUSHROOM) ? Blocks.RED_MUSHROOM : Blocks.BROWN_MUSHROOM;
    BlockPos center = itemEntity.blockPosition();

    for (BlockPos candidate : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
      if (isProtectedLocation(level, candidate, cfg)) continue;
      if (!level.getBlockState(candidate).isAir()) continue;

      BlockState below = level.getBlockState(candidate.below());
      boolean richMushroomSoil = below.is(Blocks.MYCELIUM) || below.is(Blocks.PODZOL) || level.getRawBrightness(candidate, 0) <= 12;
      if (richMushroomSoil && mushroomBlock.defaultBlockState().canSurvive(level, candidate)) {
        level.setBlockAndUpdate(candidate, mushroomBlock.defaultBlockState());
        plantedMap.put(candidate.immutable(), gameTime);
        consumeOneItem(itemEntity, stack);
        playPlantEffects(level, candidate);
        return;
      }
    }
  }

  private static void tryPlant2x2Cluster(ServerLevel level, ItemEntity originEntity, Block saplingBlock, BlockPos center, Map<BlockPos, Long> plantedMap, long gameTime, KyoRegenConfig.ConfigData cfg) {
    AABB clusterSearch = originEntity.getBoundingBox().inflate(4.0D);
    List<ItemEntity> matchingEntities = level.getEntitiesOfClass(ItemEntity.class, clusterSearch,
            e -> e.isAlive() && !e.isRemoved() && resolveSaplingBlock(e.getItem()) == saplingBlock);

    int totalCount = 0;
    for (ItemEntity e : matchingEntities) {
      totalCount += e.getItem().getCount();
    }
    if (totalCount < 4) return;

    BlockPos baseSpot = find2x2PlantSpot(level, center, saplingBlock, cfg);
    if (baseSpot == null) return;

    BlockPos[] quad = new BlockPos[]{
            baseSpot,
            baseSpot.north(),
            baseSpot.west(),
            baseSpot.north().west()
    };

    for (BlockPos p : quad) {
      level.setBlockAndUpdate(p, saplingBlock.defaultBlockState());
      plantedMap.put(p.immutable(), gameTime);
    }

    int toConsume = 4;
    for (ItemEntity e : matchingEntities) {
      if (toConsume <= 0) break;
      ItemStack st = e.getItem();
      int take = Math.min(toConsume, st.getCount());
      st.shrink(take);
      toConsume -= take;
      if (st.isEmpty()) {
        e.discard();
      } else {
        e.setItem(st);
      }
    }

    playPlantEffects(level, baseSpot);
  }

  private static BlockPos findSinglePlantSpot(ServerLevel level, BlockPos center, Block saplingBlock, boolean allowShallowWater, KyoRegenConfig.ConfigData cfg) {
    for (BlockPos check : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, 1, 2))) {
      BlockState st = level.getBlockState(check);
      if (st.is(BlockTags.SAPLINGS) || st.getBlock() instanceof AzaleaBlock) {
        return null;
      }
    }

    for (BlockPos candidate : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
      if (!isProtectedLocation(level, candidate, cfg) && canPlantSaplingAt(level, candidate, saplingBlock, allowShallowWater)) {
        return candidate.immutable();
      }
    }
    return null;
  }

  private static BlockPos find2x2PlantSpot(ServerLevel level, BlockPos center, Block saplingBlock, KyoRegenConfig.ConfigData cfg) {
    for (int dx = -2; dx <= 2; dx++) {
      for (int dy = -1; dy <= 1; dy++) {
        for (int dz = -2; dz <= 2; dz++) {
          BlockPos pos = center.offset(dx, dy, dz);
          if (!isProtectedLocation(level, pos, cfg)
                  && canPlantSaplingAt(level, pos, saplingBlock, false)
                  && canPlantSaplingAt(level, pos.north(), saplingBlock, false)
                  && canPlantSaplingAt(level, pos.west(), saplingBlock, false)
                  && canPlantSaplingAt(level, pos.north().west(), saplingBlock, false)) {
            return pos.immutable();
          }
        }
      }
    }
    return null;
  }

  private static boolean canPlantSaplingAt(ServerLevel level, BlockPos pos, Block saplingBlock, boolean allowShallowWater) {
    BlockState current = level.getBlockState(pos);
    boolean isShallowWater = allowShallowWater && current.is(Blocks.WATER) && level.getBlockState(pos.above()).isAir();

    if (!isShallowWater) {
      if (!current.isAir() && !current.canBeReplaced()) return false;
      if (!current.getFluidState().isEmpty()) return false;
    }

    BlockState below = level.getBlockState(pos.below());
    boolean isSoil = below.is(BlockTags.DIRT)
            || below.is(Blocks.GRASS_BLOCK)
            || below.is(Blocks.PODZOL)
            || below.is(Blocks.COARSE_DIRT)
            || below.is(Blocks.ROOTED_DIRT)
            || below.is(Blocks.MUD)
            || below.is(Blocks.MOSS_BLOCK)
            || below.is(Blocks.CLAY);

    if (!isSoil) return false;

    BlockState testState = saplingBlock.defaultBlockState();
    if (testState.hasProperty(BlockStateProperties.WATERLOGGED)) {
      testState = testState.setValue(BlockStateProperties.WATERLOGGED, isShallowWater);
    }
    return testState.canSurvive(level, pos);
  }

  // =========================================================================
  // 2. TAI SINH THUC VAT DAC TRUNG THEO QUAN XA OVERWORLD
  // =========================================================================

  private static void tickBiomeFloraRegen(ServerLevel level, List<ServerPlayer> players, KyoRegenConfig.ConfigData cfg) {
    RandomSource random = level.getRandom();
    int radius = (int) Math.min(64, cfg.forestScanRadius);

    for (ServerPlayer player : players) {
      BlockPos center = player.blockPosition();

      for (int i = 0; i < cfg.biomeFloraAttemptsPerPlayer; i++) {
        int dx = random.nextInt(radius * 2 + 1) - radius;
        int dz = random.nextInt(radius * 2 + 1) - radius;
        int dy = random.nextInt(25) - 12;

        BlockPos pos = center.offset(dx, dy, dz);
        if (!level.hasChunkAt(pos)) continue;

        BlockState state = level.getBlockState(pos);
        Holder<Biome> biome = level.getBiome(pos);

        // A. Mang truc / Tre truc dang song -> Moc cao them (toi da 12 block)
        if (state.is(Blocks.BAMBOO_SAPLING) || state.is(Blocks.BAMBOO)) {
          if (random.nextDouble() <= cfg.biomeFloraRegenChance && !isProtectedLocation(level, pos, cfg)) {
            growBambooNaturally(level, pos);
          }
          continue;
        }

        // B. Hang Dong Tuoi Tot (Lush Caves): Azalea, Glow Berries, Moss, Dripleaf
        if (cfg.enableLushCaveRegen && biome.is(LUSH_CAVES)) {
          if (random.nextDouble() <= cfg.biomeFloraRegenChance && !isProtectedLocation(level, pos, cfg)) {
            regenerateLushCaveFlora(level, pos, state, random);
          }
          continue;
        }

        // C. Cac quan xa mat dat khac
        if (!state.isAir() && !state.is(Blocks.WATER)) continue;
        if (random.nextDouble() > cfg.biomeFloraRegenChance) continue;
        if (isProtectedLocation(level, pos, cfg)) continue;

        regenerateSurfaceBiomeFlora(level, pos, state, biome, random);
      }
    }
  }

  private static void growBambooNaturally(ServerLevel level, BlockPos pos) {
    BlockPos top = pos;
    int height = 1;
    while (level.getBlockState(top.above()).is(Blocks.BAMBOO) && height < 14) {
      top = top.above();
      height++;
    }
    while (level.getBlockState(pos.below()).is(Blocks.BAMBOO) && height < 14) {
      pos = pos.below();
      height++;
    }
    if (height >= 12) return;

    BlockPos growPos = top.above();
    if (!level.getBlockState(growPos).isAir()) return;

    if (level.getBlockState(top).is(Blocks.BAMBOO_SAPLING)) {
      level.setBlockAndUpdate(top, Blocks.BAMBOO.defaultBlockState());
    }
    level.setBlockAndUpdate(growPos, Blocks.BAMBOO.defaultBlockState());
  }

  private static void regenerateLushCaveFlora(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
    // 1. Tran hang (Cave Vines / Glow Berries)
    if (state.isAir() && level.getBlockState(pos.above()).isSolidRender() && random.nextFloat() < 0.35F) {
      BlockState vine = Blocks.CAVE_VINES.defaultBlockState();
      if (vine.hasProperty(BlockStateProperties.BERRIES)) {
        vine = vine.setValue(BlockStateProperties.BERRIES, random.nextBoolean());
      }
      if (vine.canSurvive(level, pos)) {
        level.setBlockAndUpdate(pos, vine);
        return;
      }
    }

    // 2. Day hang ngap nuoc (Small Dripleaf)
    if (state.is(Blocks.WATER) && level.getBlockState(pos.above()).isAir()) {
      BlockState smallDripleaf = Blocks.SMALL_DRIPLEAF.defaultBlockState();
      if (smallDripleaf.hasProperty(BlockStateProperties.WATERLOGGED)) {
        smallDripleaf = smallDripleaf.setValue(BlockStateProperties.WATERLOGGED, true);
      }
      if (smallDripleaf.canSurvive(level, pos)) {
        level.setBlockAndUpdate(pos, smallDripleaf);
        return;
      }
    }

    // 3. Nen reu / dat am (Azalea, Flowering Azalea, Moss Carpet)
    BlockState below = level.getBlockState(pos.below());
    if (state.isAir() && (below.is(Blocks.MOSS_BLOCK) || below.is(Blocks.CLAY) || below.is(BlockTags.DIRT))) {
      int pick = random.nextInt(10);
      BlockState flora = pick < 2 ? Blocks.FLOWERING_AZALEA.defaultBlockState()
              : (pick < 4 ? Blocks.AZALEA.defaultBlockState() : Blocks.MOSS_CARPET.defaultBlockState());
      if (flora.canSurvive(level, pos)) {
        level.setBlockAndUpdate(pos, flora);
      }
    }
  }

  private static void regenerateSurfaceBiomeFlora(ServerLevel level, BlockPos pos, BlockState state, Holder<Biome> biome, RandomSource random) {
    BlockState below = level.getBlockState(pos.below());

    // 1. Rung Truc (Bamboo Jungle & Jungle)
    if ((biome.is(BAMBOO_JUNGLE) || (biome.is(IS_JUNGLE) && random.nextFloat() < 0.25F)) && state.isAir()) {
      BlockState shoot = Blocks.BAMBOO_SAPLING.defaultBlockState();
      if (shoot.canSurvive(level, pos)) {
        level.setBlockAndUpdate(pos, shoot);
        return;
      }
    }

    // 2. Dam Lay & Rung Duoc & Ven Song -> Bui Dom Dom (Firefly Bush - 1.21.5)
    if (state.isAir() && (biome.is(SWAMP) || biome.is(MANGROVE_SWAMP) || biome.is(IS_BADLANDS) || biome.is(IS_RIVER))) {
      if (isNearWaterHorizontally(level, pos)) {
        Block fireflyBush = BuiltInRegistries.BLOCK
                .getOptional(Identifier.fromNamespaceAndPath("minecraft", "firefly_bush"))
                .orElse(null);
        if (fireflyBush != null && fireflyBush.defaultBlockState().canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, fireflyBush.defaultBlockState());
          return;
        }
      }
    }

    // 3. Sa Mac & Badlands -> Xuong Rong & Bui Kho
    if (state.isAir() && (biome.is(DESERT) || biome.is(IS_BADLANDS))) {
      if (below.is(Blocks.SAND) || below.is(Blocks.RED_SAND)) {
        BlockState desertPlant = random.nextFloat() < 0.45F
                ? Blocks.CACTUS.defaultBlockState()
                : Blocks.DEAD_BUSH.defaultBlockState();
        if (desertPlant.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, desertPlant);
          return;
        }
      }
    }

    // 4. Rung Taiga -> Bui Qua Mong Ngot (Sweet Berry Bush)
    if (state.isAir() && biome.is(IS_TAIGA) && below.is(Blocks.GRASS_BLOCK)) {
      BlockState berry = Blocks.SWEET_BERRY_BUSH.defaultBlockState();
      if (berry.hasProperty(BlockStateProperties.AGE_3)) {
        berry = berry.setValue(BlockStateProperties.AGE_3, 1 + random.nextInt(2));
      }
      if (berry.canSurvive(level, pos)) {
        level.setBlockAndUpdate(pos, berry);
        return;
      }
    }

    // 5. Dong Co, Rung Bach Duong, Rung Duong (26.3) & Anh Dao -> Hoa Dai, Red Shrub, Canh Hoa Hong
    if (state.isAir() && below.is(Blocks.GRASS_BLOCK)) {
      if (biome.is(CHERRY_GROVE)) {
        BlockState petals = Blocks.PINK_PETALS.defaultBlockState();
        if (petals.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, petals);
        }
      } else if (biome.is(DAPPLED_FOREST)) {
        BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("minecraft", "red_shrub"))
                .ifPresent(shrub -> {
                  if (shrub.defaultBlockState().canSurvive(level, pos)) {
                    level.setBlockAndUpdate(pos, shrub.defaultBlockState());
                  }
                });
      } else if (biome.is(MEADOW) || biome.is(IS_BIRCH_FOREST)) {
        BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("minecraft", "wildflowers"))
                .ifPresent(wf -> {
                  if (wf.defaultBlockState().canSurvive(level, pos)) {
                    level.setBlockAndUpdate(pos, wf.defaultBlockState());
                  }
                });
      }
    }

    // 6. Dao Nam & Rung Ram -> Nam do / Nam nau
    if (state.isAir() && (biome.is(MUSHROOM_FIELDS) || biome.is(DARK_FOREST))) {
      if (below.is(Blocks.MYCELIUM) || below.is(Blocks.PODZOL)) {
        BlockState shroom = random.nextBoolean() ? Blocks.RED_MUSHROOM.defaultBlockState() : Blocks.BROWN_MUSHROOM.defaultBlockState();
        if (shroom.canSurvive(level, pos)) {
          level.setBlockAndUpdate(pos, shroom);
        }
      }
    }
  }

  // =========================================================================
  // 3. NAM KE & VUON MINH LUC BINH MINH (SAPLING + AZALEA + MUSHROOM)
  // =========================================================================

  private static void handleDroppedShelfMushroom(ServerLevel level, ItemEntity itemEntity) {
    Block shelfBlock = getShelfMushroomBlock();
    if (shelfBlock == null) return;

    BlockPos center = itemEntity.blockPosition();
    for (BlockPos logPos : BlockPos.betweenClosed(center.offset(-4, -1, -4), center.offset(4, 3, 4))) {
      if (!level.getBlockState(logPos).is(BlockTags.LOGS)) continue;

      if (tryAttachShelfMushroomToLog(level, logPos, shelfBlock)) {
        consumeOneItem(itemEntity, itemEntity.getItem());
        level.sendParticles(ParticleTypes.COMPOSTER,
                logPos.getX() + 0.5, logPos.getY() + 0.5, logPos.getZ() + 0.5,
                6, 0.4, 0.4, 0.4, 0.05);
        return;
      }
    }
  }

  private static boolean tryAttachShelfMushroomToLog(ServerLevel level, BlockPos logPos, Block shelfBlock) {
    int existingMushrooms = 0;
    for (Direction dir : Direction.Plane.HORIZONTAL) {
      if (level.getBlockState(logPos.relative(dir)).is(shelfBlock)) {
        existingMushrooms++;
      }
    }
    if (existingMushrooms >= 2) return false;

    List<Direction> horizontalDirs = new ArrayList<>(List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST));
    Collections.shuffle(horizontalDirs);

    for (Direction outDir : horizontalDirs) {
      BlockPos attachPos = logPos.relative(outDir);
      if (!level.getBlockState(attachPos).isAir()) continue;

      BlockState mushroomState = orientShelfMushroomState(shelfBlock.defaultBlockState(), outDir);
      if (mushroomState.canSurvive(level, attachPos)) {
        level.setBlockAndUpdate(attachPos, mushroomState);
        return true;
      }
    }
    return false;
  }

  private static BlockState orientShelfMushroomState(BlockState state, Direction outwardFacing) {
    if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
      return state.setValue(BlockStateProperties.HORIZONTAL_FACING, outwardFacing);
    }
    if (state.hasProperty(BlockStateProperties.FACING)) {
      return state.setValue(BlockStateProperties.FACING, outwardFacing);
    }
    for (Property<?> prop : state.getProperties()) {
      if (prop.getValueClass() == Direction.class && prop.getPossibleValues().contains(outwardFacing)) {
        @SuppressWarnings("unchecked")
        Property<Direction> dirProp = (Property<Direction>) prop;
        return state.setValue(dirProp, outwardFacing);
      }
    }
    return state;
  }

  private static void processSaplingGrowth(ServerLevel level, Map<BlockPos, Long> plantedMap, long gameTime, boolean newDawnArrived, KyoRegenConfig.ConfigData cfg) {
    var it = plantedMap.entrySet().iterator();
    RandomSource random = level.getRandom();

    while (it.hasNext()) {
      var entry = it.next();
      BlockPos pos = entry.getKey();
      long plantedTime = entry.getValue();

      if (!newDawnArrived && (gameTime - plantedTime) < cfg.saplingMinGrowthTicks) {
        continue;
      }

      if (!level.hasChunkAt(pos)) continue;

      BlockState state = level.getBlockState(pos);
      Block block = state.getBlock();

      if (block instanceof SaplingBlock saplingBlock) {
        saplingBlock.advanceTree(level, pos, state, random);
        if (!(level.getBlockState(pos).getBlock() instanceof SaplingBlock)) {
          it.remove();
          if (random.nextDouble() < cfg.shelfMushroomSproutChance) {
            sproutNaturalShelfMushroomsOnTrunk(level, pos, random);
          }
        }
      } else if (block instanceof AzaleaBlock) {
        TreeGrower.AZALEA.growTree(level, level.getChunkSource().getGenerator(), pos, state, random);
        if (!(level.getBlockState(pos).getBlock() instanceof AzaleaBlock)) {
          it.remove();
        }
      } else if (block instanceof MushroomBlock mushroomBlock) {
        mushroomBlock.growMushroom(level, pos, state, random);
        if (!(level.getBlockState(pos).getBlock() instanceof MushroomBlock)) {
          it.remove();
        }
      } else {
        it.remove();
      }
    }
  }

  private static void sproutNaturalShelfMushroomsOnTrunk(ServerLevel level, BlockPos basePos, RandomSource random) {
    Block shelfBlock = getShelfMushroomBlock();
    if (shelfBlock == null) return;

    int checkHeight = 1 + random.nextInt(4);
    BlockPos trunkPos = basePos.above(checkHeight);
    if (level.getBlockState(trunkPos).is(BlockTags.LOGS)) {
      tryAttachShelfMushroomToLog(level, trunkPos, shelfBlock);
    }
  }

  // =========================================================================
  // 4. TIEN ICH & LOP BAO VE CONG TRINH / VUNG CLAIM
  // =========================================================================

  private static ResourceKey<Biome> biomeKey(String name) {
    return ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", name));
  }

  private static boolean isNearWaterHorizontally(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.Plane.HORIZONTAL) {
      if (level.getBlockState(pos.relative(dir)).getFluidState().is(FluidTags.WATER)
              || level.getBlockState(pos.below().relative(dir)).getFluidState().is(FluidTags.WATER)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isSaplingOrAzaleaItem(ItemStack stack) {
    if (stack.is(ItemTags.SAPLINGS)) return true;
    if (stack.getItem() instanceof BlockItem blockItem) {
      Block b = blockItem.getBlock();
      if (b instanceof SaplingBlock || b instanceof AzaleaBlock) return true;
    }
    String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    return path.endsWith("_sapling") || path.contains("poplar_sapling") || path.contains("mangrove_propagule");
  }

  private static Block resolveSaplingBlock(ItemStack stack) {
    if (stack.getItem() instanceof BlockItem blockItem) {
      Block block = blockItem.getBlock();
      if (block instanceof SaplingBlock || block instanceof AzaleaBlock || block.defaultBlockState().is(BlockTags.SAPLINGS)) {
        return block;
      }
    }
    Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
    if (itemId.getPath().contains("poplar")) {
      return BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath(itemId.getNamespace(), "poplar_sapling")).orElse(null);
    }
    return null;
  }

  private static boolean isMangrovePropagule(Block block) {
    return BuiltInRegistries.BLOCK.getKey(block).getPath().contains("mangrove_propagule");
  }

  private static boolean requires2x2Cluster(Block saplingBlock) {
    String path = BuiltInRegistries.BLOCK.getKey(saplingBlock).getPath();
    return path.contains("dark_oak") || path.contains("pale_oak");
  }

  private static boolean isShelfMushroomItem(ItemStack stack) {
    String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    return path.contains("shelf_mushroom");
  }

  private static Block getShelfMushroomBlock() {
    if (shelfMushroomSearched) return cachedShelfMushroomBlock;
    shelfMushroomSearched = true;

    cachedShelfMushroomBlock = BuiltInRegistries.BLOCK
            .getOptional(Identifier.fromNamespaceAndPath("minecraft", "shelf_mushroom"))
            .or(() -> BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("minecraft", "shelf_mushrooms")))
            .orElseGet(() -> {
              for (Identifier id : BuiltInRegistries.BLOCK.keySet()) {
                if (id.getPath().contains("shelf_mushroom")) {
                  return BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
                }
              }
              return null;
            });

    return cachedShelfMushroomBlock;
  }

  private static void consumeOneItem(ItemEntity entity, ItemStack stack) {
    stack.shrink(1);
    if (stack.isEmpty()) {
      entity.discard();
    } else {
      entity.setItem(stack);
    }
  }

  private static void playPlantEffects(ServerLevel level, BlockPos pos) {
    level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
            pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5,
            5, 0.25, 0.2, 0.25, 0.02);

    BuiltInRegistries.SOUND_EVENT
            .getOptional(Identifier.fromNamespaceAndPath("minecraft", "block.grass.place"))
            .ifPresent(sound -> level.playSound(null, pos, sound, SoundSource.BLOCKS, 0.6F, 1.2F));
  }

  private static boolean isProtectedLocation(ServerLevel level, BlockPos pos, KyoRegenConfig.ConfigData cfg) {
    if (hasArtificialStructuresNearby(level, pos)) return true;
    return cfg.protectClaimedAreas && isInsidePlayerClaim(level, pos);
  }

  private static boolean hasArtificialStructuresNearby(ServerLevel level, BlockPos center) {
    for (BlockPos scan : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, 2, 2))) {
      BlockState st = level.getBlockState(scan);
      if (st.hasBlockEntity()
              || st.is(BlockTags.PLANKS)
              || st.is(BlockTags.STONE_BRICKS)
              || st.is(BlockTags.DOORS)
              || st.is(BlockTags.WALLS)
              || st.is(BlockTags.FENCES)
              || st.is(Blocks.COBBLESTONE)
              || st.is(Blocks.GLASS)
              || st.is(Blocks.TORCH)
              || st.is(Blocks.LANTERN)
              || st.is(Blocks.FARMLAND)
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