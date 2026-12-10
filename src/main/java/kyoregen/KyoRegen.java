package kyoregen;

import kyoregen.command.KyoRegenCommand;
import kyoregen.config.KyoRegenConfig;
import kyoregen.feature.KyoDimensionRegen;
import kyoregen.feature.KyoEggHatch;
import kyoregen.feature.KyoForestRegen;
import kyoregen.feature.KyoOceanRegen;
import kyoregen.feature.KyoOreRegen;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class KyoRegen implements ModInitializer {
	public static final String MOD_ID = "kyo-regen";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("[Kyo Regen] Dang khoi dong he sinh thai tai sinh da chieu (Minecraft 26.4)...");

		KyoRegenConfig.load();

		KyoForestRegen.init();
		KyoOreRegen.init();
		KyoEggHatch.init();
		KyoOceanRegen.init();
		KyoDimensionRegen.init();

		KyoRegenCommand.register();

		LOGGER.info("[Kyo Regen] Overworld, Nether, The End va Sinh thai dong vat da san sang!");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}