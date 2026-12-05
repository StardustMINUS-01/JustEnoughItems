package mezz.jei.library.recipes;

import mezz.jei.api.ingredients.IIngredientSupplier;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableListMultimap;
import mezz.jei.library.ingredients.RecipeIngredientSupplier;
import mezz.jei.library.ingredients.RecipeIngredientSupplier.FocusLink;
import mezz.jei.api.gui.builder.IIngredientAcceptor;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.advanced.IRecipeManagerPlugin;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.category.extensions.IRecipeCategoryDecorator;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IIngredientVisibility;
import mezz.jei.common.util.ErrorUtil;
import mezz.jei.library.config.RecipeCategorySortingConfig;
import mezz.jei.library.config.RecipeCategorySortingConfig.Snapshot;
import mezz.jei.library.ingredients.SimpleIngredientAcceptor;
import mezz.jei.library.recipes.collect.RecipeMap;
import mezz.jei.library.recipes.collect.RecipeTypeData;
import mezz.jei.library.recipes.collect.RecipeTypeDataMap;
import mezz.jei.library.util.IngredientSupplierHelper;
import mezz.jei.library.util.RecipeDebugUtil;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

public class RecipeManagerInternal implements IIngredientVisibility.IListener {
	private static final Logger LOGGER = LogManager.getLogger();

	@Unmodifiable
	private final List<IRecipeCategory<?>> recipeCategories;
	private final IIngredientManager ingredientManager;
	private final RecipeTypeDataMap recipeTypeDataMap;
	private final Comparator<IRecipeCategory<?>> recipeCategoryComparator;
	private final EnumMap<RecipeIngredientRole, RecipeMap> recipeMaps;
	private final PluginManager pluginManager;
	private final Set<RecipeType<?>> hiddenRecipeTypes = new HashSet<>();
	private final RecipeMaterialCache recipeMaterialCache = new RecipeMaterialCache();
	private final IIngredientVisibility ingredientVisibility;
	private ImmutableListMultimap<RecipeType<?>, IRecipeCategoryDecorator<?>> recipeCategoryDecorators;
	private final RecipeCategorySortingConfig recipeCategorySortingConfig;
	private final List<RecipeType<?>> recipeTypes;
	@Nullable
	private Snapshot recipeCategorySortingSnapshot;
	private final Runnable removeRecipeCategorySortingConfigChangeListener;

	private long visibilityRevision;
	private final java.util.Map<RecipeType<?>, VisibleRecipes<?>> visibleLists = new java.util.HashMap<>();
	private record VisibleRecipes<T>(List<T> visible, Set<T> registered) {}

	@Nullable
	@Unmodifiable
	private List<IRecipeCategory<?>> recipeCategoriesVisibleCache = null;

