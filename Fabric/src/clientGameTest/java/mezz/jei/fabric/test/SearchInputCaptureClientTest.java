package mezz.jei.fabric.test;

import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.common.Internal;
import mezz.jei.common.config.SearchBarPosition;
import mezz.jei.common.util.ReflectionUtil;
import mezz.jei.gui.input.GuiTextFieldFilter;
import mezz.jei.gui.overlay.IngredientListOverlay;
import mezz.jei.test.client.TextInputTestUtil;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.gui.recipes.RecipesGui;
import mezz.jei.gui.recipes.IRecipeGuiLogic;
import mezz.jei.gui.recipes.filtering.RecipeSearchTextField;
import java.util.List;
import java.util.Objects;

/** Checks editing priority and focus changes through native key and mouse callbacks. */
final class SearchInputCaptureClientTest {
	static void run() {
		var context = new FabricClientTestContext();
		context.runOnClient(client -> {
			client.setScreen(new InventoryScreen(Objects.requireNonNull(client.player)));
			var overlay = (IngredientListOverlay) Internal.getJeiRuntime().getIngredientListOverlay();
			var field = new ReflectionUtil().getFieldWithClass(overlay, GuiTextFieldFilter.class).findFirst().orElseThrow();
			field.focus();
			assertEditorPriority(client, field);
			pressAndRelease(client, InputConstants.KEY_LSHIFT);
			if (!field.isFocused()) {
				throw new AssertionError("An unhandled modifier key must preserve search focus.");
			}
			field.clearFocus();
		});
		assertMouseFocusChangesOnRelease(context);
		captureCompletionOverIngredients(context);
	}

	static void checkLiveRecipeSearch() {
		var context = new FabricClientTestContext();
		var gui = context.computeOnClient(client -> (RecipesGui) Internal.getJeiRuntime().getRecipesGui());
		var logic = context.computeOnClient(client -> new ReflectionUtil().getFieldWithClass(gui, IRecipeGuiLogic.class).findFirst().orElseThrow());
		var completions = Internal.getClientConfigs().getClientConfig().searchCompletionEnabled();
		boolean previouslyEnabled = context.computeOnClient(client -> completions.get());
		try {
			var field = context.computeOnClient(client -> {
				completions.set(true);
				gui.showTypes(List.of(RecipeTypes.SMELTING, RecipeTypes.CRAFTING));
				logic.setRecipeCategory(Internal.getJeiRuntime().getRecipeManager().getRecipeCategory(RecipeTypes.SMELTING));
				var search = new ReflectionUtil().getFieldWithClass(gui, RecipeSearchTextField.class).findFirst().orElseThrow();
				search.focus();
				search.setValue("o:wooden");
				search.setHighlightPos(3);
				return search;
			});
			boolean manual = Internal.getClientConfigs().isLowMemorySearchEnabled() || Runtime.getRuntime().maxMemory() < 3L * 1024 * 1024 * 1024;
			if (manual) {
				context.waitTicks(7);
				context.runOnClient(client -> {
					if (logic.getRecipeCategories().size() != 2 || !field.isFocused()) {
						throw new AssertionError("Low-memory search must wait for an explicit submit");
					}
					pressAndRelease(client, InputConstants.KEY_RETURN);
				});
				context.waitFor(client -> logic.getRecipeCategories().size() == 1 && !field.isFocused());
				return;
			}
			context.waitFor(client -> logic.getRecipeCategories().size() == 1 &&
				logic.getSelectedRecipeCategory().getRecipeType().equals(RecipeTypes.CRAFTING));
			context.runOnClient(client -> {
				if (!field.isFocused() || !field.isCompletionVisible() || !field.getHighlighted().equals("o:wooden".substring(3)) ||
					field.getCursorPosition() != field.getValue().length()
				) {
					throw new AssertionError("Live results must preserve recipe search focus, cursor, selection and suggestions");
				}
				field.setValue("o:wooden | ");
			});
			context.waitTicks(7);
			moveMouse(context, 1, 1);
			context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.runOnClient(client -> {
				if (field.isFocused() || !field.getValue().equals("o:wooden") ||
					logic.getRecipeCategories().size() != 1 || gui.getRecipeLayouts().getWidth() == 0
				) {
					throw new AssertionError("Clicking outside an unfinished alternative must restore the applied text and filtered view");
				}
				field.focus();
				field.setValue("");
			});
			context.waitFor(client -> logic.getRecipeCategories().size() == 2);
			context.runOnClient(client -> {
				field.setValue("i");
				field.updateCompletion(-1, -1);
				pressAndRelease(client, InputConstants.KEY_DOWN);
				if (!field.hasSelectedCompletion()) {
					throw new AssertionError("Down must select a suggestion for '" + field.getValue() + "', focused=" +
						field.isFocused() + ", visible=" + field.isCompletionVisible());
				}
				pressAndRelease(client, InputConstants.KEY_RETURN);
				if (field.getValue().equals("i") || field.getValue().isBlank() || !field.isFocused()) {
					throw new AssertionError("Enter must insert the selected suggestion and keep focus, got " + field.getValue() + ", focused=" + field.isFocused());
				}
				field.setValue("o:wooden");
				field.updateCompletion(-1, -1);
				pressAndRelease(client, InputConstants.KEY_ESCAPE);
				if (field.isCompletionVisible() || !field.isFocused() || !field.getValue().equals("o:wooden")) {
					throw new AssertionError("The first Escape must dismiss only the suggestions");
				}
				pressAndRelease(client, InputConstants.KEY_ESCAPE);
				if (field.isFocused() || !field.getValue().isEmpty() || client.screen != gui) {
					throw new AssertionError("The second Escape must release focus and restore the applied empty query");
				}
			});
			context.waitTicks(7);
			context.runOnClient(client -> {
				if (logic.getRecipeCategories().size() != 2)
					throw new AssertionError("Escape must disarm the pending search");
				field.focus();
				field.setValue("o:woo");
				field.updateCompletion(-1, -1);
				pressAndRelease(client, InputConstants.KEY_DOWN);
				if (!field.hasSelectedCompletion())
					throw new AssertionError("Expected a selected output suggestion");
				field.charTyped('d', 0);
				pressAndRelease(client, InputConstants.KEY_RETURN);
				if (field.isFocused() || !field.getValue().equals("o:wood")) {
					throw new AssertionError("Editing then pressing Enter in the same frame must submit the typed text");
				}
			});
			context.waitFor(client -> logic.getRecipeCategories().size() == 1 &&
				logic.getSelectedRecipeCategory().getRecipeType().equals(RecipeTypes.CRAFTING));
			context.runOnClient(client -> {
				field.focus();
				field.setValue("");
				field.setValue("r:absent_path");
				gui.onClose();
				gui.showTypes(List.of(RecipeTypes.SMELTING));
			});
			context.waitTicks(7);
			context.runOnClient(client -> {
				if (!field.getValue().isEmpty() || field.isFocused() || gui.getRecipeLayouts().getWidth() == 0) {
					throw new AssertionError("Closing and reopening must discard the pending draft");
				}
			});
		} finally {
			context.runOnClient(client -> {
				gui.onClose();
				completions.set(previouslyEnabled);
			});
		}
	}

