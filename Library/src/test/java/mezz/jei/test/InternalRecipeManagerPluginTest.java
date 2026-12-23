package mezz.jei.test;

import com.google.common.collect.ImmutableListMultimap;
import mezz.jei.api.gui.builder.IIngredientAcceptor;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.advanced.IRecipeManagerPlugin;
import mezz.jei.common.config.ClientToggleState;
import mezz.jei.library.config.EditModeConfig;
import mezz.jei.library.config.RecipeCategorySortingConfig;
import mezz.jei.library.focus.FocusFactory;
import mezz.jei.library.helpers.CodecHelper;
import mezz.jei.library.ingredients.IngredientBlacklistInternal;
import mezz.jei.library.ingredients.IngredientVisibility;
import mezz.jei.library.recipes.RecipeCategoriesLookup;
import mezz.jei.library.recipes.RecipeManagerInternal;
import net.mezzdev.config.file.ConfigFileWatcherSettings;
import net.mezzdev.config.file.ConfigManager;
import net.minecraft.core.RegistryAccess;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.function.Consumer;

import com.mojang.serialization.Codec;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientSupplier;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.library.focus.Focus;

import mezz.jei.library.gui.recipes.supplier.builder.IngredientSupplierBuilder;
import mezz.jei.library.focus.FocusGroup;
import mezz.jei.library.ingredients.RecipeIngredientSupplier;
import mezz.jei.library.ingredients.subtypes.SubtypeInterpreters;
import mezz.jei.library.ingredients.subtypes.SubtypeManager;
import mezz.jei.library.load.registration.IngredientManagerBuilder;
import mezz.jei.library.recipes.InternalRecipeManagerPlugin;
import mezz.jei.library.recipes.RecipeCatalystBuilder;
import mezz.jei.library.recipes.collect.RecipeMap;
import mezz.jei.library.recipes.collect.RecipeTypeDataMap;
import mezz.jei.library.util.IngredientSupplierHelper;
import mezz.jei.library.util.RecipeDebugUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class InternalRecipeManagerPluginTest {
	private static final IIngredientType<TestIngredient> INGREDIENT_TYPE = new TestIngredientType("test");
	private static final IIngredientType<OtherTestIngredient> OTHER_INGREDIENT_TYPE = () -> OtherTestIngredient.class;
	private static final RecipeType<String> RECIPE_TYPE = RecipeType.create("jei", "internal_plugin_test", String.class);
	private static final TestIngredient CATALYST = new TestIngredient(1);
	private static final TestIngredient INPUT = new TestIngredient(2);
	private static final String FIRST_RECIPE = "first recipe";
	private static final String SECOND_RECIPE = "second recipe";
	private static final String THIRD_RECIPE = "third recipe";

	@BeforeAll
	static void setup() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void focusedCategoryLookupsSortMergedResultsAndRefreshConfigChanges(@TempDir Path directory) {
		IIngredientManager ingredientManager = createIngredientManager();
		RecipeType<String> alpha = RecipeType.create("test", "alpha", String.class);
		RecipeType<String> beta = RecipeType.create("test", "beta", String.class);
		RecipeType<String> gamma = RecipeType.create("test", "gamma", String.class);
		RecipeType<String> dynamic = RecipeType.create("test", "dynamic", String.class);
		IRecipeCategory<String> alphaCategory = matchingCategory(alpha);
		IRecipeCategory<String> betaCategory = matchingCategory(beta);
		IRecipeCategory<String> gammaCategory = matchingCategory(gamma);
		IRecipeCategory<String> dynamicCategory = matchingCategory(dynamic);
		List<String> ids = List.of("test:alpha", "test:beta", "test:gamma", "test:dynamic");
		var disabled = ConfigFileWatcherSettings.clientDefaults().withEnabled(false);
		var configManager = new ConfigManager("Merged category lookup test", disabled, disabled);
		var sorting = configManager.createInMemorySortingConfig(Comparator.<String>naturalOrder(), true);
		sorting.setSortedValues(ids, List.of("test:dynamic", "test:beta", "test:gamma", "test:alpha"));
		var codecHelper = new CodecHelper(ingredientManager, new FocusFactory(ingredientManager));
		var editMode = new EditModeConfig(new EditModeConfig.FileSerializer(directory.resolve("blacklist.json"), RegistryAccess.EMPTY, codecHelper), ingredientManager);
		var visibility = new IngredientVisibility(new IngredientBlacklistInternal(ingredientManager), new ClientToggleState(), editMode, ingredientManager);
		ImmutableListMultimap.Builder<RecipeType<?>, Consumer<IIngredientAcceptor<?>>> stations = ImmutableListMultimap.builder();
		stations.put(alpha, acceptor -> acceptor.addIngredient(INGREDIENT_TYPE, INPUT));
		stations.put(beta, acceptor -> acceptor.addIngredient(INGREDIENT_TYPE, INPUT));
		var manager = new RecipeManagerInternal(
			List.of(gammaCategory, alphaCategory, dynamicCategory, betaCategory), stations.build(), ingredientManager,
			new RecipeCategorySortingConfig(sorting), visibility
		);
		manager.addRecipes(alpha, List.of("alpha recipe"));
		manager.addRecipes(beta, List.of("beta recipe"));
		manager.addRecipes(gamma, List.of("gamma recipe"));
		var dynamicName = new java.util.concurrent.atomic.AtomicReference<>("dynamic recipe");
		var extras = new java.util.ArrayList<String>();
		manager.addPlugins(List.of(new IRecipeManagerPlugin() {
			@Override
			public <V> List<RecipeType<?>> getRecipeTypes(IFocus<V> focus) {
				if (focus.getRole() == RecipeIngredientRole.CATALYST) {
					return List.of();
				}
				return List.of(dynamic);
			}

			@Override
			public <T, V> List<T> getRecipes(IRecipeCategory<T> category, IFocus<V> focus) {
				if (focus.getRole() == RecipeIngredientRole.CATALYST) {
					return List.of();
				}
				return getRecipes(category);
			}

			@Override
			public <T> List<T> getRecipes(IRecipeCategory<T> category) {
				RecipeType<T> type = category.getRecipeType();
				if (type.equals(alpha))
					return extras.stream().<T>map(type.getRecipeClass()::cast).toList();
				if (type.equals(dynamic)) {
					return List.of(type.getRecipeClass().cast(dynamicName.get()));
				}
				return List.of();
			}
		}));
		var publicManager = new mezz.jei.library.recipes.RecipeManager(manager, ingredientManager, ImmutableListMultimap.of(), List.of());
		assertEquals(List.of("alpha recipe"), publicManager.getVisibleRecipes(alphaCategory));
		assertEquals(List.of("dynamic recipe"), publicManager.getVisibleRecipes(dynamicCategory));
		dynamicName.set("changed recipe");
		assertEquals(List.of("changed recipe"), publicManager.getVisibleRecipes(dynamicCategory));
		extras.addAll(List.of(new String("alpha recipe"), "extra", "extra"));
		assertEquals(List.of("alpha recipe", "extra"), publicManager.getVisibleRecipes(alphaCategory));
		extras.removeAll(List.of("extra"));
		manager.hideRecipes(alpha, List.of("alpha recipe"));
		assertTrue(publicManager.getVisibleRecipes(alphaCategory).isEmpty());
		extras.clear();
		manager.unhideRecipes(alpha, List.of("alpha recipe"));
		assertEquals(List.of("alpha recipe"), publicManager.getVisibleRecipes(alphaCategory));
		ITypedIngredient<TestIngredient> ingredient = typedIngredient(ingredientManager, INPUT);
		List<IFocus<?>> recipes = List.of(new Focus<>(RecipeIngredientRole.OUTPUT, ingredient));
		List<IFocus<?>> uses = List.of(
			new Focus<>(RecipeIngredientRole.INPUT, ingredient),
			new Focus<>(RecipeIngredientRole.CATALYST, ingredient)
		);
		try {
			assertEquals(List.of(dynamicCategory, betaCategory, gammaCategory, alphaCategory),
				new RecipeCategoriesLookup(manager, ingredientManager).limitFocus(recipes).get().toList());
			assertEquals(List.of(dynamicCategory, betaCategory, gammaCategory, alphaCategory),
				new RecipeCategoriesLookup(manager, ingredientManager).limitFocus(uses).get().toList());
			sorting.setSortedValues(ids, List.of("test:alpha", "test:dynamic", "test:beta"));
			assertEquals(List.of(alphaCategory, dynamicCategory, betaCategory),
				new RecipeCategoriesLookup(manager, ingredientManager).limitFocus(recipes).get().toList());
			assertEquals(List.of(alphaCategory, dynamicCategory, betaCategory),
				new RecipeCategoriesLookup(manager, ingredientManager).limitFocus(uses).get().toList());
			assertEquals(List.of(alphaCategory, dynamicCategory, betaCategory, gammaCategory),
				new RecipeCategoriesLookup(manager, ingredientManager).limitFocus(uses).includeHidden().get().toList());
			assertEquals(List.of(dynamicCategory, betaCategory),
				new RecipeCategoriesLookup(manager, ingredientManager).limitFocus(uses).limitTypes(List.of(beta, dynamic)).get().toList());

			var rows = java.util.stream.IntStream.range(0, 1024).mapToObj(i -> "row" + i).toList();
			manager.addRecipes(alpha, rows);
			var lookup = publicManager.createVisibleRecipeLookup(alphaCategory);
			assertTrue(lookup.advance(Long.MIN_VALUE).isEmpty());
			manager.hideRecipes(alpha, List.of("alpha recipe"));
			assertTrue(lookup.advance(Long.MIN_VALUE).isEmpty());
			assertEquals(rows, lookup.advance(Long.MAX_VALUE).orElseThrow());
			assertEquals(rows, publicManager.getVisibleRecipes(alphaCategory));
		} finally {
			manager.onRuntimeStopped();
		}
	}

	private static IRecipeCategory<String> matchingCategory(RecipeType<String> type) {
		return new TestRecipeCategory() {
			@Override
			public RecipeType<String> getRecipeType() {
				return type;
			}

			@Override
			public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {
				builder.addInputSlot().addIngredient(INGREDIENT_TYPE, INPUT);
				builder.addOutputSlot().addIngredient(INGREDIENT_TYPE, INPUT);
			}
		};
	}

	@Test
	void recipeLookupDoesNotReadRenderOnlyIngredients() {
		IIngredientManager ingredientManager = createIngredientManager();
		List<TestIngredient> fuels = unreadableIngredients();
		TestRecipeCategory category = new TestRecipeCategory() {
			@Override
			public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {
				builder.addInputSlot().addIngredient(INGREDIENT_TYPE, INPUT);
				builder.addSlot(RecipeIngredientRole.RENDER_ONLY, 1, 37)
					.setStandardSlotBackground()
					.addIngredients(INGREDIENT_TYPE, unreadableIngredients())
					.addIngredientsUnsafe(fuels);
				builder.addInvisibleIngredients(RecipeIngredientRole.RENDER_ONLY).addIngredientsUnsafe(fuels);
				builder.addOutputSlot().addIngredient(INGREDIENT_TYPE, CATALYST);
			}
		};

		RecipeIngredientSupplier ingredients = IngredientSupplierHelper.getIngredientSupplier(
			FIRST_RECIPE, category, ingredientManager,
			EnumSet.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT, RecipeIngredientRole.CATALYST)
		);
		EnumMap<RecipeIngredientRole, RecipeMap> roleMaps = createRoleMaps(ingredientManager);
		roleMaps.values().forEach(roleMap -> roleMap.addRecipe(RECIPE_TYPE, FIRST_RECIPE, ingredients));

		assertEquals(List.of(FIRST_RECIPE), roleMaps.get(RecipeIngredientRole.INPUT)
			.getRecipes(RECIPE_TYPE, typedIngredient(ingredientManager, INPUT)));
		assertEquals(List.of(FIRST_RECIPE), roleMaps.get(RecipeIngredientRole.OUTPUT)
			.getRecipes(RECIPE_TYPE, typedIngredient(ingredientManager, CATALYST)));
		assertEquals(List.of(), ingredients.getIngredients(RecipeIngredientRole.RENDER_ONLY));
	}

	@Test
	void fullIngredientCollectionPreservesRenderOnlyIngredientsWithoutIndexingThem() {
		IIngredientManager ingredientManager = createIngredientManager();
		TestRecipeCategory category = new TestRecipeCategory() {
			@Override
			public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {
				builder.addInputSlot().addIngredient(INGREDIENT_TYPE, INPUT);
				builder.addSlot(RecipeIngredientRole.RENDER_ONLY).addIngredient(INGREDIENT_TYPE, CATALYST);
			}
		};
		RecipeIngredientSupplier ingredients = IngredientSupplierHelper.getIngredientSupplier(
			FIRST_RECIPE, category, ingredientManager
		);
		EnumMap<RecipeIngredientRole, RecipeMap> roleMaps = createRoleMaps(ingredientManager);
		roleMaps.values().forEach(roleMap -> roleMap.addRecipe(RECIPE_TYPE, FIRST_RECIPE, ingredients));
		ITypedIngredient<TestIngredient> renderOnly = typedIngredient(ingredientManager, CATALYST);
		RecipeCatalystBuilder craftingStationBuilder = new RecipeCatalystBuilder(roleMaps.get(RecipeIngredientRole.CATALYST));
		RecipeTypeDataMap recipeTypeDataMap = new RecipeTypeDataMap(List.of(category), craftingStationBuilder.buildRecipeCategoryCatalysts());
		recipeTypeDataMap.get(RECIPE_TYPE).addRecipes(List.of(FIRST_RECIPE));
		InternalRecipeManagerPlugin plugin = new InternalRecipeManagerPlugin(ingredientManager, recipeTypeDataMap, roleMaps);
		Focus<TestIngredient> renderOnlyFocus = new Focus<>(RecipeIngredientRole.RENDER_ONLY, renderOnly);

		assertEquals(List.of(CATALYST), ingredients.getIngredients(RecipeIngredientRole.RENDER_ONLY).stream()
			.map(ITypedIngredient::getIngredient)
			.toList());
		assertEquals(List.of(), plugin.getRecipes(category, renderOnlyFocus));
		assertEquals(List.of(), plugin.getRecipeTypes(renderOnlyFocus));
		assertEquals(List.of(FIRST_RECIPE), roleMaps.get(RecipeIngredientRole.INPUT)
			.getRecipes(RECIPE_TYPE, typedIngredient(ingredientManager, INPUT)));
	}

	@Test
	void recipeDiagnosticsDoNotReadRenderOnlyIngredients() {
		TestRecipeCategory category = new TestRecipeCategory() {
			@Override
			public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {
				builder.addInputSlot().addIngredient(INGREDIENT_TYPE, INPUT);
				builder.addOutputSlot().addIngredient(INGREDIENT_TYPE, CATALYST);
				builder.addSlot(RecipeIngredientRole.RENDER_ONLY)
					.addIngredients(INGREDIENT_TYPE, unreadableIngredients());
			}
		};

		String diagnostic = RecipeDebugUtil.getDebugInfoFromRecipe(FIRST_RECIPE, category, createIngredientManager());

		assertTrue(diagnostic.contains(INPUT.toString()));
		assertTrue(diagnostic.contains(CATALYST.toString()));
	}

	@Test
	void renderOnlySlotsDoNotRestrictSearchableFocusLinks() {
		IIngredientManager ingredientManager = createIngredientManager();
		TestRecipeCategory category = new TestRecipeCategory() {
			@Override
			public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {
				var input = builder.addInputSlot().addIngredients(INGREDIENT_TYPE, List.of(INPUT, CATALYST));
				var output = builder.addOutputSlot().addIngredients(INGREDIENT_TYPE, List.of(INPUT, CATALYST));
				var renderOnly = builder.addSlot(RecipeIngredientRole.RENDER_ONLY)
					.addIngredients(INGREDIENT_TYPE, unreadableIngredients());
				builder.createFocusLink(List.of(input, renderOnly, output));
				builder.createFocusLink(renderOnly);
			}
		};
		RecipeIngredientSupplier ingredients = IngredientSupplierHelper.getIngredientSupplier(
			FIRST_RECIPE, category, ingredientManager,
			EnumSet.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT, RecipeIngredientRole.CATALYST)
		);

		assertEquals(1, ingredients.getFocusLinks().size());
		assertEquals(Set.of(0), ingredients.getFocusLinks().getFirst().getVisibleIngredientIndexes(
			FocusGroup.EMPTY,
			ingredientManager,
			ingredient -> ingredient.getIngredient().equals(INPUT)
		));
	}

	@Test
	void ingredientCollectionTracksOnlySelectedRoles() {
		List<Set<RecipeIngredientRole>> selections = List.of(
			Set.of(),
			Set.of(RecipeIngredientRole.INPUT),
			Set.of(RecipeIngredientRole.OUTPUT),
			Set.of(RecipeIngredientRole.CATALYST),
			Set.of(RecipeIngredientRole.RENDER_ONLY),
			Set.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT),
			EnumSet.allOf(RecipeIngredientRole.class)
		);
		for (Set<RecipeIngredientRole> roles : selections) {
			TestRecipeCategory category = new TestRecipeCategory() {
				@Override
				public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {
					for (RecipeIngredientRole role : EnumSet.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT, RecipeIngredientRole.CATALYST)) {
						List<TestIngredient> ingredients;
						if (roles.contains(role)) {
							ingredients = List.of(INPUT);
						} else {
							ingredients = unreadableIngredients();
						}
						builder.addSlot(role).addIngredients(INGREDIENT_TYPE, ingredients);
						builder.addInvisibleIngredients(role).addIngredients(INGREDIENT_TYPE, ingredients);
					}
				}
			};
			RecipeIngredientSupplier ingredients = IngredientSupplierHelper.getIngredientSupplier(
				FIRST_RECIPE, category, createIngredientManager(), roles
			);
			for (RecipeIngredientRole role : EnumSet.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT, RecipeIngredientRole.CATALYST)) {
				List<TestIngredient> expected;
				if (roles.contains(role)) {
					expected = List.of(INPUT, INPUT);
				} else {
					expected = List.of();
				}
				assertEquals(expected, ingredients.getIngredients(role).stream().map(ITypedIngredient::getIngredient).toList(), role.name());
			}
		}
	}

	@Test
	void selectedFocusLinksPreserveBlankPositions() {
		IIngredientManager ingredientManager = createIngredientManager();
		IngredientSupplierBuilder builder = new IngredientSupplierBuilder(ingredientManager, Set.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT));
		var input = builder.addInputSlot().addIngredients(INGREDIENT_TYPE, Arrays.asList(null, INPUT));
		var output = builder.addOutputSlot().addIngredients(INGREDIENT_TYPE, Arrays.asList(CATALYST, null));
		var renderOnly = builder.addSlot(RecipeIngredientRole.RENDER_ONLY).addIngredients(INGREDIENT_TYPE, unreadableIngredients());
		builder.createFocusLink(input, output, renderOnly);
		builder.createFocusLink(renderOnly);
		RecipeIngredientSupplier ingredients = builder.buildIngredientSupplier();

		assertEquals(List.of(INPUT), ingredients.getIngredients(RecipeIngredientRole.INPUT).stream()
			.map(ITypedIngredient::getIngredient).toList());
		assertTrue(ingredients.getIngredients(RecipeIngredientRole.RENDER_ONLY).isEmpty());
		assertEquals(1, ingredients.getFocusLinks().size());
		assertEquals(Set.of(1), ingredients.getFocusLinks().getFirst().getVisibleIngredientIndexes(
			FocusGroup.EMPTY, ingredientManager, ingredient -> ingredient.getIngredient().equals(INPUT)));
	}

	private static <T> List<T> unreadableIngredients() {
		return new AbstractList<>() {
			@Override
			public T get(int index) {
				throw new AssertionError("Unselected ingredient roles must not be read");
			}

			@Override
			public int size() {
				return 100_000;
			}
		};
	}

	@Test
	public void catalystFocusDoesNotDuplicateRecipeWhenIngredientIsAlsoCatalyst() {
		// Setup: one recipe has the focused ingredient as a catalyst role and as the category catalyst.
		PluginFixture fixture = createFixture(List.of(FIRST_RECIPE), List.of(CATALYST));
		ITypedIngredient<TestIngredient> catalyst = fixture.typedIngredient(CATALYST);
		fixture.addRecipeIngredients(FIRST_RECIPE, RecipeIngredientRole.CATALYST, catalyst);

		// Operation: request recipes for the catalyst through the internal focused lookup path.
		List<String> recipes = fixture.getRecipes(RecipeIngredientRole.CATALYST, catalyst);

		// Assertions: the recipe is returned once, not once from ingredients and once from catalysts.
		assertEquals(List.of(FIRST_RECIPE), recipes);
	}

	@Test
	public void catalystFocusReturnsAllCategoryRecipesForCatalyst() {
		// Setup: the focused ingredient is registered as the category catalyst but is not a recipe ingredient.
		PluginFixture fixture = createFixture(List.of(FIRST_RECIPE, SECOND_RECIPE), List.of(CATALYST));
		ITypedIngredient<TestIngredient> catalyst = fixture.typedIngredient(CATALYST);

		// Operation: request recipes for the catalyst through the internal focused lookup path.
		List<String> recipes = fixture.getRecipes(RecipeIngredientRole.CATALYST, catalyst);

		// Assertions: catalyst lookup expands to all recipes in the category.
		assertEquals(List.of(FIRST_RECIPE, SECOND_RECIPE), recipes);
	}

	@Test
	public void catalystFocusReturnsDirectRecipeForNonCatalyst() {
		// Setup: the focused ingredient appears in a recipe but is not registered as a category catalyst.
		PluginFixture fixture = createFixture(List.of(FIRST_RECIPE, SECOND_RECIPE), List.of(CATALYST));
		ITypedIngredient<TestIngredient> input = fixture.typedIngredient(INPUT);
		fixture.addRecipeIngredients(FIRST_RECIPE, RecipeIngredientRole.CATALYST, input);

		// Operation: request recipes for the non-catalyst ingredient.
		List<String> recipes = fixture.getRecipes(RecipeIngredientRole.CATALYST, input);

		// Assertions: direct recipe matches still work without expanding to the whole category.
		assertEquals(List.of(FIRST_RECIPE), recipes);
	}

	@Test
	public void inputFocusDoesNotUseCatalystExpansion() {
		// Setup: the focused ingredient is a category catalyst, and a recipe also uses it as an input.
		PluginFixture fixture = createFixture(List.of(FIRST_RECIPE, SECOND_RECIPE), List.of(CATALYST));
		ITypedIngredient<TestIngredient> catalyst = fixture.typedIngredient(CATALYST);
		fixture.addRecipeIngredients(FIRST_RECIPE, RecipeIngredientRole.INPUT, catalyst);

		// Operation: request input-focused recipes for the catalyst.
		List<String> recipes = fixture.getRecipes(RecipeIngredientRole.INPUT, catalyst);

		// Assertions: input lookup returns only input matches, not every recipe for the catalyst category.
		assertEquals(List.of(FIRST_RECIPE), recipes);
	}

	@Test
	public void catalystFocusMergesDirectAndCatalystRecipesWithoutDuplicates() {
		// Setup: two recipes match directly and all three recipes match through the category catalyst.
		PluginFixture fixture = createFixture(List.of(FIRST_RECIPE, SECOND_RECIPE, THIRD_RECIPE), List.of(CATALYST));
		ITypedIngredient<TestIngredient> catalyst = fixture.typedIngredient(CATALYST);
		fixture.addRecipeIngredients(FIRST_RECIPE, RecipeIngredientRole.CATALYST, catalyst);
		fixture.addRecipeIngredients(SECOND_RECIPE, RecipeIngredientRole.CATALYST, catalyst);

		// Operation: request recipes for the catalyst through the internal focused lookup path.
		List<String> recipes = fixture.getRecipes(RecipeIngredientRole.CATALYST, catalyst);

		// Assertions: directly matched recipes keep their order, and category expansion only adds missing recipes.
		assertEquals(List.of(FIRST_RECIPE, SECOND_RECIPE, THIRD_RECIPE), recipes);
	}

	@Test
	public void duplicateIngredientEntriesInOneRecipeReturnOneRecipe() {
		// Setup: one recipe contains the same focused ingredient more than once for the same role.
		PluginFixture fixture = createFixture(List.of(FIRST_RECIPE), List.of());
		ITypedIngredient<TestIngredient> input = fixture.typedIngredient(INPUT);
		fixture.addRecipeIngredients(FIRST_RECIPE, RecipeIngredientRole.INPUT, input, input);

		// Operation: request recipes for the duplicated ingredient.
		List<String> recipes = fixture.getRecipes(RecipeIngredientRole.INPUT, input);

		// Assertions: duplicate ingredient entries inside one recipe do not duplicate the recipe result.
		assertEquals(List.of(FIRST_RECIPE), recipes);
	}

	@Test
	public void ingredientUidsAreScopedToTheirIngredientType() {
		IIngredientManager ingredientManager = createIngredientManager();
		RecipeMap roleMap = createRoleMaps(ingredientManager).get(RecipeIngredientRole.INPUT);
		ITypedIngredient<TestIngredient> input = typedIngredient(ingredientManager, INPUT);
		ITypedIngredient<OtherTestIngredient> otherInput = ingredientManager.createTypedIngredient(
				OTHER_INGREDIENT_TYPE,
				new OtherTestIngredient(INPUT.number()),
				false
			)
			.orElseThrow();
		IIngredientSupplier ingredientSupplier = role -> {
			if (role == RecipeIngredientRole.INPUT) {
				return List.of(input);
			}
			return List.of();
		};
		roleMap.addRecipe(RECIPE_TYPE, FIRST_RECIPE, ingredientSupplier);

		assertEquals(List.of(), roleMap.getRecipes(RECIPE_TYPE, otherInput));
	}

	@Test
	public void equalIngredientTypesShareRecipeUidRows() {
		IIngredientType<TestIngredient> equalButDistinctType = new TestIngredientType("test");
		assertNotSame(INGREDIENT_TYPE, equalButDistinctType);

		IIngredientManager ingredientManager = createIngredientManager();
		RecipeMap roleMap = createRoleMaps(ingredientManager).get(RecipeIngredientRole.INPUT);
		ITypedIngredient<TestIngredient> input = typedIngredient(ingredientManager, INPUT);
		ITypedIngredient<TestIngredient> equalTypeInput = ingredientManager.createTypedIngredient(equalButDistinctType, INPUT, false)
			.orElseThrow();
		IIngredientSupplier ingredientSupplier = role -> {
			if (role == RecipeIngredientRole.INPUT) {
				return List.of(input);
			}
			return List.of();
		};
		roleMap.addRecipe(RECIPE_TYPE, FIRST_RECIPE, ingredientSupplier);

		assertEquals(List.of(FIRST_RECIPE), roleMap.getRecipes(RECIPE_TYPE, equalTypeInput));
	}

	private static PluginFixture createFixture(List<String> recipes, List<TestIngredient> catalysts) {
		IIngredientManager ingredientManager = createIngredientManager();
		EnumMap<RecipeIngredientRole, RecipeMap> roleMaps = createRoleMaps(ingredientManager);
		TestRecipeCategory recipeCategory = new TestRecipeCategory();
		List<ITypedIngredient<?>> typedCatalysts = catalysts.stream()
			.<ITypedIngredient<?>>map(ingredient -> typedIngredient(ingredientManager, ingredient))
			.toList();
		RecipeCatalystBuilder recipeCatalystBuilder = new RecipeCatalystBuilder(roleMaps.get(RecipeIngredientRole.CATALYST));
		recipeCatalystBuilder.addCategoryCatalysts(recipeCategory, typedCatalysts);

		RecipeTypeDataMap recipeTypeDataMap = new RecipeTypeDataMap(
			List.of(recipeCategory),
			recipeCatalystBuilder.buildRecipeCategoryCatalysts()
		);
		recipeTypeDataMap.get(RECIPE_TYPE).addRecipes(recipes);

		InternalRecipeManagerPlugin plugin = new InternalRecipeManagerPlugin(
			ingredientManager,
			recipeTypeDataMap,
			roleMaps
		);
		return new PluginFixture(ingredientManager, roleMaps, recipeCategory, plugin);
	}

	@Test
	public void recipeMaterialsReuseRegistrationAndRespectInvalidation() throws Exception {
		IIngredientManager ingredients = createIngredientManager();
		var calls = new java.util.concurrent.atomic.AtomicInteger();
		var handled = new java.util.concurrent.atomic.AtomicBoolean(true);
		var entered = new java.util.concurrent.CountDownLatch(1);
		var release = new java.util.concurrent.CountDownLatch(1);
		var partialFailure = new java.util.concurrent.atomic.AtomicBoolean(true);
		var candidates = new java.util.concurrent.atomic.AtomicReference<>(List.of(INPUT, CATALYST, INPUT));
		TestRecipeCategory category = new TestRecipeCategory() {
			@Override
			public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {
				calls.incrementAndGet();
				if (recipe.equals("blocked")) {
					entered.countDown();
					try {
						org.junit.jupiter.api.Assertions.assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS));
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new AssertionError(e);
					}
				}
				builder.addSlot(RecipeIngredientRole.INPUT).addIngredients(INGREDIENT_TYPE, candidates.get());
				if (recipe.equals("partial") && partialFailure.getAndSet(false))
					throw new IllegalStateException("fixture extraction stopped");
				builder.addSlot(RecipeIngredientRole.OUTPUT).addIngredient(INGREDIENT_TYPE, CATALYST);
				builder.addInvisibleIngredients(RecipeIngredientRole.CATALYST).addIngredient(INGREDIENT_TYPE, INPUT);
				builder.addSlot(RecipeIngredientRole.RENDER_ONLY).addIngredient(INGREDIENT_TYPE, CATALYST);
			}

			@Override
			public boolean isHandled(String recipe) {
				return handled.get();
			}

			@Override
			public ResourceLocation getRegistryName(String recipe) {
				return recipe.equals("partial") ? null : ResourceLocation.parse("test:shared_recipe_id");
			}
		};
		var visibility = (mezz.jei.api.runtime.IIngredientVisibility) java.lang.reflect.Proxy.newProxyInstance(
			getClass().getClassLoader(), new Class<?>[]{mezz.jei.api.runtime.IIngredientVisibility.class},
			(instance, method, arguments) -> method.getReturnType() == boolean.class ? true : null);
		var disabledWatcher = ConfigFileWatcherSettings.clientDefaults().withEnabled(false);
		var configManager = new ConfigManager("Recipe material cache test", disabledWatcher, disabledWatcher);
		var internal = new mezz.jei.library.recipes.RecipeManagerInternal(List.of(category), com.google.common.collect.ImmutableListMultimap.of(),
			ingredients, new RecipeCategorySortingConfig(configManager.createInMemorySortingConfig(Comparator.<String>naturalOrder(), true)), visibility);
		var manager = new mezz.jei.library.recipes.RecipeManager(internal, ingredients, com.google.common.collect.ImmutableListMultimap.of(), List.of());
		String first = new String("same");
		String second = new String("same");
		internal.addRecipes(RECIPE_TYPE, List.of(first, second));
		assertEquals(2, calls.get());
		IIngredientSupplier inputs = manager.getRecipeIngredients(category, first, Set.of(RecipeIngredientRole.INPUT));
		assertEquals(3, inputs.getIngredients(RecipeIngredientRole.INPUT).size());
		assertTrue(inputs.getIngredients(RecipeIngredientRole.OUTPUT).isEmpty());
		assertTrue(inputs.getIngredients(RecipeIngredientRole.RENDER_ONLY).isEmpty());
		assertEquals(2, calls.get(), "registered lookup roles must reuse the registration extraction");
		candidates.set(unreadableIngredients());
		IIngredientSupplier materials = manager.getRecipeIngredients(category, first);
		org.junit.jupiter.api.Assertions.assertSame(materials, manager.getRecipeIngredients(category, first));
		assertNotSame(materials, manager.getRecipeIngredients(category, second));
		assertEquals(4, calls.get(), "all-role queries lazily fill the render-only role omitted during registration");
		assertEquals(List.of(CATALYST), materials.getIngredients(RecipeIngredientRole.RENDER_ONLY).stream().map(ITypedIngredient::getIngredient).toList());
		IIngredientSupplier outputs = manager.getRecipeIngredients(category, first, Set.of(RecipeIngredientRole.OUTPUT));
		assertTrue(outputs.getIngredients(RecipeIngredientRole.INPUT).isEmpty());
		assertEquals(List.of(CATALYST), outputs.getIngredients(RecipeIngredientRole.OUTPUT).stream().map(ITypedIngredient::getIngredient).toList());
		assertEquals(4, calls.get(), "subset queries reuse the complete cache without exposing other roles");
		assertEquals(List.of(INPUT, CATALYST, INPUT), materials.getIngredients(RecipeIngredientRole.INPUT).stream().map(ITypedIngredient::getIngredient).toList());
		assertEquals(List.of(INPUT), materials.getIngredients(RecipeIngredientRole.CATALYST).stream().map(ITypedIngredient::getIngredient).toList());
		org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class, () -> materials.getIngredients(RecipeIngredientRole.INPUT).clear());

		candidates.set(List.of(CATALYST));
		internal.hideRecipes(RECIPE_TYPE, List.of(first));
		internal.unhideRecipes(RECIPE_TYPE, List.of(first));
		assertEquals(1, manager.getRecipeIngredients(category, first).getIngredients(RecipeIngredientRole.INPUT).size());
		assertEquals(5, calls.get());
		assertEquals(3, manager.getRecipeIngredients(category, second).getIngredients(RecipeIngredientRole.INPUT).size());
		manager.invalidateRecipeMaterials();
		assertEquals(1, manager.getRecipeIngredients(category, second).getIngredients(RecipeIngredientRole.INPUT).size());
		assertEquals(6, calls.get());

		String dynamic = "dynamic";
		handled.set(false);
		org.junit.jupiter.api.Assertions.assertTrue(manager.getRecipeIngredients(category, dynamic).getIngredients(RecipeIngredientRole.OUTPUT).isEmpty());
		handled.set(true);
		assertEquals(1, manager.getRecipeIngredients(category, dynamic).getIngredients(RecipeIngredientRole.OUTPUT).size());
		manager.getRecipeIngredients(category, dynamic);
		assertEquals(7, calls.get(), "unhandled recipes must not become permanent empty cached results");
		TestRecipeCategory otherCategory = new TestRecipeCategory();
		org.junit.jupiter.api.Assertions.assertTrue(manager.getRecipeIngredients(otherCategory, dynamic).getIngredients(RecipeIngredientRole.INPUT).isEmpty());

		candidates.set(java.util.Collections.nCopies(65_536, INPUT));
		assertEquals(65_536, manager.getRecipeIngredients(category, "oversized").getIngredients(RecipeIngredientRole.INPUT).size());
		manager.getRecipeIngredients(category, "oversized");
		assertEquals(9, calls.get(), "oversized dynamic recipes must not remain in the bounded cache");
		candidates.set(List.of(INPUT));
		manager.onRuntimeStopped();
		manager.getRecipeIngredients(category, dynamic);
		assertEquals(10, calls.get());
		try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
			var result = worker.submit(() -> manager.getRecipeIngredients(category, "blocked"));
			try {
				org.junit.jupiter.api.Assertions.assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
				manager.invalidateRecipeMaterials();
			} finally {
				release.countDown();
			}
			result.get(5, java.util.concurrent.TimeUnit.SECONDS);
			manager.getRecipeIngredients(category, "blocked");
			assertEquals(12, calls.get(), "an extraction racing with invalidation must not refill the cleared cache");
		}
		String partial = "partial";
		internal.addRecipes(RECIPE_TYPE, List.of(partial));
		org.junit.jupiter.api.Assertions.assertNull(manager.getRegisteredRecipeMaterials(category, partial));
		assertEquals(1, manager.getRecipeIngredients(category, partial).getIngredients(RecipeIngredientRole.OUTPUT).size());
		assertEquals(14, calls.get(), "an incomplete registered layout must be retried through the dynamic path");
		org.junit.jupiter.api.Assertions.assertNotNull(manager.getCachedDynamicMaterials(category, partial, Set.of(RecipeIngredientRole.OUTPUT)));
		long revision = manager.getRecipeMaterialRevision();
		internal.hideRecipeCategory(RECIPE_TYPE);
		assertTrue(manager.getRecipeMaterialRevision() > revision);
		revision = manager.getRecipeMaterialRevision();
		internal.unhideRecipeCategory(RECIPE_TYPE);
		assertTrue(manager.getRecipeMaterialRevision() > revision);
	}

	private static EnumMap<RecipeIngredientRole, RecipeMap> createRoleMaps(IIngredientManager ingredientManager) {
		EnumMap<RecipeIngredientRole, RecipeMap> roleMaps = new EnumMap<>(RecipeIngredientRole.class);
		for (RecipeIngredientRole role : EnumSet.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT, RecipeIngredientRole.CATALYST)) {
			roleMaps.put(role, new RecipeMap(ingredientManager, role));
		}
		return roleMaps;
	}

	private static IIngredientManager createIngredientManager() {
		SubtypeManager subtypeManager = new SubtypeManager(new SubtypeInterpreters());
		IngredientManagerBuilder builder = new IngredientManagerBuilder(subtypeManager, DummyColorHelper.INSTANCE);
		builder.register(
			INGREDIENT_TYPE,
			List.of(CATALYST, INPUT),
			new TestIngredientHelper(),
			new TestIngredientRenderer(),
			Codec.INT.xmap(TestIngredient::new, TestIngredient::number)
		);
		builder.register(
			OTHER_INGREDIENT_TYPE,
			List.of(new OtherTestIngredient(INPUT.number())),
			new OtherTestIngredientHelper(),
			new OtherTestIngredientRenderer(),
			Codec.INT.xmap(OtherTestIngredient::new, OtherTestIngredient::number)
		);
		return builder.build();
	}

	private static ITypedIngredient<TestIngredient> typedIngredient(IIngredientManager ingredientManager, TestIngredient ingredient) {
		return ingredientManager.createTypedIngredient(INGREDIENT_TYPE, ingredient, false)
			.orElseThrow();
	}

	private record PluginFixture(
		IIngredientManager ingredientManager,
		EnumMap<RecipeIngredientRole, RecipeMap> roleMaps,
		TestRecipeCategory recipeCategory,
		InternalRecipeManagerPlugin plugin
	) {
		private ITypedIngredient<TestIngredient> typedIngredient(TestIngredient ingredient) {
			return InternalRecipeManagerPluginTest.typedIngredient(ingredientManager, ingredient);
		}

		@SafeVarargs
		private final void addRecipeIngredients(String recipe, RecipeIngredientRole role, ITypedIngredient<?>... ingredients) {
			IIngredientSupplier ingredientSupplier = queriedRole -> {
				if (queriedRole == role) {
					return List.of(ingredients);
				}
				return List.of();
			};
			roleMaps.get(role).addRecipe(RECIPE_TYPE, recipe, ingredientSupplier);
		}

		private List<String> getRecipes(RecipeIngredientRole role, ITypedIngredient<TestIngredient> ingredient) {
			Focus<TestIngredient> focus = new Focus<>(role, ingredient);
			return plugin.getRecipes(recipeCategory, focus);
		}
	}

	private record TestIngredient(int number) {
	}

	private record TestIngredientType(String id) implements IIngredientType<TestIngredient> {
		@Override
		public Class<? extends TestIngredient> getIngredientClass() {
			return TestIngredient.class;
		}
	}

	private record OtherTestIngredient(int number) {
	}

	private static class TestIngredientHelper implements IIngredientHelper<TestIngredient> {
		@Override
		public IIngredientType<TestIngredient> getIngredientType() {
			return INGREDIENT_TYPE;
		}

		@Override
		public String getDisplayName(TestIngredient ingredient) {
			return "Ingredient " + ingredient.number();
		}

		@Override
		public String getUniqueId(TestIngredient ingredient, UidContext context) {
			return Integer.toString(ingredient.number());
		}

		@Override
		public Object getUid(TestIngredient ingredient, UidContext context) {
			return ingredient.number();
		}

		@Override
		public ResourceLocation getResourceLocation(TestIngredient ingredient) {
			return ResourceLocation.fromNamespaceAndPath("test", Integer.toString(ingredient.number()));
		}

		@Override
		public TestIngredient copyIngredient(TestIngredient ingredient) {
			return ingredient;
		}

		@Override
		public String getErrorInfo(@Nullable TestIngredient ingredient) {
			return String.valueOf(ingredient);
		}
	}

	private static class TestIngredientRenderer implements IIngredientRenderer<TestIngredient> {
		@Override
		public void render(GuiGraphics guiGraphics, TestIngredient ingredient) {

		}

		@Override
		@Deprecated(since = "19.49.0", forRemoval = true)
		@SuppressWarnings("removal")
		public List<Component> getTooltip(TestIngredient ingredient, TooltipFlag tooltipFlag) {
			return getTooltip(ingredient, Item.TooltipContext.EMPTY, null, tooltipFlag);
		}

		@Override
		@Deprecated(since = "19.49.0", forRemoval = true)
		@SuppressWarnings("removal")
		public void getTooltip(ITooltipBuilder tooltip, TestIngredient ingredient, TooltipFlag tooltipFlag) {
			getTooltip(tooltip, ingredient, Item.TooltipContext.EMPTY, null, tooltipFlag);
		}

		@Override
		public List<Component> getTooltip(TestIngredient ingredient, Item.TooltipContext tooltipContext, @Nullable Player player, TooltipFlag tooltipFlag) {
			return List.of(Component.literal(Integer.toString(ingredient.number())));
		}
	}

	private static class OtherTestIngredientHelper implements IIngredientHelper<OtherTestIngredient> {
		@Override
		public IIngredientType<OtherTestIngredient> getIngredientType() {
			return OTHER_INGREDIENT_TYPE;
		}

		@Override
		public String getDisplayName(OtherTestIngredient ingredient) {
			return "Other Ingredient " + ingredient.number();
		}

		@Override
		public String getUniqueId(OtherTestIngredient ingredient, UidContext context) {
			return Integer.toString(ingredient.number());
		}

		@Override
		public Object getUid(OtherTestIngredient ingredient, UidContext context) {
			return ingredient.number();
		}

		@Override
		public ResourceLocation getResourceLocation(OtherTestIngredient ingredient) {
			return ResourceLocation.fromNamespaceAndPath("test_other", Integer.toString(ingredient.number()));
		}

		@Override
		public OtherTestIngredient copyIngredient(OtherTestIngredient ingredient) {
			return ingredient;
		}

		@Override
		public String getErrorInfo(@Nullable OtherTestIngredient ingredient) {
			return String.valueOf(ingredient);
		}
	}

	private static class OtherTestIngredientRenderer implements IIngredientRenderer<OtherTestIngredient> {
		@Override
		public void render(GuiGraphics guiGraphics, OtherTestIngredient ingredient) {
		}

		@Override
		@Deprecated(since = "19.49.0", forRemoval = true)
		@SuppressWarnings("removal")
		public List<Component> getTooltip(OtherTestIngredient ingredient, TooltipFlag tooltipFlag) {
			return getTooltip(ingredient, Item.TooltipContext.EMPTY, null, tooltipFlag);
		}

		@Override
		@Deprecated(since = "19.49.0", forRemoval = true)
		@SuppressWarnings("removal")
		public void getTooltip(ITooltipBuilder tooltip, OtherTestIngredient ingredient, TooltipFlag tooltipFlag) {
			getTooltip(tooltip, ingredient, Item.TooltipContext.EMPTY, null, tooltipFlag);
		}

		@Override
		public List<Component> getTooltip(OtherTestIngredient ingredient, Item.TooltipContext tooltipContext, @Nullable Player player, TooltipFlag tooltipFlag) {
			return List.of(Component.literal(Integer.toString(ingredient.number())));
		}
	}

	private static class TestRecipeCategory implements IRecipeCategory<String> {
		@Override
		public RecipeType<String> getRecipeType() {
			return RECIPE_TYPE;
		}

		@Override
		public Component getTitle() {
			return Component.literal("Internal Plugin Test");
		}

		@Override
		public int getWidth() {
			return 1;
		}

		@Override
		public int getHeight() {
			return 1;
		}

		@Override
		public @Nullable IDrawable getIcon() {
			return null;
		}

		@Override
		public void setRecipe(IRecipeLayoutBuilder builder, String recipe, IFocusGroup focuses) {

		}
	}
}