	public RecipeManagerInternal(
		List<IRecipeCategory<?>> recipeCategories,
		ImmutableListMultimap<RecipeType<?>, Consumer<IIngredientAcceptor<?>>> recipeCatalysts,
		IIngredientManager ingredientManager,
		RecipeCategorySortingConfig recipeCategorySortingConfig,
		IIngredientVisibility ingredientVisibility
	) {
		ErrorUtil.checkNotEmpty(recipeCategories, "recipeCategories");

		this.recipeCategoryDecorators = ImmutableListMultimap.of();
		this.ingredientManager = ingredientManager;
		this.ingredientVisibility = ingredientVisibility;
		this.ingredientVisibility.registerListener(this);
		this.recipeCategorySortingConfig = recipeCategorySortingConfig;
		this.removeRecipeCategorySortingConfigChangeListener = this.recipeCategorySortingConfig.addChangeListener(
			this::onRecipeCategorySortingConfigChanged
		);

		this.recipeTypes = recipeCategories.stream()
			.<RecipeType<?>>map(IRecipeCategory::getRecipeType)
			.toList();

		this.recipeMaps = new EnumMap<>(RecipeIngredientRole.class);
		for (RecipeIngredientRole role : EnumSet.of(RecipeIngredientRole.INPUT, RecipeIngredientRole.OUTPUT, RecipeIngredientRole.CATALYST)) {
			RecipeMap recipeMap = new RecipeMap(ingredientManager, role);
			this.recipeMaps.put(role, recipeMap);
		}

		Comparator<RecipeType<?>> recipeTypeComparator = (first, second) -> getRecipeCategorySortingSnapshot().getComparator().compare(first, second);
		this.recipeCategoryComparator = Comparator.comparing(IRecipeCategory::getRecipeType, recipeTypeComparator);
		this.recipeCategories = recipeCategories.stream()
			.sorted(this.recipeCategoryComparator)
			.toList();

		RecipeCatalystBuilder recipeCatalystBuilder = new RecipeCatalystBuilder(this.recipeMaps.get(RecipeIngredientRole.CATALYST));
		for (IRecipeCategory<?> recipeCategory : recipeCategories) {
			RecipeType<?> recipeType = recipeCategory.getRecipeType();
			List<Consumer<IIngredientAcceptor<?>>> categoryCatalysts = recipeCatalysts.get(recipeType);
			recipeCatalystBuilder.addCategoryCatalysts(
				recipeCategory,
				categoryCatalysts,
				this::resolveRecipeCatalyst
			);
		}
		ImmutableListMultimap<IRecipeCategory<?>, Consumer<IIngredientAcceptor<?>>> recipeCategoryCatalystsMap = recipeCatalystBuilder.buildRecipeCategoryCatalysts();
		this.recipeTypeDataMap = new RecipeTypeDataMap(recipeCategories, recipeCategoryCatalystsMap);

		IRecipeManagerPlugin internalRecipeManagerPlugin = new InternalRecipeManagerPlugin(
			ingredientManager,
			recipeTypeDataMap,
			recipeMaps
		);
		this.pluginManager = new PluginManager(internalRecipeManagerPlugin);
	}

	public void addPlugins(List<IRecipeManagerPlugin> plugins) {
		this.pluginManager.addAll(plugins);
	}

	public void addDecorators(ImmutableListMultimap<RecipeType<?>, IRecipeCategoryDecorator<?>> decorators) {
		this.recipeCategoryDecorators = decorators;
	}

	public <T> void addRecipes(RecipeType<T> recipeType, List<T> recipes) {
		LOGGER.debug("Adding recipes: {}", recipeType);
		RecipeTypeData<T> recipeTypeData = recipeTypeDataMap.get(recipeType);
		IRecipeCategory<T> recipeCategory = recipeTypeData.getRecipeCategory();
		Set<T> hiddenRecipes = recipeTypeData.getHiddenRecipes();

		List<T> addedRecipes = new ArrayList<>(recipes.size());
		for (T recipe : recipes) {
			RecipeIngredientSupplier ingredientSupplier = addRecipe(recipeCategory, recipe, hiddenRecipes);
			if (ingredientSupplier != null) {
				recipeTypeData.addFocusLinks(recipe, ingredientSupplier.getFocusLinks());
				addedRecipes.add(recipe);
			}
		}

		if (!addedRecipes.isEmpty()) {
			recipeTypeData.addRecipes(addedRecipes);
			recipeCategoriesVisibleCache = null;
			visibleLists.clear();
		}
	}

