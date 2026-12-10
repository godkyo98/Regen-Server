package kyoregen.command;

import com.mojang.brigadier.Command;
import kyoregen.config.KyoRegenConfig;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public class KyoRegenCommand {

  public static void register() {
    CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
      dispatcher.register(Commands.literal("kyoregen")
              .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
              .then(Commands.literal("reload")
                      .executes(ctx -> {
                        KyoRegenConfig.load();
                        ctx.getSource().sendSuccess(() -> Component.literal(
                                "§a[Kyo Regen] §fDa tai lai cau hinh §ekyo_regen.json §fthanh cong!"
                        ), true);
                        return Command.SINGLE_SUCCESS;
                      })
              )
              .then(Commands.literal("status")
                      .executes(ctx -> {
                        KyoRegenConfig.ConfigData cfg = KyoRegenConfig.DATA;
                        String msg = String.format(
                                "§6[Kyo Regen 26.4] §fRung: %s §7| §fDia chat: %s §7| §fDai duong: %s §7| §fNether/End: %s §7| §fTrung: %s",
                                cfg.enableForestRegen ? "§aBAT" : "§cTAT",
                                cfg.enableOreRegen ? "§aBAT" : "§cTAT",
                                cfg.enableOceanRegen ? "§aBAT" : "§cTAT",
                                cfg.enableDimensionRegen ? "§aBAT" : "§cTAT",
                                cfg.enableEggHatch ? "§aBAT" : "§cTAT"
                        );
                        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                        return Command.SINGLE_SUCCESS;
                      })
              )
      );
    });
  }
}