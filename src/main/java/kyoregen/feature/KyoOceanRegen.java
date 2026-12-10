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
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.BaseCoralPlantTypeBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.TallSeagrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Method;
import java.util.*;

public class KyoOceanRegen {

  private static final ResourceKey<Biome> WARM_OCEAN_KEY = biomeKey("warm_ocean");
  private static final ResourceKey<Biome> FROZEN_OCEAN_KEY = biomeKey("frozen_ocean");
  private static final ResourceKey<Biome> DEEP_FROZEN_OCEAN_KEY = biomeKey("deep_frozen_ocean");
  private static final ResourceKey<Biome> FROZEN_RIVER_KEY = biomeKey("frozen_river");

  private static final TagKey<Biome> IS_OCEAN_TAG = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_ocean"));
  private static final TagKey<Biome> IS_RIVER_TAG = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", "is_river"));

  private static final List<String> CORAL_SPECIES = List.of(
          "tube_coral",
          "brain_coral",
          "bubble_coral",
          "fire_coral",
          "horn_coral"
  );

  private static boolean claimReflectionChecked = false;
  private static Method getServerStateMethod = null;
  private static Method isClaimedMethod = null;

  public static void init() {
    ServerTickEvents.END_SERVER_TICK.register(server -> {
      KyoRegenConfig.ConfigData cfg = KyoRegenConfig.DATA;
      if (!cfg.enableOceanRegen) return;

      int tickCount = server.getTickCount();
      if (tickCount % 20 == 0) {
        for (ServerLevel level : server.getAllLevels()) {
          if (level.dimension() == ServerLevel.OVERWORLD) {
            tickDroppedOceanFlora(level, cfg);
          }
        }
      }

      if (tickCount % Math.max(20, cfg.oceanScanIntervalTicks) == 0) {
        for (ServerLevel level : server.getAllLevels()) {
          if (level.dimension() == ServerLevel.OVERWORLD) {
            tickOceanEnvironment(level, cfg);
          }
        }
      }
    });
  }

  private static void tickDroppedOceanFlora(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    Set<ItemEntity> scannedItems = new HashSet<>();
    for (ServerPlayer player : players) {
      AABB scanBox = player.getBoundingBox().inflate(cfg.oceanScanRadius);
      scannedItems.addAll(level.getEntitiesOfClass(ItemEntity.class, scanBox, ItemEntity::isAlive));
    }

    RandomSource random = level.getRandom();
    for (ItemEntity itemEntity : scannedItems) {
      if (itemEntity.isRemoved() || itemEntity.getAge() < cfg.oceanItemDelayTicks) continue;

      ItemStack stack = itemEntity.getItem();
      if (stack.isEmpty()) continue;

      BlockPos pos = itemEntity.blockPosition();
      if (!level.getBlockState(pos).is(Blocks.WATER)) continue;

      if (stack.is(Items.KELP)) {
        if (tryPlantKelpAt(level, pos, random, cfg)) {
          consumeOneItem(itemEntity, stack);
        }
      } else if (isLivingCoralItem(stack)) {
        if (tryPlantDroppedCoralAt(level, pos, stack, cfg)) {
          consumeOneItem(itemEntity, stack);
        }
      }
    }
  }

  private static boolean tryPlantDroppedCoralAt(ServerLevel level, BlockPos pos, ItemStack stack, KyoRegenConfig.ConfigData cfg) {
    if (!(stack.getItem() instanceof BlockItem blockItem)) return false;
    Block block = blockItem.getBlock();
    if (!(block instanceof BaseCoralPlantTypeBlock)) return false;
    if (block.defaultBlockState().is(BlockTags.WALL_CORALS)) return false;

    if (isProtectedLocation(level, pos, cfg)) return false;

    BlockState coralState = prepareWaterloggedState(block.defaultBlockState());
    if (!coralState.canSurvive(level, pos)) return false;

    level.setBlockAndUpdate(pos, coralState);
    playWaterPlantEffects(level, pos);
    return true;
  }