	private <T> @Nullable RecipeIngredientSupplier addRecipe(IRecipeCategory<T> recipeCategory, T recipe, Set<T> hiddenRecipes) {
		recipeMaterialCache.invalidate(recipeCategory, recipe);
		RecipeType<T> recipeType = recipeCategory.getRecipeType();
		if (hiddenRecipes.contains(recipe)) {
			if (LOGGER.isDebugEnabled()) {
				String recipeInfo = RecipeDebugUtil.getDebugInfoFromRecipe(recipe, recipeCategory, ingredientManager);
				LOGGER.debug("Recipe not added because it is hidden: {}", recipeInfo);
			}
			return null;
		}
		if (!recipeCategory.isHandled(recipe)) {
			if (LOGGER.isDebugEnabled()) {
				String recipeInfo = RecipeDebugUtil.getDebugInfoFromRecipe(recipe, recipeCategory, ingredientManager);
				LOGGER.debug("Recipe not added because the recipe category cannot handle it: {}", recipeInfo);
			}
			return null;
		}
		IngredientSupplierHelper.Extraction extraction = IngredientSupplierHelper.extractIngredients(recipe, recipeCategory, ingredientManager, recipeMaps.keySet());
		RecipeIngredientSupplier ingredientSupplier = extraction.supplier();

		try {
			for (RecipeMap recipeMap : recipeMaps.values()) {
				recipeMap.addRecipe(recipeType, recipe, ingredientSupplier);
			}
			if (extraction.complete()) {
				recipeMaterialCache.register(recipeCategory, recipe, ingredientSupplier, recipeMaps.keySet());
			}
			return ingredientSupplier;
		} catch (RuntimeException | LinkageError e) {
			String recipeInfo = RecipeDebugUtil.getDebugInfoFromRecipe(recipe, recipeCategory, ingredientManager);
			LOGGER.error("Found a broken recipe, failed to addRecipe: {}\n", recipeInfo, e);
			return null;
		}
	}

	public <T> IIngredientSupplier getRecipeIngredients(IRecipeCategory<T> category, T recipe) {
		return getRecipeIngredients(category, recipe, EnumSet.allOf(RecipeIngredientRole.class));
	}

	public <T> IIngredientSupplier getRecipeIngredients(IRecipeCategory<T> category, T recipe, Set<RecipeIngredientRole> roles) {
		return recipeMaterialCache.getIngredients(category, recipe, ingredientManager, roles);
	}

	long getRecipeVisibilityRevision() { return visibilityRevision; }

	List<IRecipeCategory<?>> getRegisteredCategories() {
		return recipeCategories;
	}

	int getRegisteredRecipeCount(IRecipeCategory<?> category) {
		return recipeTypeDataMap.get(category.getRecipeType()).getRecipeCount();
	}

	<T> List<T> getRegisteredRecipes(IRecipeCategory<T> category, int minimumSize) {
		return recipeTypeDataMap.get(category.getRecipeType()).snapshotRecipes(minimumSize);
	}

	RecipeMaterialCache materialCache() {
		return recipeMaterialCache;
	}

	public void invalidateRecipeMaterials() {
		recipeMaterialCache.invalidateAll();
		visibleLists.clear();
	}

	public boolean isCategoryHidden(IRecipeCategory<?> recipeCategory, IFocusGroup focuses) {
		// hide the category if it has been explicitly hidden
		RecipeType<?> recipeType = recipeCategory.getRecipeType();
		if (isRecipeTypeHidden(recipeType)) {
			return true;
		}

		// hide the category if it has catalysts, but they have all been hidden
		if (hasRecipeCatalysts(recipeType, true) &&
			!hasRecipeCatalysts(recipeType, false)
		) {
			return true;
		}

		// hide the category if it has no recipes, or if the recipes have all been hidden
		Stream<?> visibleRecipes = getRecipesStream(recipeType, focuses, false);
		return visibleRecipes.findAny().isEmpty();
	}

	private boolean hasRecipeCatalysts(RecipeType<?> recipeType, boolean includeHidden) {
		return getRecipeCatalystGroups(recipeType, includeHidden).findAny().isPresent();
	}

	public Stream<IRecipeCategory<?>> getRecipeCategoriesForTypes(Collection<RecipeType<?>> recipeTypes, IFocusGroup focuses, boolean includeHidden) {
		List<IRecipeCategory<?>> recipeCategories = recipeTypes.stream()
			.map(this.recipeTypeDataMap::get)
			.<IRecipeCategory<?>>map(RecipeTypeData::getRecipeCategory)
			.toList();

		return getRecipeCategoriesCached(recipeCategories, focuses, includeHidden);
	}

