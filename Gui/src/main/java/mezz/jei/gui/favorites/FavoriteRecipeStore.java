package mezz.jei.gui.favorites;

import mezz.jei.gui.bookmarks.BookmarkIngredientKey;
import mezz.jei.gui.overlay.ingredients.IIngredientGridSource;
import mezz.jei.gui.input.FocusedRecipe;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Stores bookmarked recipes by ingredient target, ported from JEI 1.21.1
 * ({@code mezz.jei.gui.favorites.FavoriteRecipeStore}). The 1.21.1
 * {@code IIngredientGridSource} listener mechanism is omitted in this port
 * because it is only needed by the GUI ingredient grid, which the 1.20.1
 * favorite-tree engine does not integrate with.
 */
public class FavoriteRecipeStore {
	private final Map<BookmarkIngredientKey, Entry> manual = new LinkedHashMap<>();
	private final Map<BookmarkIngredientKey, FocusedRecipe> generatedRecipesByTarget = new LinkedHashMap<>();
	private final Map<FocusedRecipe, BookmarkIngredientKey> generatedTargetsByRecipe = new LinkedHashMap<>();
	private final List<IIngredientGridSource.SourceListChangedListener> listeners = new ArrayList<>();
	private @Nullable BiFunction<BookmarkIngredientKey, RecipeLayoutBuildCache, Optional<FocusedRecipe>> generatedFavoriteResolver;

	public void setGeneratedFavoriteResolver(
		@Nullable Function<BookmarkIngredientKey, Optional<FocusedRecipe>> generatedFavoriteResolver
	) {
		this.generatedFavoriteResolver = generatedFavoriteResolver == null ? null : (key, layoutCache) -> generatedFavoriteResolver.apply(key);
	}

	public void setGeneratedFavoriteResolver(
		@Nullable BiFunction<BookmarkIngredientKey, RecipeLayoutBuildCache, Optional<FocusedRecipe>> generatedFavoriteResolver
	) {
		this.generatedFavoriteResolver = generatedFavoriteResolver;
	}

	public void setFavorite(BookmarkIngredientKey target, FocusedRecipe recipe, Map<Integer, FavoriteSlotInput> inputs) {
		manual.put(target, new Entry(target, recipe, inputs));
		notifyListenersOfChange();
	}

	public void setFavorites(List<Entry> entries) {
		manual.clear();
		for (Entry entry : entries) {
			manual.put(entry.target(), entry);
		}
		notifyListenersOfChange();
	}

	public void removeFavorite(BookmarkIngredientKey target) {
		if (manual.remove(target) != null) {
			notifyListenersOfChange();
		}
	}

	public Optional<Entry> getManualEntry(BookmarkIngredientKey target) {
		return Optional.ofNullable(manual.get(target));
	}

	public Optional<FocusedRecipe> getManualFavorite(BookmarkIngredientKey target) {
		return getManualEntry(target).map(Entry::recipe)
			.filter(recipe -> !mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.get().disabled().contains(recipe.recipeTypeUid()));
	}

	public Optional<BookmarkIngredientKey> getManualFavorite(FocusedRecipe recipe) {
		return manual.values().stream().filter(entry -> entry.recipe().equals(recipe)).map(Entry::target).findFirst();
	}

	public void setGeneratedFavorite(BookmarkIngredientKey target, FocusedRecipe recipe) {
		removeGeneratedFavorite(target);
		removeGeneratedFavorite(recipe);
		generatedRecipesByTarget.put(target, recipe);
		generatedTargetsByRecipe.put(recipe, target);
	}

	public Optional<FocusedRecipe> getGeneratedFavorite(BookmarkIngredientKey target) {
		return getGeneratedFavorite(target, new RecipeLayoutBuildCache());
	}

	public Optional<FocusedRecipe> getGeneratedFavorite(
		BookmarkIngredientKey target,
		RecipeLayoutBuildCache layoutCache
	) {
		Optional<FocusedRecipe> cached = Optional.ofNullable(generatedRecipesByTarget.get(target))
			.filter(recipe -> !mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.get().disabled().contains(recipe.recipeTypeUid()));
		if (cached.isPresent()) {
			return cached;
		}
		if (generatedFavoriteResolver == null) {
			return Optional.empty();
		}
		Optional<FocusedRecipe> resolved = generatedFavoriteResolver.apply(target, layoutCache)
			.filter(recipe -> !mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.get().disabled().contains(recipe.recipeTypeUid()));
		if (resolved.isPresent()) {
			setGeneratedFavorite(target, resolved.get());
		}
		return resolved;
	}

	public Optional<FocusedRecipe> getFavorite(BookmarkIngredientKey target) {
		return getFavorite(target, new RecipeLayoutBuildCache());
	}

	public Optional<FocusedRecipe> getFavorite(
		BookmarkIngredientKey target,
		RecipeLayoutBuildCache layoutCache
	) {
		return getManualFavorite(target)
			.or(() -> getGeneratedFavorite(target, layoutCache));
	}

	public boolean containsFavorite(BookmarkIngredientKey target) {
		return getFavorite(target).isPresent();
	}

	public boolean containsManual(BookmarkIngredientKey target) {
		return manual.containsKey(target);
	}

	public List<Entry> entries() {
		return List.copyOf(manual.values());
	}

	public void clear() {
		manual.clear();
		generatedRecipesByTarget.clear();
		generatedTargetsByRecipe.clear();
		notifyListenersOfChange();
	}

	public void clearGeneratedFavorites() {
		generatedRecipesByTarget.clear();
		generatedTargetsByRecipe.clear();
	}

	public boolean isEmpty() {
		return manual.isEmpty();
	}

	public void addSourceListChangedListener(IIngredientGridSource.SourceListChangedListener listener) {
		listeners.add(listener);
	}

	private void notifyListenersOfChange() {
		for (IIngredientGridSource.SourceListChangedListener listener : listeners) {
			listener.onSourceListChanged();
		}
	}

	private void removeGeneratedFavorite(BookmarkIngredientKey target) {
		FocusedRecipe recipe = generatedRecipesByTarget.remove(target);
		if (recipe != null) {
			generatedTargetsByRecipe.remove(recipe);
		}
	}

	private void removeGeneratedFavorite(FocusedRecipe recipe) {
		BookmarkIngredientKey target = generatedTargetsByRecipe.remove(recipe);
		if (target != null) {
			generatedRecipesByTarget.remove(target);
		}
	}

	public record FavoriteSlotInput(BookmarkIngredientKey selected, List<BookmarkIngredientKey> permutations) {
		public FavoriteSlotInput {
			permutations = permutations == null || permutations.isEmpty() ? List.of(selected) : List.copyOf(permutations);
		}
	}

	public record Entry(
		BookmarkIngredientKey target,
		FocusedRecipe recipe,
		Map<Integer, FavoriteSlotInput> inputs
	) {
		public Map<Integer, BookmarkIngredientKey> selectedInputs() {
			Map<Integer, BookmarkIngredientKey> selected = new LinkedHashMap<>();
			inputs.forEach((slot, input) -> selected.put(slot, input.selected()));
			return selected;
		}

		public Entry {
			inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
		}
	}
}
