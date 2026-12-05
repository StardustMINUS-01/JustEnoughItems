package mezz.jei.fabric.test;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.runtime.IBookmarkManager;
import mezz.jei.common.Internal;
import mezz.jei.common.transfer.RecipeTransferService;
import mezz.jei.gui.bookmarks.BookmarkList;
import mezz.jei.gui.bookmarks.tree.RecipeTreeLayout;
import mezz.jei.gui.bookmarks.tree.RecipeTreeScreen;
import mezz.jei.common.util.ReflectionUtil;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import mezz.jei.gui.bookmarks.IBookmark;
import mezz.jei.gui.bookmarks.RecipeBookmark;
import mezz.jei.gui.config.file.serializers.RecipeBookmarkSerializer;
import mezz.jei.gui.config.file.serializers.TypedIngredientSerializer;
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.common.config.file.JsonArrayFileHelper;
import mezz.jei.common.util.ServerConfigPathUtil;
import mezz.jei.gui.bookmarks.BookmarkItemMetadataFactory;
import mezz.jei.gui.config.BookmarkJsonConfig;
import mezz.jei.gui.config.FavoriteRecipeJsonSerializer;
import mezz.jei.gui.favorites.FavoriteRecipeStore;
import mezz.jei.gui.favorites.FavoriteTreeBookmarkWriter;
import mezz.jei.gui.favorites.FavoriteTreeRecipeLayoutResolver;
import mezz.jei.gui.favorites.FavoriteTreeBuilder;
import mezz.jei.gui.recipes.RecipeFavoriteButton;
import mezz.jei.gui.recipes.InputSlotSelectionState;
import mezz.jei.common.input.InputPhase;
import mezz.jei.common.input.UserInput;
import java.util.Optional;
import mezz.jei.gui.input.FocusedRecipe;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.List;
import java.util.Objects;

/** Exercises recipe bookmarks through the public API, real recipe layouts, and bookmark serialization. */
@SuppressWarnings("UnstableApiUsage")
public class BookmarkManagerClientGameTest implements IModPlugin {
	private static final RecipeType<TestRecipe> TYPE = RecipeType.create("jei_test", "bookmarks", TestRecipe.class);
	private static final RecipeType<TestRecipe> OTHER_TYPE = RecipeType.create("jei_test", "other_bookmarks", TestRecipe.class);
	private static final TestRecipe FIRST = recipe("first", LayoutKind.OUTPUT);
	private static final TestRecipe MULTIPLE = recipe("multiple", LayoutKind.MULTIPLE);
	private static final TestRecipe SECOND = recipe("second", LayoutKind.OUTPUT);
	private static final TestRecipe OVERRIDE = recipe("override", LayoutKind.OVERRIDE);
	private static final TestRecipe INPUT = recipe("input", LayoutKind.INPUT);
	private static final TestRecipe EMPTY = recipe("empty", LayoutKind.EMPTY);
	private static final TestRecipe NO_IDENTIFIER = new TestRecipe(null, LayoutKind.OUTPUT);

	@Override
	public ResourceLocation getPluginUid() {
		return new ResourceLocation("jei_test", "bookmark_manager");
	}

	@Override
	public void registerCategories(IRecipeCategoryRegistration registration) {
		registration.addRecipeCategories(new TestCategory(TYPE), new TestCategory(OTHER_TYPE));
	}

	@Override
	public void registerRecipes(IRecipeRegistration registration) {
		registration.addRecipes(TYPE, List.of(FIRST, SECOND, OVERRIDE, INPUT, EMPTY, NO_IDENTIFIER, MULTIPLE));
		registration.addRecipes(OTHER_TYPE, List.of(FIRST));
	}

	static void register() {
		FabricClientTestRunner.register(new FabricClientTestRunner.ClientTestCase(
			"fabric-client-bookmarks", "BookmarkManagerClientGameTest", () -> {
				try (FabricClientTestWorld ignored = FabricClientTestWorld.create()) {
					ClientTestUtil.waitUntil(() -> ClientTestUtil.computeOnClient(client -> Internal.getOptionalJeiRuntime().isPresent()),
						java.time.Duration.ofSeconds(60), () -> "Timed out waiting for JEI before bookmark checks");
					run();
				}
			}
		));
	}

	static void run() {
		checkBookmarks(new FabricClientTestContext());
	}