	public <T> IRecipeCategory<T> getRecipeCategory(RecipeType<T> recipeType) {
		RecipeTypeData<T> value = this.recipeTypeDataMap.get(recipeType);
		return value.getRecipeCategory();
	}

	private Stream<IRecipeCategory<?>> getRecipeCategoriesCached(Collection<IRecipeCategory<?>> recipeCategories, IFocusGroup focuses, boolean includeHidden) {
		if (recipeCategories.isEmpty() && focuses.isEmpty() && !includeHidden) {
			if (this.recipeCategoriesVisibleCache == null) {
				this.recipeCategoriesVisibleCache = getRecipeCategoriesUncached(recipeCategories, focuses, includeHidden)
					.toList();
			}
			return this.recipeCategoriesVisibleCache.stream();
		}

		return getRecipeCategoriesUncached(recipeCategories, focuses, includeHidden);
	}

	private Stream<IRecipeCategory<?>> getRecipeCategoriesUncached(Collection<IRecipeCategory<?>> recipeCategories, IFocusGroup focuses, boolean includeHidden) {
		Stream<IRecipeCategory<?>> categoryStream;
		if (focuses.isEmpty()) {
			if (recipeCategories.isEmpty()) {
				// empty focus, empty recipeCategories => get all recipe categories known to JEI
				categoryStream = this.recipeCategories.stream();
			} else {
				// empty focus, non-empty recipeCategories => use the recipeCategories
				categoryStream = recipeCategories.stream()
					.distinct();
			}
		} else {
			// focus => get all recipe categories from plugins with the focus
			categoryStream = this.pluginManager.getRecipeTypes(focuses)
				.map(recipeTypeDataMap::get)
				.map(RecipeTypeData::getRecipeCategory);

			// non-empty recipeCategories => narrow the results to just ones in recipeCategories
			if (!recipeCategories.isEmpty()) {
				categoryStream = categoryStream.filter(recipeCategories::contains);
			}
		}

		if (!includeHidden) {
			categoryStream = categoryStream.filter(c -> !isCategoryHidden(c, focuses));
		}

		return categoryStream.sorted(this.recipeCategoryComparator);
	}

	@SuppressWarnings("unchecked")
	<T> List<T> getVisibleRecipes(IRecipeCategory<T> category) {
		var type = category.getRecipeType();
		if (isRecipeTypeHidden(type))
			return List.of();
		var data = recipeTypeDataMap.get(type);
		var focuses = mezz.jei.library.focus.FocusGroup.EMPTY;
		var cached = (VisibleRecipes<T>) visibleLists.computeIfAbsent(type, ignored -> {
			var seen = new java.util.HashSet<T>();
			var visible = new ArrayList<T>();
			for (T recipe : data.getRecipes()) {
				if (seen.add(recipe) && !data.getHiddenRecipes().contains(recipe) && isRecipeVisible(data, recipe, focuses))
					visible.add(recipe);
			}
			return new VisibleRecipes<>(List.copyOf(visible), seen);
		});
		var extra = pluginManager.getAdditionalRecipes(category)
			.filter(recipe -> !cached.registered.contains(recipe)).distinct()
			.filter(recipe -> !data.getHiddenRecipes().contains(recipe) && isRecipeVisible(data, recipe, focuses)).toList();
		if (extra.isEmpty())
			return cached.visible;
		var result = new ArrayList<>(cached.visible);
		result.addAll(extra);
		return List.copyOf(result);
	}

	public <T> Stream<T> getRecipesStream(RecipeType<T> recipeType, IFocusGroup focuses, boolean includeHidden) {
		if (!includeHidden && isRecipeTypeHidden(recipeType)) {
			return Stream.empty();
		}
		RecipeTypeData<T> recipeTypeData = this.recipeTypeDataMap.get(recipeType);
		Stream<T> recipes = this.pluginManager.getRecipes(recipeTypeData, focuses, includeHidden);
		if (!includeHidden) {
			recipes = recipes.filter(recipe -> isRecipeVisible(recipeTypeData, recipe, focuses));
		}
		return recipes;
	}