	private static void pressAndRelease(Minecraft client, int key) {
		TextInputTestUtil.invokeKeyPress(client.keyboardHandler, client.getWindow().getWindow(), key);
		TextInputTestUtil.invokeKeyRelease(client.keyboardHandler, client.getWindow().getWindow(), key);
	}

	private static void captureCompletionOverIngredients(FabricClientTestContext context) {
		var config = Internal.getClientConfigs().getClientConfig();
		boolean completionEnabled = config.searchCompletionEnabled().get();
		boolean hideIngredients = config.hideIngredientsWhenNotSearching().get();
		SearchBarPosition position = config.searchBarPosition().get();
		String originalText = context.computeOnClient(client -> Internal.getJeiRuntime().getIngredientFilter().getFilterText());
		try {
			context.runOnClient(client -> {
				config.searchCompletionEnabled().set(true);
				config.hideIngredientsWhenNotSearching().set(false);
				config.searchBarPosition().set(SearchBarPosition.STANDARD);
				client.setScreen(new InventoryScreen(Objects.requireNonNull(client.player)));
				var overlay = (IngredientListOverlay) Internal.getJeiRuntime().getIngredientListOverlay();
				var field = new ReflectionUtil().getFieldWithClass(overlay, GuiTextFieldFilter.class).findFirst().orElseThrow();
				field.setValue("");
				field.setFocused(true);
			});
			context.waitFor(client -> {
				var overlay = (IngredientListOverlay) Internal.getJeiRuntime().getIngredientListOverlay();
				var field = new ReflectionUtil().getFieldWithClass(overlay, GuiTextFieldFilter.class).findFirst().orElseThrow();
				return overlay.isListDisplayed() && field.isCompletionVisible();
			});
			context.waitTicks(2);
			context.takeScreenshot("jei-search-completion-over-ingredients");
		} finally {
			context.runOnClient(client -> {
				config.searchCompletionEnabled().set(completionEnabled);
				config.hideIngredientsWhenNotSearching().set(hideIngredients);
				config.searchBarPosition().set(position);
				Internal.getJeiRuntime().getIngredientFilter().setFilterText(originalText);
				client.setScreen(null);
			});
		}
	}

