package kyoregen.feature;

import kyoregen.config.KyoRegenConfig;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class KyoEggHatch {

  public static void init() {
    ServerTickEvents.END_SERVER_TICK.register(server -> {
      KyoRegenConfig.ConfigData cfg = KyoRegenConfig.DATA;
      if (!cfg.enableEggHatch) return;
      if (server.getTickCount() % 20 != 0) return;

      for (ServerLevel level : server.getAllLevels()) {
        tickEggHatch(level, cfg);
      }
    });
  }

  private static void tickEggHatch(ServerLevel level, KyoRegenConfig.ConfigData cfg) {
    List<ServerPlayer> players = level.players();
    if (players.isEmpty()) return;

    Set<ItemEntity> eggEntities = new HashSet<>();
    for (ServerPlayer player : players) {
      AABB scanBox = player.getBoundingBox().inflate(64.0D);
      eggEntities.addAll(level.getEntitiesOfClass(ItemEntity.class, scanBox,
              e -> e.isAlive() && e.getItem().is(Items.EGG)));
    }

    RandomSource random = level.getRandom();
    for (ItemEntity eggEntity : eggEntities) {
      if (eggEntity.isRemoved() || eggEntity.getAge() < cfg.eggHatchDelayTicks) continue;

      ItemStack stack = eggEntity.getItem();
      if (stack.isEmpty()) continue;

      // Tieu thu 1 qua trung de ap (ty le no mac dinh 1/8 = 0.125)
      BlockPos pos = eggEntity.blockPosition();
      double x = eggEntity.getX();
      double y = eggEntity.getY();
      double z = eggEntity.getZ();

      stack.shrink(1);
      if (stack.isEmpty()) {
        eggEntity.discard();
      } else {
        eggEntity.setItem(stack);
      }

      if (random.nextDouble() < cfg.eggHatchChance) {
        Chicken babyChicken = EntityTypes.CHICKEN.create(level, EntitySpawnReason.BREEDING);
        if (babyChicken != null) {
          babyChicken.setBaby(true);
          babyChicken.setPos(x, y, z);
          level.addFreshEntity(babyChicken);

          level.sendParticles(ParticleTypes.HEART, x, y + 0.3, z, 4, 0.2, 0.2, 0.2, 0.02);
          level.playSound(null, pos, SoundEvents.CHICKEN_EGG, SoundSource.NEUTRAL, 0.8F, 1.3F);
        }
      } else {
        // Vo trung vo nhe khi khong co phoi
        level.sendParticles(ParticleTypes.CLOUD, x, y + 0.15, z, 3, 0.15, 0.1, 0.15, 0.01);
      }
    }
  }
}