	public <T> boolean isRecipeVisible(IRecipeCategory<T> recipeCategory, T recipe, IFocusGroup focuses) {
		RecipeTypeData<T> recipeTypeData = this.recipeTypeDataMap.get(recipeCategory.getRecipeType());
		if (recipeTypeData.getHiddenRecipes().contains(recipe)) {
			return false;
		}
		return isRecipeVisible(recipeTypeData, recipe, focuses);
	}

	private <T> boolean isRecipeVisible(RecipeTypeData<T> recipeTypeData, T recipe, IFocusGroup focuses) {
		List<FocusLink> focusLinks = getFocusLinks(recipeTypeData, recipe);
		for (FocusLink focusLink : focusLinks) {
			if (focuses.isEmpty()) {
				if (!focusLink.hasVisibleCombination(ingredient -> ingredientVisibility.isIngredientVisible(ingredient, UidContext.Recipe)))
					return false;
				continue;
			}
			Set<Integer> visibleIndexes = focusLink.getVisibleIngredientIndexes(
				focuses,
				ingredientManager,
				ingredient -> ingredientVisibility.isIngredientVisible(ingredient, UidContext.Recipe)
			);
			if (visibleIndexes == null) {
				return false;
			}
		}
		return true;
	}

	private <T> List<FocusLink> getFocusLinks(RecipeTypeData<T> recipeTypeData, T recipe) {
		List<FocusLink> focusLinks = recipeTypeData.getFocusLinks(recipe);
		if (focusLinks != null) {
			return focusLinks;
		}
		RecipeIngredientSupplier ingredientSupplier = IngredientSupplierHelper.getIngredientSupplier(
			recipe,
			recipeTypeData.getRecipeCategory(),
			ingredientManager,
			recipeMaps.keySet()
		);
		return ingredientSupplier.getFocusLinks();
	}

	public <T> Stream<Consumer<IIngredientAcceptor<?>>> getRecipeCatalystGroups(RecipeType<T> recipeType, boolean includeHidden) {
		Stream<Consumer<IIngredientAcceptor<?>>> catalysts = recipeTypeDataMap.get(recipeType)
			.getRecipeCategoryCatalysts()
			.stream();
		if (!includeHidden) {
			catalysts = catalysts.filter(catalyst -> getRecipeCatalystIngredients(catalyst, false).findAny().isPresent());
		}
		return catalysts;
	}

	public Stream<ITypedIngredient<?>> getRecipeCatalystIngredients(
		Consumer<IIngredientAcceptor<?>> catalyst,
		boolean includeHidden
	) {
		Stream<ITypedIngredient<?>> ingredients = resolveRecipeCatalyst(catalyst);
		if (!includeHidden) {
			ingredients = ingredients.filter(this::isRecipeCatalystVisible);
		}
		return ingredients;
	}

	private Stream<ITypedIngredient<?>> resolveRecipeCatalyst(Consumer<IIngredientAcceptor<?>> catalyst) {
		SimpleIngredientAcceptor acceptor = new SimpleIngredientAcceptor(ingredientManager);
		catalyst.accept(acceptor);
		return acceptor.getAllIngredients().stream()
			.<ITypedIngredient<?>>map(ingredientManager::normalizeTypedIngredient);
	}

	private boolean isRecipeCatalystVisible(ITypedIngredient<?> catalyst) {
		return ingredientVisibility.isIngredientVisible(catalyst, UidContext.Recipe);
	}

	@Override
	public <V> void onIngredientVisibilityChanged(ITypedIngredient<V> ingredient, boolean visible) {
		visibilityRevision++;
		recipeCategoriesVisibleCache = null;
		visibleLists.clear();
	}

	@Override
	public <V> void onIngredientsVisibilityChanged(
		Collection<ITypedIngredient<V>> ingredients,
		Collection<UidContext> contexts,
		boolean visible
	) {
		if (contexts.contains(UidContext.Recipe)) {
			visibilityRevision++;
			recipeCategoriesVisibleCache = null;
			visibleLists.clear();
		}
	}