	private static void assertMouseFocusChangesOnRelease(FabricClientTestContext context) {
		GuiTextFieldFilter searchField = context.computeOnClient(client -> {
			client.setScreen(new InventoryScreen(Objects.requireNonNull(client.player)));
			var overlay = (IngredientListOverlay) Internal.getJeiRuntime().getIngredientListOverlay();
			return new ReflectionUtil().getFieldWithClass(overlay, GuiTextFieldFilter.class)
				.findFirst()
				.orElseThrow(() -> new AssertionError("Expected the ingredient overlay to contain a search field."));
		});
		String originalText = context.computeOnClient(client -> searchField.getValue());
		try {
			context.waitTick();
			context.runOnClient(client -> {
				searchField.setValue("stone");
				searchField.moveCursorToEnd();
			});
			int originalCursor = context.computeOnClient(client -> searchField.getCursorPosition());
			double[] fieldPosition = context.computeOnClient(client -> new double[]{searchField.getX() + 1, searchField.getY() + 1});
			moveMouse(context, fieldPosition[0], fieldPosition[1]);
			context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTick();
			context.runOnClient(client -> {
				if (searchField.isFocused() || searchField.getCursorPosition() != originalCursor) {
					throw new AssertionError("Pressing the mouse button must not change search focus or move its text cursor.");
				}
			});
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTick();
			context.runOnClient(client -> {
				if (!searchField.isFocused()) {
					throw new AssertionError("Releasing over the search field must focus it.");
				}
				if (searchField.getCursorPosition() == originalCursor) {
					throw new AssertionError("Releasing over the search field must move the text cursor to the click position.");
				}
			});

			moveMouse(context, 1, 1);
			context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTick();
			context.runOnClient(client -> {
				if (!searchField.isFocused()) {
					throw new AssertionError("Pressing outside the search field must keep its focus until release.");
				}
			});
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTick();
			context.runOnClient(client -> {
				if (searchField.isFocused()) {
					throw new AssertionError("Releasing outside the search field must clear its focus.");
				}
			});

			moveMouse(context, fieldPosition[0], fieldPosition[1]);
			context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
			moveMouse(context, 1, 1);
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTick();
			context.runOnClient(client -> {
				if (searchField.isFocused()) {
					throw new AssertionError("A search click canceled by releasing outside must not focus the field.");
				}
			});
		} finally {
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.runOnClient(client -> {
				searchField.setValue(originalText);
				client.setScreen(null);
			});
		}
	}

	private static void moveMouse(FabricClientTestContext context, double x, double y) {
		double scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
		context.getInput().setCursorPos(x * scale, y * scale);
		context.waitTick();
	}

	private static void assertEditorPriority(Minecraft client, GuiTextFieldFilter searchField) {
		KeyMapping editMode = java.util.Arrays.stream(client.options.keyMappings).filter(mapping -> mapping.getName().equals("key.jei.toggleEditMode")).findFirst().orElseThrow();
		var originalKey = InputConstants.getKey(editMode.saveString());
		var toggles = Internal.getClientToggleState();
		boolean originalEditMode = toggles.isEditModeEnabled();
		String originalText = searchField.getValue();
		try {
			toggles.setEditModeEnabled(false);
			editMode.setKey(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_BACKSPACE));
			searchField.setValue("stone");
			int backspace = InputConstants.KEY_BACKSPACE;
			TextInputTestUtil.invokeKeyPress(client.keyboardHandler, client.getWindow().getWindow(), backspace);
			if (!searchField.getValue().equals("ston") || toggles.isEditModeEnabled()) {
				throw new AssertionError("Focused search editing must take precedence over a conflicting global shortcut.");
			}

			searchField.clearFocus();
			TextInputTestUtil.invokeKeyPress(client.keyboardHandler, client.getWindow().getWindow(), backspace);
			if (!toggles.isEditModeEnabled() || !searchField.getValue().equals("ston")) {
				throw new AssertionError("The same shortcut must execute immediately once the search field loses focus.");
			}
		} finally {
			editMode.setKey(originalKey);
			toggles.setEditModeEnabled(originalEditMode);
			searchField.setValue(originalText);
			searchField.focus();
		}
	}

}