	private static void checkBookmarks(FabricClientTestContext context) {
		context.runOnClient(client -> {
			var runtime = Internal.getJeiRuntime();
			IBookmarkManager manager = runtime.getBookmarkManager();
			BookmarkList bookmarks = ((BookmarkOverlay) runtime.getBookmarkOverlay()).getBookmarkList();
			List<IBookmark> originalBookmarks = getBookmarks(bookmarks);
			bookmarks.setFromConfigFile(List.of());
			try {
				check(!manager.contains(TYPE, FIRST), "An absent recipe must not be bookmarked");
				check(!manager.remove(TYPE, FIRST), "Removing an absent recipe must return false");
				check(manager.add(TYPE, FIRST), "The first recipe must be added");
				TestRecipe equivalentRecipe = new TestRecipe(FIRST.id(), LayoutKind.INPUT);
				check(manager.contains(TYPE, equivalentRecipe), "Recipe identifiers must match across instances with different ingredients");
				check(!manager.add(TYPE, equivalentRecipe), "Equivalent recipes must not create duplicate bookmarks");
				check(manager.add(TYPE, SECOND), "Different recipes with the same output must both be added");
				check(!manager.contains(OTHER_TYPE, FIRST), "Recipe types must participate in bookmark identity");
				check(manager.add(OTHER_TYPE, FIRST), "The same identifier in a different recipe type must be added");
				check(bookmarks.getElements().size() == 3, "Expected three distinct recipe bookmarks");

				check(!manager.add(TYPE, NO_IDENTIFIER), "A recipe without an identifier must not be bookmarked");
				check(!manager.add(TYPE, EMPTY), "A recipe without inputs or outputs must not be bookmarked");
				check(bookmarks.getElements().size() == 3, "Rejected recipes must leave bookmarks unchanged");
				check(manager.add(TYPE, OVERRIDE), "A recipe with a display override must be added");
				var overridden = Objects.requireNonNull(bookmarks.getMatchingBookmark(TYPE, OVERRIDE));
				check(overridden.getElement().getTypedIngredient().getItemStack().orElseThrow().is(Items.EMERALD),
					"The bookmark icon must honor the displayed output override");
				check(manager.add(TYPE, INPUT), "A recipe with only an input must be added");
				var input = Objects.requireNonNull(bookmarks.getMatchingBookmark(TYPE, INPUT));
				check(input.getElement().getTypedIngredient().getItemStack().orElseThrow().is(Items.COAL),
					"A recipe without an output must use an input as its icon");

				var ingredients = runtime.getIngredientManager();
				var recipes = runtime.getRecipeManager();
				var transferService = new RecipeTransferService(runtime.getRecipeTransferManager());
				var serializer = new RecipeBookmarkSerializer(recipes, runtime.getJeiHelpers().getFocusFactory(),
					new TypedIngredientSerializer(ingredients), ingredients, transferService);
				var encoded = getBookmarks(bookmarks).stream()
					.map(bookmark -> serializer.serialize((RecipeBookmark<?, ?>) bookmark))
					.toList();
				bookmarks.setFromConfigFile(List.of());
				List<IBookmark> decoded = encoded.stream()
					.map(value -> serializer.deserialize(value).getResult().orElseThrow())
					.map(IBookmark.class::cast)
					.toList();
				bookmarks.setFromConfigFile(decoded);
				check(bookmarks.getElements().size() == 5, "All recipe bookmarks must survive serialization");
				check(manager.contains(TYPE, equivalentRecipe) && manager.contains(TYPE, SECOND) &&
					manager.contains(OTHER_TYPE, FIRST) && manager.contains(TYPE, OVERRIDE) && manager.contains(TYPE, INPUT),
					"Reloaded bookmarks must remain accessible through the public API");
				check(!manager.add(TYPE, equivalentRecipe), "A reloaded recipe must still deduplicate");
				check(manager.remove(TYPE, equivalentRecipe), "A reloaded recipe must be removable by identifier");
				check(!manager.contains(TYPE, FIRST), "The removed recipe must no longer be bookmarked");
				check(manager.contains(TYPE, SECOND) && manager.contains(OTHER_TYPE, FIRST),
					"Removing a recipe must preserve other identifiers and types");
				check(!manager.remove(TYPE, FIRST), "Removing the recipe again must return false");
			} finally {
				bookmarks.setFromConfigFile(originalBookmarks);
			}
		});
	}

