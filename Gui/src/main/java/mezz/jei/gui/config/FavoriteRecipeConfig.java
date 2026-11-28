package mezz.jei.gui.config;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import mezz.jei.gui.favorites.FavoriteRecipeStore;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.function.Predicate;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class FavoriteRecipeConfig {
	private static final Logger LOGGER = LogManager.getLogger();

	static void migrate(Path path, Codec<FavoriteRecipeStore.Entry> codec, DynamicOps<JsonElement> ops,
		Predicate<List<FavoriteRecipeStore.Entry>> importEntries) {
		if (!Files.isRegularFile(path)) {
			return;
		}
		try {
			var guard = new JsonConfigFileGuard(path);
			var entries = guard.read(2, codec, ops,
				(record, error) -> guard.preventLossyWrite(), (record, error) -> guard.preventLossyWrite());
			if (!guard.canWrite(path)) {
				LOGGER.warn("Cannot migrate all favorite recipes from {}", path);
				return;
			}
			if (!importEntries.test(entries)) {
				LOGGER.warn("Could not migrate all favorite recipes from {}. Keeping the original file for the next load.", path);
				return;
			}
			try {
				Files.move(path, path.resolveSibling("favorites.migrated.json"));
			} catch (IOException e) {
				LOGGER.warn("Favorite recipes were saved, but the legacy file could not be archived: {}", path, e);
			}
		} catch (RuntimeException | IOException e) {
			LOGGER.error("Failed to migrate favorite recipes from {}", path, e);
		}
	}
}
