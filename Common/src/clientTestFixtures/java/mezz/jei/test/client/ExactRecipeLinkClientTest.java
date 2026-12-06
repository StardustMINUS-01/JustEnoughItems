package mezz.jei.test.client;

import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.common.Internal;
import mezz.jei.common.chat.JeiChatRecipeLinks;
import mezz.jei.gui.recipes.RecipesGui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.Optional;

public final class ExactRecipeLinkClientTest {
	private ExactRecipeLinkClientTest() {}

	public static void run(Minecraft client) {
		var runtime = Internal.getJeiRuntime();
		var manager = runtime.getRecipeManager();
		var type = RecipeTypes.SMELTING;
		var category = manager.getRecipeCategory(type);
		var recipes = manager.createRecipeLookup(type).get().limit(2).toList();
		if (recipes.size() != 2)
			throw new AssertionError("Expected two smelting recipes");
		var parent = new Screen(Component.literal("Recipe links")) {};
		var before = client.screen;
		client.setScreen(parent);
		try {
			for (var recipe : recipes) {
				var key = new JeiChatRecipeLinks.RecipeLink(type.getUid(), Objects.requireNonNull(category.getRegistryName(recipe)));
				var link = new JeiChatRecipeLinks.ExactLink(key, Optional.empty());
				String json = Component.Serializer.toJson(link.createComponent("Open recipe"));
				var style = Objects.requireNonNull(Component.Serializer.fromJson(json)).getStyle();
				if (!parent.handleComponentClicked(style) || !(client.screen instanceof RecipesGui gui)) {
					throw new AssertionError("Expected the native text click to open JEI");
				}
				var layouts = RecipeScreenTestUtil.getVisibleLayouts(gui);
				if (layouts.size() != 1) {
					throw new AssertionError("Expected one visible recipe for " + key + ", got " + layouts.size());
				}
				var displayed = layouts.get(0);
				if (!type.equals(displayed.getRecipeCategory().getRecipeType()) || !key.recipeId().equals(getRecipeId(displayed))) {
					throw new AssertionError("Expected the visible recipe to be " + key + ", got " + displayed.getRecipe());
				}
				gui.onClose();
				if (client.screen != parent)
					throw new AssertionError("Expected to return to the original screen");
			}
			var removed = new JeiChatRecipeLinks.RecipeLink(type.getUid(), new ResourceLocation("jei", "removed_test_recipe"));
			var link = new JeiChatRecipeLinks.ExactLink(removed, Optional.empty());
			if (!parent.handleComponentClicked(link.createComponent("Removed recipe").getStyle()) || !(client.screen instanceof AlertScreen)) {
				throw new AssertionError("A missing recipe without an alternative must show the changed-recipe notice");
			}
		} finally {
			client.setScreen(before);
		}
	}

	private static <T> ResourceLocation getRecipeId(IRecipeLayoutDrawable<T> layout) {
		return layout.getRecipeCategory().getRegistryName(layout.getRecipe());
	}
}