	static void checkFavoriteMigration() {
		new FabricClientTestContext().runOnClient(client -> {
			var runtime = Internal.getJeiRuntime();
			var recipes = runtime.getRecipeManager();
			var ingredients = runtime.getIngredientManager();
			var helpers = runtime.getJeiHelpers();
			var focus = helpers.getFocusFactory();

			var registry = Objects.requireNonNull(client.level).registryAccess();

			var transfer = new RecipeTransferService(runtime.getRecipeTransferManager());

			var targets = List.of(Items.DIAMOND, Items.EMERALD, Items.COAL, Items.CHARCOAL).stream()
				.map(item -> ingredients.createTypedIngredient(VanillaTypes.ITEM_STACK, new ItemStack(item), false).orElseThrow())
				.map(ingredient -> BookmarkItemMetadataFactory.createPermutationKey(ingredient, ingredients)).toList();
			var recipe = new FocusedRecipe(TYPE.getUid(), Objects.requireNonNull(MULTIPLE.id()));
			var candidates = targets.subList(2, 4);
			var first = new FavoriteRecipeStore.Entry(targets.get(0), recipe, Map.of(0, new FavoriteRecipeStore.FavoriteSlotInput(candidates.get(0), candidates)));
			var second = new FavoriteRecipeStore.Entry(targets.get(1), recipe, Map.of(0, new FavoriteRecipeStore.FavoriteSlotInput(candidates.get(1), candidates)));
			try {
				var base = Objects.requireNonNull(client.getSingleplayerServer()).getWorldPath(LevelResource.ROOT).resolve("favorite-migration");
				var world = Files.createDirectories(ServerConfigPathUtil.getWorldPath(base).orElseThrow());
				var old = world.resolve("favorites.json");
				var archive = world.resolve("favorites.migrated.json");
				JsonArrayFileHelper.write(old, 1, List.of(FavoriteRecipeJsonSerializer.serializeEntry(first), FavoriteRecipeJsonSerializer.serializeEntry(second)));
				var original = Files.readString(old);
				var config = new BookmarkJsonConfig(base);
				for (int load = 0; load < 2; load++) {
					var book = new BookmarkList(recipes, focus, ingredients, registry, null, Internal.getClientConfigs().getClientConfig(), helpers.getGuiHelper());
					config.loadBookmarks(recipes, focus, helpers.getGuiHelper(), ingredients, registry, book, transfer);
					check(book.hasMigratedFavorites() && !book.isFavoritesChapter(), "Migration must preserve the working chapter");
					check(book.getFavoriteRecipes().entries().equals(List.of(first, second)), "Both target-specific slot selections must survive load " + load);
					check(Files.readString(archive).equals(original), "The legacy backup must be byte-for-byte intact");
					if (load == 0) {
						check(!Files.exists(old), "The legacy file must be archived after the bookmark save");
						Files.writeString(old, original);
					}
					book.selectChapter(book.getChapters().get(0).id());
					check(book.getBookmarks().size() == 4, "Both outputs must have their own recipe row and saved input");
					if (load == 1) {
						var resolver = new FavoriteTreeRecipeLayoutResolver(recipes, focus, ingredients);
						var writer = new FavoriteTreeBookmarkWriter(new FavoriteTreeBuilder(book.getFavoriteRecipes(), resolver),
							resolver::resolveLayout, book::addRecipeLayoutProjectionBookmarkGroupInt);
						int favoriteChapter = book.getActiveChapterId();
						int normal = book.createChapter();
						book.selectChapter(normal);
						book.rememberChapterPage(2);
						var alternative = new FocusedRecipe(TYPE.getUid(), Objects.requireNonNull(FIRST.id()));
						var button = RecipeFavoriteButton.create(resolver.resolveLayout(alternative).orElseThrow(), ingredients, writer, book,
							first.target(), () -> {}, new InputSlotSelectionState(ingredients));
						var click = UserInput.fromVanilla(0, 0, 0, InputPhase.RELEASE).orElseThrow();
						check(button.onPress(click) && book.getFavoriteRecipes().getManualFavorite(first.target()).orElseThrow().equals(alternative),
							"Starring an alternative must replace the selected output");
						check(button.onPress(click) && !book.getFavoriteRecipes().containsManual(first.target()),
							"Clicking a starred output again must remove its binding");
						check(book.getActiveChapterId() == normal && book.getChapterPage() == 2, "Starring must preserve chapter and page");
						check(book.getFavoriteRecipes().getManualEntry(second.target()).orElseThrow().equals(second), "The other output must keep its own input");
						book.selectChapter(favoriteChapter);
						var inputRow = book.getBookmarks().stream().filter(row -> row.getElement().getTypedIngredient().getItemStack()
							.filter(stack -> stack.is(Items.CHARCOAL)).isPresent())
							.findFirst().orElseThrow();
						check(book.cycleBookmarkPermutation(inputRow, 1), "The saved input must support wheel cycling");
						var updated = book.getFavoriteRecipes().getManualEntry(second.target()).orElseThrow();
						check(updated.selectedInputs().get(0).equals(candidates.get(0)), "The tree must immediately see the new coal selection");
						check(writer.save(recipe, 0, Optional.of(second.target()), updated.selectedInputs()).isPresent() && book.getActiveChapterId() == normal,
							"Building the tree from favorites must write into the previous normal chapter");
						check(book.getBookmarks().stream().anyMatch(row -> row.getElement().getTypedIngredient().getItemStack()
							.filter(stack -> stack.is(Items.COAL)).isPresent()), "The generated tree must contain the selected input");
						int treeGroup = book.getBookmarkGroupId(book.getBookmarks().get(0));
						checkTreeSearchControls(client, book, treeGroup);
						int moved = book.moveGroupToChapter(treeGroup, favoriteChapter);
						check(book.isFavoritesChapter() && book.getBookmarkGroups().stream().anyMatch(group -> group.id() == moved),
							"A recipe group must be movable into favorites");
						check(book.getFavoriteRecipes().entries().size() == 1 && book.getFavoriteRecipes().getManualEntry(second.target()).orElseThrow().selectedInputs().equals(updated.selectedInputs()),
							"Dropping a recipe into favorites must replace the same target and retain its input");
					}
				}
				check(Files.exists(old), "A migrated world must ignore a restored legacy file");
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		});
	}

	private static void checkTreeSearchControls(Minecraft client, BookmarkList book, int group) {
		var parent = client.screen;
		var screen = new RecipeTreeScreen(parent, book, group, Internal.getJeiRuntime().getIngredientManager());
		var focusSearch = KeyMappingTestHelper.find("key.jei.focusSearch");
		var restoreKey = KeyMappingTestHelper.resetToDefault(focusSearch);
		try {
			client.setScreen(screen);
			int modifier = Minecraft.ON_OSX ? org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SUPER : InputConstants.KEY_LCONTROL;
			FabricClientTestInput.holdKey(modifier);
			try {
				FabricClientTestInput.pressKey(InputConstants.KEY_F);
			} finally {
				FabricClientTestInput.releaseKey(modifier);
			}
			check(screen.getFocused() instanceof EditBox, "The focus-search shortcut must focus the tree search field");
			var field = (EditBox) screen.getFocused();
			FabricClientTestInput.typeChar('z');
			FabricClientTestInput.pressKey(InputConstants.KEY_ESCAPE);
			check(client.screen == screen && !field.isFocused() && field.getValue().equals("z"), "Escape must leave the tree and search text visible");
			KeyMappingTestHelper.rebindUnmodified(focusSearch, InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_G));
			FabricClientTestInput.holdKey(InputConstants.KEY_G);
			try {
				FabricClientTestInput.typeChar('g');
				check(field.isFocused() && field.getValue().equals("z") && field.getHighlighted().equals("z"),
					"Pressing G to focus tree search must preserve and select the existing query");
			} finally {
				FabricClientTestInput.releaseKey(InputConstants.KEY_G);
			}
			FabricClientTestInput.typeChar('a');
			check(field.getValue().equals("a"), "Typing after releasing G must replace the selected query");
			int x = field.getX() + 2, y = field.getY() + 2;
			screen.mouseClicked(x, y, InputConstants.MOUSE_BUTTON_RIGHT);
			screen.mouseReleased(x, y, InputConstants.MOUSE_BUTTON_RIGHT);
			check(field.isFocused() && field.getValue().isEmpty(), "Right-click must clear and focus the tree search field");
			field.setValue("coal");
			var layout = new ReflectionUtil().getFieldWithClass(screen, RecipeTreeLayout.class).findFirst().orElseThrow();
			var match = layout.nodes().stream().filter(layout::matchesSearch).findFirst().orElseThrow();
			FabricClientTestInput.pressKey(InputConstants.KEY_RETURN);
			check(field.isFocused(), "Enter on a match must retain focus");
			FabricClientTestInput.pressKey(InputConstants.KEY_ESCAPE);
			FabricClientTestInput.pressKey(InputConstants.KEY_ESCAPE);
			var view = book.getTreeViewState(group).orElseThrow();
			check(client.screen == parent && Math.abs(view.centerX() - match.x() - RecipeTreeLayout.WIDTH / 2.0) < 0.001 &&
				Math.abs(view.centerY() - match.y() - match.height() / 2.0) < 0.001,
				"Enter must center the matched node and the second Escape must return to the parent");
			client.setScreen(screen);
			var root = layout.nodes().stream().filter(RecipeTreeLayout.Node::expandable).findFirst().orElseThrow();
			double toggleX = screen.width / 2.0 + (root.x() + RecipeTreeLayout.WIDTH - 5 - view.centerX()) * view.zoom();
			double toggleY = (34 + screen.height) / 2.0 + (root.y() + 5 - view.centerY()) * view.zoom();
			boolean expanded = root.expanded();
			screen.mouseClicked(toggleX, toggleY, InputConstants.MOUSE_BUTTON_LEFT);
			screen.mouseReleased(toggleX, toggleY, InputConstants.MOUSE_BUTTON_LEFT);
			check(root.expanded() != expanded, "A plain click on the tree corner must toggle the branch");
			screen.mouseClicked(toggleX, toggleY, InputConstants.MOUSE_BUTTON_LEFT);
			screen.mouseReleased(toggleX, toggleY, InputConstants.MOUSE_BUTTON_LEFT);
			check(root.expanded() == expanded, "The toggle must remain under the same pointer after relayout");
		} finally {
			restoreKey.run();
			if (client.screen == screen)
				client.setScreen(parent);
		}
	}