  private static void tickOceanEnvironment(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    RandomSource random = level.getRandom();
    int seaLevel = level.getSeaLevel();
    int minOceanY = Math.max(level.getMinY() + 10, seaLevel - 48);

    for (ServerPlayer player : players) {
      BlockPos center = player.blockPosition();

      for (int attempt = 0; attempt < cfg.oceanAttemptsPerPlayer; attempt++) {
        int dx = random.nextInt(cfg.oceanScanRadius * 2 + 1) - cfg.oceanScanRadius;
        int dz = random.nextInt(cfg.oceanScanRadius * 2 + 1) - cfg.oceanScanRadius;
        int dy = random.nextInt(33) - 20;

        int targetY = Math.max(minOceanY, Math.min(seaLevel + 4, center.getY() + dy));
        BlockPos candidate = new BlockPos(center.getX() + dx, targetY, center.getZ() + dz);

        if (!level.hasChunkAt(candidate)) continue;

        processOceanCandidate(level, candidate, seaLevel, random, cfg);
      }
    }
  }

  private static void processOceanCandidate(ServerLevel level, BlockPos pos, int seaLevel, RandomSource random, KyoRegenConfig.ConfigData cfg) {
    BlockState state = level.getBlockState(pos);
    Holder<Biome> biome = level.getBiome(pos);
    boolean isFrozenWater = biome.is(FROZEN_OCEAN_KEY) || biome.is(DEEP_FROZEN_OCEAN_KEY) || biome.is(FROZEN_RIVER_KEY);

    // 0. Dai Duong Dong Bang (Frozen Ocean / Frozen River): Phuc hoi mat bang & tang bang troi
    if (cfg.enableFrozenOceanRegen && isFrozenWater) {
      if (state.is(Blocks.WATER) && pos.getY() == seaLevel - 1 && level.getBlockState(pos.above()).isAir()) {
        if (random.nextDouble() <= cfg.frozenOceanIceChance && hasAdjacentIceOrSolid(level, pos)) {
          if (isProtectedLocation(level, pos, cfg)) return;
          level.setBlockAndUpdate(pos, Blocks.ICE.defaultBlockState());
          level.sendParticles(ParticleTypes.SNOWFLAKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 4, 0.3, 0.1, 0.3, 0.01);
          return;
        }
      } else if (state.is(Blocks.WATER) && pos.getY() < seaLevel - 1) {
        if (random.nextDouble() <= cfg.frozenOceanIceChance * 0.6 && hasAdjacentGlacierIce(level, pos)) {
          if (isProtectedLocation(level, pos, cfg)) return;
          BlockState glacier = random.nextFloat() < 0.20F ? Blocks.BLUE_ICE.defaultBlockState() : Blocks.PACKED_ICE.defaultBlockState();
          level.setBlockAndUpdate(pos, glacier);
          return;
        }
      }
    }

    // Nhanh A: Khoi san ho chet -> Hoi sinh thanh san ho song
    if (isDeadCoralBlock(state.getBlock())) {
      if (random.nextDouble() <= cfg.coralReviveChance && isSubmerged(level, pos)) {
        if (isProtectedLocation(level, pos, cfg)) return;
        reviveDeadCoralBlock(level, pos, state.getBlock());
      }
      return;
    }

    // Nhanh B: Khoi san ho song -> Nay mam san ho bui / quat san ho xung quanh
    if (state.is(BlockTags.CORAL_BLOCKS)) {
      if (random.nextDouble() <= cfg.coralSproutChance && isSubmerged(level, pos)) {
        if (isProtectedLocation(level, pos, cfg)) return;
        sproutCoralFromBlock(level, pos, state.getBlock(), random);
      }
      return;
    }

    // Nhanh C: Ngon tao be dang song -> Vuon cao them 1 dot
    if (state.is(Blocks.KELP)) {
      if (random.nextDouble() <= cfg.kelpGrowChance) {
        if (isProtectedLocation(level, pos, cfg)) return;
        growExistingKelpTip(level, pos, state);
      }
      return;
    }

    // Nhanh D: Khoi nuoc trong tren day bien -> Vo hoa san ho hoac moc co bien / tao be
    if (state.is(Blocks.WATER) && pos.getY() < seaLevel - 1) {
      BlockPos belowPos = pos.below();
      BlockState belowState = level.getBlockState(belowPos);
      if (!belowState.isSolidRender()) return;

      boolean isWarmOcean = biome.is(WARM_OCEAN_KEY);
      boolean isOceanOrRiver = biome.is(IS_OCEAN_TAG) || biome.is(IS_RIVER_TAG);

      Block adjacentCoral = findAdjacentLivingCoralBlock(level, pos);
      if ((isWarmOcean || adjacentCoral != null) && pos.getY() <= seaLevel - 3) {
        if (random.nextDouble() <= cfg.coralCalcifyChance && canExpandCoralReefAt(level, pos)) {
          if (isProtectedLocation(level, pos, cfg)) return;
          Block coralToPlace = adjacentCoral != null ? adjacentCoral : pickRandomLivingCoralBlock(random);
          if (coralToPlace != null) {
            level.setBlockAndUpdate(pos, coralToPlace.defaultBlockState());
            playCoralParticles(level, pos);
            return;
          }
        }
      }

      if (isOceanOrRiver && random.nextDouble() <= cfg.kelpSeagrassChance) {
        if (isProtectedLocation(level, pos, cfg)) return;

        boolean isOcean = biome.is(IS_OCEAN_TAG);
        int waterDepthAbove = countWaterBlocksAbove(level, pos, 6);

        if (isOcean && waterDepthAbove >= 4 && random.nextFloat() < 0.40F) {
          tryPlantKelpAt(level, pos, random, cfg);
        } else {
          tryPlantSeagrassAt(level, pos, waterDepthAbove >= 2, random);
        }
      }
    }
  }

