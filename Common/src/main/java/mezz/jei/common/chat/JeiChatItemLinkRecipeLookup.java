package mezz.jei.common.chat;

import mezz.jei.api.helpers.IJeiHelpers;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.runtime.IRecipesGui;
import mezz.jei.common.Internal;
import mezz.jei.common.chat.JeiChatRecipeLinks.ExactLink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

public final class JeiChatItemLinkRecipeLookup {
	private JeiChatItemLinkRecipeLookup() {
	}

	public static int executeShowRecipeCommand(String linkText) {
		if (linkText.startsWith(JeiChatRecipeLinks.EXACT_PREFIX)) {
			return JeiChatRecipeLinks.parseExactArgument(linkText)
				.flatMap(link -> Internal.getOptionalJeiRuntime().map(runtime -> openExactLink(runtime, link)))
				.orElse(0);
		}
		Optional<JeiChatItemLinks.IngredientLink> optionalLink = JeiChatItemLinks.parseCommandArgument(linkText);
		if (optionalLink.isEmpty()) {
			return 0;
		}

		Optional<IJeiRuntime> optionalRuntime = Internal.getOptionalJeiRuntime();
		if (optionalRuntime.isEmpty()) {
			return 0;
		}

		JeiChatItemLinks.IngredientLink link = optionalLink.get();
		IJeiRuntime runtime = optionalRuntime.get();
		boolean shown = showRecipeForIngredient(runtime, link);
		if (shown) {
			return 1;
		}
		return 0;
	}

	private static int openExactLink(IJeiRuntime runtime, ExactLink link) {
		var recipe = link.recipe();
		if (runtime.getRecipeManager().getRecipeType(recipe.recipeType())
			.map(type -> showExactRecipe(runtime, type, recipe.recipeId())).orElse(false)
		) {
			return 1;
		}

		Minecraft client = Minecraft.getInstance();
		var parent = client.screen;
		var title = Component.translatable("jei.message.recipe.link.changed");
		var identifier = Component.literal(recipe.recipeId().toString());
		var output = link.output().flatMap(value -> JeiChatItemLinks.resolveTypedIngredient(value, runtime.getIngredientManager()));
		if (output.isPresent()) {
			client.setScreen(new ConfirmScreen(accepted -> {
				client.setScreen(parent);
				if (accepted) {
					runtime.getRecipesGui().show(createFocus(runtime.getJeiHelpers().getFocusFactory(), output.get()));
				}
			}, title, identifier, Component.translatable("jei.message.recipe.link.alternatives"), CommonComponents.GUI_BACK));
		} else {
			client.setScreen(new AlertScreen(() -> client.setScreen(parent), title, identifier));
		}
		return 0;
	}

	private static <T> boolean showExactRecipe(IJeiRuntime runtime, RecipeType<T> type, ResourceLocation id) {
		var manager = runtime.getRecipeManager();
		var category = manager.getRecipeCategory(type);
		List<T> matches = manager.createRecipeLookup(type).get()
			.filter(recipe -> id.equals(category.getRegistryName(recipe))).limit(2).toList();
		if (matches.size() != 1) {
			return false;
		}
		runtime.getRecipesGui().showRecipes(category, matches, List.of());
		return true;
	}

	public static boolean showRecipeForIngredient(IJeiRuntime runtime, JeiChatItemLinks.IngredientLink link) {
		Optional<ITypedIngredient<?>> optionalIngredient = JeiChatItemLinks.resolveTypedIngredient(link, runtime.getIngredientManager());
		if (optionalIngredient.isEmpty()) {
			return false;
		}

		ITypedIngredient<?> typedIngredient = optionalIngredient.get();
		IRecipesGui recipesGui = runtime.getRecipesGui();
		IJeiHelpers jeiHelpers = runtime.getJeiHelpers();
		IFocusFactory focusFactory = jeiHelpers.getFocusFactory();
		IFocus<?> focus = createFocus(focusFactory, typedIngredient);

		recipesGui.show(focus);
		return true;
	}

	private static <T> IFocus<T> createFocus(IFocusFactory focusFactory, ITypedIngredient<T> typedIngredient) {
		return focusFactory.createFocus(RecipeIngredientRole.OUTPUT, typedIngredient);
	}
}