	private static List<IBookmark> getBookmarks(BookmarkList bookmarks) {
		return bookmarks.getElements().stream()
			.flatMap(element -> element.getBookmark().stream())
			.toList();
	}

	private static TestRecipe recipe(String path, LayoutKind layout) {
		return new TestRecipe(new ResourceLocation("jei_test", path), layout);
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private enum LayoutKind {
		OUTPUT,
		MULTIPLE,
		OVERRIDE,
		INPUT,
		EMPTY
	}

	private record TestRecipe(@Nullable ResourceLocation id, LayoutKind layout) {}

	private record TestCategory(RecipeType<TestRecipe> recipeType) implements IRecipeCategory<TestRecipe> {
		@Override
		public RecipeType<TestRecipe> getRecipeType() {
			return recipeType;
		}

		@Override
		public Component getTitle() {
			return Component.literal("Bookmark API test");
		}

		@Override
		public int getWidth() {
			return 18;
		}

		@Override
		public int getHeight() {
			return 18;
		}

		@Override
		public @Nullable IDrawable getIcon() {
			return null;
		}

		@Override
		public void setRecipe(IRecipeLayoutBuilder builder, TestRecipe recipe, IFocusGroup focuses) {
			switch (recipe.layout()) {
				case OUTPUT, OVERRIDE -> builder.addOutputSlot(0, 0).addItemStack(new ItemStack(Items.DIAMOND));
				case MULTIPLE -> {
					builder.addOutputSlot(0, 0).addItemStack(new ItemStack(Items.DIAMOND));
					builder.addOutputSlot(18, 0).addItemStack(new ItemStack(Items.EMERALD));
					builder.addInputSlot(36, 0).addItemStacks(List.of(new ItemStack(Items.COAL), new ItemStack(Items.CHARCOAL)));
				}
				case INPUT -> builder.addInputSlot(0, 0).addItemStack(new ItemStack(Items.COAL));
				case EMPTY -> {}
			}
		}

		@Override
		public void onDisplayedIngredientsUpdate(TestRecipe recipe, List<IRecipeSlotDrawable> slots, IFocusGroup focuses) {
			if (recipe.layout() == LayoutKind.OVERRIDE) {
				slots.get(0).createDisplayOverrides().addItemStack(new ItemStack(Items.EMERALD));
			}
		}

		@Override
		public @Nullable ResourceLocation getRegistryName(TestRecipe recipe) {
			return recipe.id();
		}
	}
}