	private boolean isRecipeTypeHidden(RecipeType<?> recipeType) {
		return hiddenRecipeTypes.contains(recipeType) ||
			!getRecipeCategorySortingSnapshot().isVisible(recipeType);
	}

	private Snapshot getRecipeCategorySortingSnapshot() {
		if (recipeCategorySortingSnapshot == null) {
			recipeCategorySortingSnapshot = recipeCategorySortingConfig.getSnapshot(recipeTypes);
		}
		return recipeCategorySortingSnapshot;
	}

	private void onRecipeCategorySortingConfigChanged() {
		visibilityRevision++;
		recipeCategorySortingSnapshot = null;
		recipeCategoriesVisibleCache = null;
		visibleLists.clear();
	}

	public void onRuntimeStopped() {
		recipeMaterialCache.invalidateAll();
		removeRecipeCategorySortingConfigChangeListener.run();
		recipeMaterialCache.clear();
		visibleLists.clear();
	}

	public <T> void hideRecipes(RecipeType<T> recipeType, Collection<T> recipes) {
		RecipeTypeData<T> recipeTypeData = recipeTypeDataMap.get(recipeType);
		Set<T> hiddenRecipes = recipeTypeData.getHiddenRecipes();
		hiddenRecipes.addAll(recipes);
		for (T recipe : recipes)
			recipeMaterialCache.invalidate(recipeTypeData.getRecipeCategory(), recipe);
		recipeCategoriesVisibleCache = null;
		visibleLists.clear();
	}

	public <T> void unhideRecipes(RecipeType<T> recipeType, Collection<T> recipes) {
		RecipeTypeData<T> recipeTypeData = recipeTypeDataMap.get(recipeType);
		Set<T> hiddenRecipes = recipeTypeData.getHiddenRecipes();
		hiddenRecipes.removeAll(recipes);
		for (T recipe : recipes)
			recipeMaterialCache.invalidate(recipeTypeData.getRecipeCategory(), recipe);
		recipeCategoriesVisibleCache = null;
		visibleLists.clear();
	}

	public void hideRecipeCategory(RecipeType<?> recipeType) {
		if (hiddenRecipeTypes.add(recipeType))
			recipeMaterialCache.categoryVisibilityChanged();
		recipeCategoriesVisibleCache = null;
		visibleLists.clear();
	}

	public void unhideRecipeCategory(RecipeType<?> recipeType) {
		recipeTypeDataMap.validate(recipeType);
		if (hiddenRecipeTypes.remove(recipeType))
			recipeMaterialCache.categoryVisibilityChanged();
		recipeCategoriesVisibleCache = null;
		visibleLists.clear();
	}

	public <T> Optional<RecipeType<T>> getRecipeType(ResourceLocation recipeUid, Class<? extends T> recipeClass) {
		return recipeTypeDataMap.getType(recipeUid, recipeClass);
	}

	public Optional<RecipeType<?>> getRecipeType(ResourceLocation recipeUid) {
		return recipeTypeDataMap.getType(recipeUid);
	}

	@Unmodifiable
	@SuppressWarnings("unchecked")
	public <T> List<IRecipeCategoryDecorator<T>> getRecipeCategoryDecorators(RecipeType<T> recipeType) {
		ImmutableList<IRecipeCategoryDecorator<?>> decorators = recipeCategoryDecorators.get(recipeType);
		return (List<IRecipeCategoryDecorator<T>>) (Object) decorators;
	}

	public void compact() {
		recipeMaps.values().forEach(RecipeMap::compact);
	}

	public boolean isRecipeCatalyst(RecipeType<?> recipeType, IFocus<?> focus) {
		RecipeMap recipeMap = recipeMaps.get(focus.getRole());
		return recipeMap != null && recipeMap.isCatalystForRecipeCategory(recipeType, focus.getTypedValue());
	}
}
