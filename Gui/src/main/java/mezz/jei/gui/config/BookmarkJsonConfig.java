package mezz.jei.gui.config;

import mezz.jei.common.Internal;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.common.config.file.JsonArrayFileHelper;
import mezz.jei.gui.config.file.serializers.TypedIngredientSerializer;
import net.mezzdev.deduplicatingrunner.DeduplicatingRunner;
import mezz.jei.common.util.PathUtil;
import mezz.jei.common.util.ServerConfigPathUtil;
import mezz.jei.gui.bookmarks.BookmarkList;
import mezz.jei.gui.bookmarks.IBookmark;
import mezz.jei.gui.config.file.serializers.RecipeBookmarkSerializer;
import net.minecraft.core.RegistryAccess;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public class BookmarkJsonConfig implements IBookmarkConfig {
	private static final Logger LOGGER = LogManager.getLogger();
	private static final Duration SAVE_DELAY_TIME = Duration.ofSeconds(5);
	private static final int VERSION = 2;
	private static final int LEGACY_VERSION = 1;

	private static final String JSON_TYPE_STACK = "item_stack";
	private static final String JSON_TYPE_INGREDIENT = "ingredient";
	private static final String JSON_TYPE_RECIPE = "recipe";
	private static final String JSON_KEY_KIND = "kind";

	private final Path jeiConfigurationDir;
	private final DeduplicatingRunner delayedSave = new DeduplicatingRunner(SAVE_DELAY_TIME, Internal.getDelayedExecutor());
	private final BookmarkConfig iniBookmarkConfig;
	private @Nullable BookmarkList bookmarkList;

	public BookmarkJsonConfig(Path jeiConfigurationDir) {
		this.jeiConfigurationDir = jeiConfigurationDir;
		this.iniBookmarkConfig = new BookmarkConfig(jeiConfigurationDir);
	}

	private static Optional<Path> getPath(Path jeiConfigurationDir) {
		return ServerConfigPathUtil.getWorldPath(jeiConfigurationDir)
			.flatMap(configPath -> {
				try {
					Files.createDirectories(configPath);
				} catch (IOException e) {
					LOGGER.error("Unable to create bookmark config folder: {}", configPath, e);
					return Optional.empty();
				}
				return Optional.of(configPath.resolve("bookmarks.json"));
			});
	}

	@Override
	public void saveBookmarks(
		IRecipeManager recipeManager,
		IFocusFactory focusFactory,
		IGuiHelper guiHelper,
		IIngredientManager ingredientManager,
		RegistryAccess registryAccess,
		Collection<IBookmark> bookmarks
	) {
		getPath(jeiConfigurationDir)
			.ifPresent(path -> {
				BookmarkList list = this.bookmarkList;
				if (list != null) {
					List<BookmarkConfigEntry> chapters = list.createChapterEntries();
					delayedSave.run(() -> write(path, BookmarkJsonSerializer.serializeChapters(chapters, ingredientManager)));
				}
			});
	}

	private boolean save(Path path, IIngredientManager ingredientManager) {
		BookmarkList bookmarkList = this.bookmarkList;
		if (bookmarkList == null) {
			return false;
		}
		return write(path, BookmarkJsonSerializer.serializeChapters(bookmarkList.createChapterEntries(), ingredientManager));
	}

	private static boolean write(Path path, List<JsonElement> elements) {
		try {
			JsonArrayFileHelper.write(path, VERSION, elements);
			LOGGER.debug("Saved bookmarks config to file: {}", path);
			return true;
		} catch (RuntimeException | IOException e) {
			LOGGER.error("Failed to save bookmarks config to file {}", path, e);
			return false;
		}
	}

	@Override
	public void loadBookmarks(
		IRecipeManager recipeManager,
		IFocusFactory focusFactory,
		IGuiHelper guiHelper,
		IIngredientManager ingredientManager,
		RegistryAccess registryAccess,
		BookmarkList bookmarkList,
		mezz.jei.common.transfer.RecipeTransferService recipeTransferService
	) {
		this.bookmarkList = bookmarkList;
		Optional<Path> jsonPath = getPath(jeiConfigurationDir);
		if (jsonPath.isEmpty()) {
			return;
		}
		Path path = jsonPath.get();
		if (Files.exists(path)) {
			List<JsonElement> elements;
			try {
				boolean[] wrongVersion = {false};
				elements = JsonArrayFileHelper.read(path, VERSION, (element, error) -> wrongVersion[0] = true);
				if (wrongVersion[0]) {
					elements = JsonArrayFileHelper.read(path, LEGACY_VERSION, (element, error) -> { throw new com.google.gson.JsonSyntaxException(error); });
					if (!elements.isEmpty()) {
						Path backup = path.resolveSibling("bookmarks.before-chapters.json");
						if (!Files.exists(backup)) {
							Files.copy(path, backup);
						}
					}
				}
			} catch (RuntimeException | IOException e) {
				LOGGER.error("Failed to load bookmarks config from file {}", path, e);
				return;
			}
			if (elements.isEmpty()) {
				migrateFavorites(path, bookmarkList, recipeManager, focusFactory, ingredientManager);
				return;
			}
			if (isLegacyJsonFormat(elements)) {
				// legacy bookmarks.json (type/value pairs) exists, migrate it to the new format
				iniBookmarkConfig.loadBookmarks(
					recipeManager,
					focusFactory,
					guiHelper,
					ingredientManager,
					registryAccess,
					bookmarkList,
					recipeTransferService
				);
				if (save(path, ingredientManager)) {
					migrateFavorites(path, bookmarkList, recipeManager, focusFactory, ingredientManager);
				}
				return;
			}
			if (loadJson(elements, path, bookmarkList, recipeManager, focusFactory, ingredientManager, recipeTransferService)) {
				migrateFavorites(path, bookmarkList, recipeManager, focusFactory, ingredientManager);
			}
			return;
		}
		Optional<Path> iniPath = BookmarkConfig.getPath(jeiConfigurationDir);
		if (iniPath.isPresent() && Files.exists(iniPath.get())) {
			iniBookmarkConfig.loadBookmarks(
				recipeManager,
				focusFactory,
				guiHelper,
				ingredientManager,
				registryAccess,
				bookmarkList,
				recipeTransferService
			);
			if (save(path, ingredientManager)) {
				Path legacyPath = iniPath.get();
				try {
					Path backupPath = legacyPath.resolveSibling(legacyPath.getFileName() + ".bak");
					PathUtil.moveAtomicReplace(legacyPath, backupPath);
					LOGGER.info("Backed up legacy bookmarks config file to '{}'", backupPath);
				} catch (IOException e) {
					LOGGER.error("Failed to back up legacy bookmarks config file '{}'", legacyPath, e);
				}
			}
		}
		migrateFavorites(path, bookmarkList, recipeManager, focusFactory, ingredientManager);
	}

	private void migrateFavorites(Path path, BookmarkList bookmarks, IRecipeManager recipes, IFocusFactory focuses, IIngredientManager ingredients) {
		Path legacy = path.resolveSibling("favorites.json");
		if (bookmarks.hasMigratedFavorites() || !Files.isRegularFile(legacy)) {
			return;
		}
		try {
			var data = JsonArrayFileHelper.read(legacy, 1, (element, message) -> { throw new com.google.gson.JsonSyntaxException(message); });
			var entries = new java.util.ArrayList<mezz.jei.gui.favorites.FavoriteRecipeStore.Entry>();
			for (JsonElement element : data) {
				entries.add(FavoriteRecipeJsonSerializer.deserializeEntry(element).orElseThrow());
			}
			var resolver = new mezz.jei.gui.recipes.FocusedRecipeLayoutResolver(recipes);
			if (!bookmarks.importFavorites(entries, recipe -> resolver.resolve(recipe, focuses.getEmptyFocusGroup()), () -> save(path, ingredients))) {
				LOGGER.warn("Could not import all favorite recipes from {}", legacy);
				return;
			}
			try {
				Files.move(legacy, legacy.resolveSibling("favorites.migrated.json"));
			} catch (IOException e) {
				LOGGER.warn("Favorite recipes were saved, but the legacy file could not be archived: {}", legacy, e);
			}
		} catch (RuntimeException | IOException e) {
			LOGGER.error("Failed to migrate favorite recipes from {}", legacy, e);
		}

	}

	private static boolean loadJson(
		List<JsonElement> elements,
		Path path,
		BookmarkList bookmarkList,
		IRecipeManager recipeManager,
		IFocusFactory focusFactory,
		IIngredientManager ingredientManager,
		mezz.jei.common.transfer.RecipeTransferService recipeTransferService
	) {
		RecipeBookmarkSerializer recipeBookmarkSerializer = new RecipeBookmarkSerializer(
			recipeManager,
			focusFactory,
			new TypedIngredientSerializer(ingredientManager),
			ingredientManager,
			recipeTransferService
		);
		boolean complete = BookmarkJsonSerializer.deserialize(elements, bookmarkList, recipeBookmarkSerializer, ingredientManager);
		LOGGER.debug("Loaded bookmarks config from file: {}", path);
		return complete;
	}

	/**
	 * Detects the legacy bookmarks.json format that only stored a "type" and "value" per bookmark,
	 * without any group definitions or bookmark metadata.
	 */
	private static boolean isLegacyJsonFormat(List<JsonElement> elements) {
		for (JsonElement element : elements) {
			if (!element.isJsonObject()) {
				continue;
			}
			JsonObject json = element.getAsJsonObject();
			if (!json.has("type") || !json.get("type").isJsonPrimitive()) {
				continue;
			}
			String type = json.get("type").getAsString();
			if (JSON_TYPE_STACK.equals(type) || JSON_TYPE_INGREDIENT.equals(type)) {
				return true;
			}
			if (JSON_TYPE_RECIPE.equals(type) && !json.has(JSON_KEY_KIND)) {
				return true;
			}
		}
		return false;
	}

}
