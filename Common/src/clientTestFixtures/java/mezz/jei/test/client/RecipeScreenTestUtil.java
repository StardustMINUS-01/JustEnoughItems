package mezz.jei.test.client;

import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.gui.recipes.IRecipeLayoutWithButtons;
import mezz.jei.gui.recipes.RecipeGuiLayouts;
import mezz.jei.gui.recipes.RecipesGui;

import java.util.ArrayList;
import java.util.List;

public final class RecipeScreenTestUtil {
	private RecipeScreenTestUtil() {}

	public static List<IRecipeLayoutDrawable<?>> getVisibleLayouts(RecipesGui gui) {
		try {
			var field = RecipeGuiLayouts.class.getDeclaredField("recipeLayoutsWithButtons");
			field.setAccessible(true);
			List<?> entries = (List<?>) field.get(gui.getRecipeLayouts());
			List<IRecipeLayoutDrawable<?>> layouts = new ArrayList<>(entries.size());
			for (Object entry : entries) {
				layouts.add(((IRecipeLayoutWithButtons<?>) entry).getRecipeLayout());
			}
			return layouts;
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("Could not inspect the displayed recipe layouts", e);
		}
	}
}