  private static boolean hasAdjacentIceOrSolid(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.Plane.HORIZONTAL) {
      BlockState adj = level.getBlockState(pos.relative(dir));
      if (adj.is(Blocks.ICE) || adj.is(Blocks.PACKED_ICE) || adj.is(Blocks.BLUE_ICE) || adj.isSolidRender()) {
        return true;
      }
    }
    return false;
  }

  private static boolean hasAdjacentGlacierIce(ServerLevel level, BlockPos pos) {
    int glacierNeighbors = 0;
    for (Direction dir : Direction.values()) {
      BlockState adj = level.getBlockState(pos.relative(dir));
      if (adj.is(Blocks.PACKED_ICE) || adj.is(Blocks.BLUE_ICE)) {
        glacierNeighbors++;
      }
    }
    return glacierNeighbors >= 1 && glacierNeighbors <= 3;
  }

  private static void reviveDeadCoralBlock(ServerLevel level, BlockPos pos, Block deadBlock) {
    Identifier id = BuiltInRegistries.BLOCK.getKey(deadBlock);
    String path = id.getPath();
    if (!path.startsWith("dead_")) return;

    String livingPath = path.substring("dead_".length());
    BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), livingPath))
            .ifPresent(livingBlock -> {
              level.setBlockAndUpdate(pos, livingBlock.defaultBlockState());
              playCoralParticles(level, pos);
            });
  }

  private static void sproutCoralFromBlock(ServerLevel level, BlockPos coralBlockPos, Block coralBlock, RandomSource random) {
    Identifier id = BuiltInRegistries.BLOCK.getKey(coralBlock);
    String blockPath = id.getPath();
    if (!blockPath.endsWith("_coral_block")) return;

    String baseSpecies = blockPath.substring(0, blockPath.length() - "_block".length());

    if (random.nextBoolean()) {
      BlockPos topPos = coralBlockPos.above();
      if (!level.getBlockState(topPos).is(Blocks.WATER)) return;

      if (random.nextFloat() < 0.15F) {
        BlockState pickle = Blocks.SEA_PICKLE.defaultBlockState()
                .setValue(SeaPickleBlock.PICKLES, 1 + random.nextInt(3))
                .setValue(BlockStateProperties.WATERLOGGED, true);
        if (pickle.canSurvive(level, topPos)) {
          level.setBlockAndUpdate(topPos, pickle);
          playCoralParticles(level, topPos);
        }
        return;
      }

      String plantName = random.nextBoolean() ? baseSpecies : baseSpecies + "_fan";
      BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), plantName))
              .ifPresent(plantBlock -> {
                BlockState plantState = prepareWaterloggedState(plantBlock.defaultBlockState());
                if (plantState.canSurvive(level, topPos)) {
                  level.setBlockAndUpdate(topPos, plantState);
                  playCoralParticles(level, topPos);
                }
              });
    } else {
      List<Direction> dirs = new ArrayList<>(List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST));
      Collections.shuffle(dirs);

      String wallFanName = baseSpecies + "_wall_fan";
      Block wallFanBlock = BuiltInRegistries.BLOCK
              .getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), wallFanName))
              .orElse(null);
      if (wallFanBlock == null) return;

      for (Direction outDir : dirs) {
        BlockPos sidePos = coralBlockPos.relative(outDir);
        if (!level.getBlockState(sidePos).is(Blocks.WATER)) continue;

        BlockState wallState = prepareWaterloggedState(wallFanBlock.defaultBlockState());
        if (wallState.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
          wallState = wallState.setValue(BlockStateProperties.HORIZONTAL_FACING, outDir);
        }

        if (wallState.canSurvive(level, sidePos)) {
          level.setBlockAndUpdate(sidePos, wallState);
          playCoralParticles(level, sidePos);
          return;
        }
      }
    }
  }

  private static boolean canExpandCoralReefAt(ServerLevel level, BlockPos pos) {
    int nearbyCoralBlocks = 0;
    for (BlockPos scan : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
      if (level.getBlockState(scan).is(BlockTags.CORAL_BLOCKS)) {
        nearbyCoralBlocks++;
      }
    }
    return nearbyCoralBlocks <= 7;
  }

  private static Block findAdjacentLivingCoralBlock(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.values()) {
      BlockState adj = level.getBlockState(pos.relative(dir));
      if (adj.is(BlockTags.CORAL_BLOCKS)) {
        return adj.getBlock();
      }
    }
    return null;
  }

  private static Block pickRandomLivingCoralBlock(RandomSource random) {
    String species = CORAL_SPECIES.get(random.nextInt(CORAL_SPECIES.size()));
    return BuiltInRegistries.BLOCK
            .getOptional(Identifier.fromNamespaceAndPath("minecraft", species + "_block"))
            .orElse(null);
  }

  private static boolean tryPlantKelpAt(ServerLevel level, BlockPos pos, RandomSource random, KyoRegenConfig.ConfigData cfg) {
    if (!level.getBlockState(pos).is(Blocks.WATER)) return false;
    if (isProtectedLocation(level, pos, cfg)) return false;

    BlockState kelpState = Blocks.KELP.defaultBlockState();
    if (!kelpState.canSurvive(level, pos)) return false;

    if (kelpState.hasProperty(BlockStateProperties.AGE_25)) {
      kelpState = kelpState.setValue(BlockStateProperties.AGE_25, 18 + random.nextInt(6));
    }

    level.setBlockAndUpdate(pos, kelpState);
    playWaterPlantEffects(level, pos);
    return true;
  }

  private static void growExistingKelpTip(ServerLevel level, BlockPos tipPos, BlockState tipState) {
    if (!tipState.hasProperty(BlockStateProperties.AGE_25)) return;
    int currentAge = tipState.getValue(BlockStateProperties.AGE_25);
    if (currentAge >= 24) return;

    BlockPos abovePos = tipPos.above();
    if (!level.getBlockState(abovePos).is(Blocks.WATER)) return;

    level.setBlockAndUpdate(tipPos, Blocks.KELP_PLANT.defaultBlockState());
    level.setBlockAndUpdate(abovePos, tipState.setValue(BlockStateProperties.AGE_25, currentAge + 1));
  }

  private static void tryPlantSeagrassAt(ServerLevel level, BlockPos pos, boolean canBeTall, RandomSource random) {
    BlockState seagrass = Blocks.SEAGRASS.defaultBlockState();
    if (!seagrass.canSurvive(level, pos)) return;

    if (canBeTall && random.nextFloat() < 0.35F && level.getBlockState(pos.above()).is(Blocks.WATER)) {
      BlockState lower = Blocks.TALL_SEAGRASS.defaultBlockState()
              .setValue(TallSeagrassBlock.HALF, DoubleBlockHalf.LOWER);
      BlockState upper = Blocks.TALL_SEAGRASS.defaultBlockState()
              .setValue(TallSeagrassBlock.HALF, DoubleBlockHalf.UPPER);
      level.setBlockAndUpdate(pos, lower);
      level.setBlockAndUpdate(pos.above(), upper);
    } else {
      level.setBlockAndUpdate(pos, seagrass);
    }

    playWaterPlantEffects(level, pos);
  }

  private static ResourceKey<Biome> biomeKey(String name) {
    return ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("minecraft", name));
  }

  private static boolean isSubmerged(ServerLevel level, BlockPos pos) {
    for (Direction dir : Direction.values()) {
      if (level.getBlockState(pos.relative(dir)).getFluidState().is(FluidTags.WATER)) {
        return true;
      }
    }
    return false;
  }

  private static int countWaterBlocksAbove(ServerLevel level, BlockPos pos, int maxCheck) {
    int count = 0;
    for (int i = 1; i <= maxCheck; i++) {
      if (level.getBlockState(pos.above(i)).is(Blocks.WATER)) {
        count++;
      } else {
        break;
      }
    }
    return count;
  }

  private static boolean isDeadCoralBlock(Block block) {
    String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
    return path.startsWith("dead_") && path.endsWith("_coral_block");
  }

  private static boolean isLivingCoralItem(ItemStack stack) {
    if (stack.getItem() instanceof BlockItem blockItem) {
      Block b = blockItem.getBlock();
      boolean isCoralPlant = b instanceof BaseCoralPlantTypeBlock || b.defaultBlockState().is(BlockTags.CORALS);
      return isCoralPlant && !BuiltInRegistries.BLOCK.getKey(b).getPath().startsWith("dead_");
    }
    return false;
  }

  private static BlockState prepareWaterloggedState(BlockState state) {
    if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
      return state.setValue(BlockStateProperties.WATERLOGGED, true);
    }
    return state;
  }

  private static void consumeOneItem(ItemEntity entity, ItemStack stack) {
    stack.shrink(1);
    if (stack.isEmpty()) {
      entity.discard();
    } else {
      entity.setItem(stack);
    }
  }

  private static void playCoralParticles(ServerLevel level, BlockPos pos) {
    level.sendParticles(ParticleTypes.BUBBLE_POP,
            pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
            6, 0.35, 0.35, 0.35, 0.03);
  }

  private static void playWaterPlantEffects(ServerLevel level, BlockPos pos) {
    level.sendParticles(ParticleTypes.BUBBLE,
            pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5,
            5, 0.25, 0.2, 0.25, 0.02);
    BuiltInRegistries.SOUND_EVENT
            .getOptional(Identifier.fromNamespaceAndPath("minecraft", "block.wet_grass.place"))
            .ifPresent(sound -> level.playSound(null, pos, sound, SoundSource.BLOCKS, 0.5F, 1.15F));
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
              || st.is(Blocks.GLASS)
              || st.is(Blocks.CONDUIT)
              || st.is(Blocks.SEA_LANTERN)
              || st.is(Blocks.PRISMARINE_BRICKS)
              || st.is(Blocks.DARK_PRISMARINE)
              || st.is(Blocks.COBBLESTONE)
              || st.is(Blocks.REDSTONE_WIRE)
              || st.is(Blocks.PISTON)
              || st.is(Blocks.STICKY_PISTON)) {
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