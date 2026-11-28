package mezz.jei.gui.recipes;

import mezz.jei.common.input.keys.IJeiKeyMappingWithExtraModifiers;

import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.buttons.IButtonState;
import mezz.jei.api.gui.buttons.IIconButtonController;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.inputs.RecipeSlotUnderMouse;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.common.Internal;
import mezz.jei.common.config.IClientConfig;
import mezz.jei.common.gui.textures.Textures;
import mezz.jei.common.input.IInternalKeyMappings;
import mezz.jei.common.util.JeiClientSoundUtil;
import mezz.jei.common.util.ImmutableRect2i;
import mezz.jei.gui.bookmarks.BookmarkIngredientKey;
import mezz.jei.gui.bookmarks.BookmarkItemMetadataFactory;
import mezz.jei.gui.bookmarks.BookmarkList;
import mezz.jei.gui.elements.IconButton;
import mezz.jei.gui.favorites.FavoriteRecipeStore;
import mezz.jei.gui.favorites.FavoriteRecipeInputs;
import mezz.jei.gui.favorites.FavoriteTreeBookmarkWriter;
import mezz.jei.gui.input.BookmarkKeyInputs;
import mezz.jei.gui.input.FocusedRecipe;
import mezz.jei.gui.input.InputModifiers;
import mezz.jei.common.input.IInputTarget;
import mezz.jei.common.input.interaction.IInputInteraction;
import mezz.jei.common.input.interaction.InputAction;
import mezz.jei.common.input.UserInput;
import mezz.jei.common.input.handlers.InputGroup;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;

public class RecipeFavoriteButton implements IIconButtonController {
	private static final int SELECTED_RESULT_COLOR = 0x66333333;

	private final IRecipeLayoutDrawable<?> recipeLayout;
	private final IDrawable icon;
	private final IconButton button;
	private final BookmarkList bookmarks;
	private final FavoriteRecipeStore favoriteRecipes;
	private final Runnable showBookmarkPanel;
	private final FavoriteTreeBookmarkWriter favoriteTreeBookmarkWriter;
	private final InputSlotSelectionState inputSlotSelectionState;
	private final IClientConfig clientConfig;
	private final FavoriteRecipeTargetSelector targetSelector;
	private final @Nullable FocusedRecipe focusedRecipe;
	private final IIngredientManager ingredientManager;
	private boolean favorite;
	private boolean selectingTarget;

	public static RecipeFavoriteButton create(
		IRecipeLayoutDrawable<?> recipeLayout,
		IIngredientManager ingredientManager,
		FavoriteTreeBookmarkWriter favoriteTreeBookmarkWriter,
		BookmarkList bookmarks,
		@Nullable BookmarkIngredientKey selectedOutput,
		Runnable showBookmarkPanel,
		InputSlotSelectionState inputSlotSelectionState
	) {
		FocusedRecipe focusedRecipe = getFocusedRecipe(recipeLayout);

		FavoriteRecipeTargetSelector targetSelector = FavoriteRecipeTargetSelector.create(
			recipeLayout,
			ingredient -> BookmarkItemMetadataFactory.createPermutationKey(ingredient, ingredientManager),
			selectedOutput
		);
		if (selectedOutput == null && focusedRecipe != null) {
			targetSelector.selectFirstFavorite(bookmarks.getFavoriteRecipes(), focusedRecipe);
		}

		Textures textures = Internal.getTextures();
		IDrawable icon = textures.getRecipeFavorite();

		RecipeFavoriteButton button = new RecipeFavoriteButton(
			recipeLayout,
			icon,
			bookmarks,
			showBookmarkPanel,
			favoriteTreeBookmarkWriter,
			inputSlotSelectionState,
			Internal.getClientConfigs().getClientConfig(),
			targetSelector,
			focusedRecipe,
			ingredientManager
		);
		return button;
	}

	private RecipeFavoriteButton(
		IRecipeLayoutDrawable<?> recipeLayout,
		IDrawable icon,
		BookmarkList bookmarks,
		Runnable showBookmarkPanel,
		FavoriteTreeBookmarkWriter favoriteTreeBookmarkWriter,
		InputSlotSelectionState inputSlotSelectionState,
		IClientConfig clientConfig,
		FavoriteRecipeTargetSelector targetSelector,
		@Nullable FocusedRecipe focusedRecipe,
		IIngredientManager ingredientManager
	) {
		this.recipeLayout = recipeLayout;
		this.icon = icon;
		this.bookmarks = bookmarks;
		this.favoriteRecipes = bookmarks.getFavoriteRecipes();
		this.showBookmarkPanel = showBookmarkPanel;
		this.favoriteTreeBookmarkWriter = favoriteTreeBookmarkWriter;
		this.inputSlotSelectionState = inputSlotSelectionState;
		this.clientConfig = clientConfig;
		this.targetSelector = targetSelector;
		this.focusedRecipe = focusedRecipe;
		this.ingredientManager = ingredientManager;

		this.button = new IconButton(this);
		tick();
	}

	@Override
	public void getTooltips(ITooltipBuilder tooltip) {
		if (targetSelector.selectedKey().isPresent()) {
			if (favorite) {
				tooltip.add(Component.translatable("jei.tooltip.recipe.favorite.remove"));
			} else {
				tooltip.add(Component.translatable("jei.tooltip.recipe.favorite.add"));
			}
			RecipeButtonHotkeyTooltipUtil.addFavoriteButtonHotkeys(tooltip, Internal.getKeyMappings(), targetSelector.hasMultipleTargets());
		}
	}

	public void tick() {
		favorite = targetSelector.selectedKey().flatMap(favoriteRecipes::getManualEntry).filter(entry -> entry.recipe().equals(focusedRecipe)).isPresent();
		button.tick();
	}

	@Override
	public void updateState(IButtonState state) {
		boolean available = targetSelector.targetCount() > 0 && focusedRecipe != null;
		state.setActive(available);
		state.setVisible(available);
		state.setIcon(icon);
		state.setForcePressed(favorite);
	}

	@Override
	public boolean onPress(IJeiUserInput input) {
		if (focusedRecipe == null) {
			return false;
		}
		Optional<BookmarkIngredientKey> selectedTarget = targetSelector.selectedKey();
		if (selectedTarget.isEmpty()) {
			return false;
		}
		if (!input.isSimulate()) {
			toggleFavorite(selectedTarget.get());
		}
		return true;
	}

	public void draw(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
		selectingTarget = isMouseOver(mouseX, mouseY);

		tick();
		drawSelectedResultOverlay(guiGraphics);
		button.draw(guiGraphics, mouseX, mouseY, partialTicks);
		if (favorite) {
			guiGraphics.fill(
				RenderType.gui(),
				button.getX(),
				button.getY(),
				button.getX() + button.getWidth(),
				button.getY() + button.getHeight(),
				0x1100FF00
			);
		}
	}

	public IInputTarget createInputHandler() {
		return new InputGroup(
			"RecipeFavoriteButton",
			new FavoriteOutputSlotInputHandler(),
			new SaveFavoriteTreeInputHandler(),
			button.createInputHandler(),
			new ScrollInputHandler()
		);
	}

	public void updateBounds(ImmutableRect2i area) {
		button.updateBounds(area);
	}

	public boolean isVisible() {
		return button.isVisible();
	}

	public boolean isMouseOver(double mouseX, double mouseY) {
		return button.isMouseOver(mouseX, mouseY);
	}

	public void drawTooltips(GuiGraphics guiGraphics, int mouseX, int mouseY) {
		button.drawTooltips(guiGraphics, mouseX, mouseY);
	}

	private void toggleFavorite(BookmarkIngredientKey selectedTarget) {
		Map<Integer, FavoriteRecipeStore.FavoriteSlotInput> inputs = FavoriteRecipeInputs.capture(
			recipeLayout,
			inputSlotSelectionState,
			ingredientManager
		);
		if (favoriteRecipes.getManualEntry(selectedTarget).filter(entry -> entry.recipe().equals(focusedRecipe)).isPresent()) {
			bookmarks.removeFavorite(selectedTarget);
		} else {
			bookmarks.upsertFavorite(recipeLayout, selectedTarget, inputs);
		}
		tick();
	}

	public static Optional<FavoriteOutputSlotAction> resolveFavoriteOutputSlotAction(
		UserInput input,
		IInternalKeyMappings keyBindings
	) {
		int modifiers = input.getModifiers();
		if (InputModifiers.hasControl(modifiers) || InputModifiers.hasAlt(modifiers)) {
			return Optional.empty();
		}
		if (!IJeiKeyMappingWithExtraModifiers.matchesShortcut(keyBindings.getFavoriteRecipe(), input.getKey())) {
			return Optional.empty();
		}
		if (InputModifiers.hasShift(modifiers)) {
			return Optional.of(FavoriteOutputSlotAction.SAVE_FAVORITE_TREE);
		}
		return Optional.of(FavoriteOutputSlotAction.TOGGLE_FAVORITE);
	}

	public enum FavoriteOutputSlotAction {
		TOGGLE_FAVORITE,
		SAVE_FAVORITE_TREE
	}

	@SuppressWarnings("removal")
	private void drawSelectedResultOverlay(GuiGraphics guiGraphics) {
		if (!selectingTarget) {
			return;
		}
		targetSelector.selectedSlot().ifPresent(slot -> {
			Rect2i layoutArea = recipeLayout.getRect();
			Rect2i slotArea = slot.getRect();
			int x = layoutArea.getX() + slotArea.getX();
			int y = layoutArea.getY() + slotArea.getY();
			guiGraphics.fill(RenderType.gui(), x, y, x + slotArea.getWidth(), y + slotArea.getHeight(), SELECTED_RESULT_COLOR);
			guiGraphics.pose().pushPose();
			guiGraphics.pose().translate(
				x + (slotArea.getWidth() - icon.getWidth()) / 2.0,
				y + (slotArea.getHeight() - icon.getHeight()) / 2.0,
				0
			);
			icon.draw(guiGraphics);
			guiGraphics.pose().popPose();
		});
	}

	private static <R> @Nullable FocusedRecipe getFocusedRecipe(IRecipeLayoutDrawable<R> recipeLayout) {
		R recipe = recipeLayout.getRecipe();
		ResourceLocation recipeUid = recipeLayout.getRecipeCategory().getRegistryName(recipe);
		if (recipeUid == null) {
			return null;
		}
		ResourceLocation recipeTypeUid = recipeLayout.getRecipeCategory().getRecipeType().getUid();
		return new FocusedRecipe(recipeTypeUid, recipeUid);
	}

	private static Rect2i offset(Rect2i area, Rect2i offset) {
		return new Rect2i(
			area.getX() + offset.getX(),
			area.getY() + offset.getY(),
			area.getWidth(),
			area.getHeight()
		);
	}

	private class FavoriteOutputSlotInputHandler implements IInputTarget {
		@Override
		public Optional<IInputInteraction> beginInput(Screen screen, UserInput input, IInternalKeyMappings keyBindings) {
			if (focusedRecipe == null) {
				return Optional.empty();
			}
			Optional<FavoriteOutputSlotAction> action = resolveFavoriteOutputSlotAction(input, keyBindings);
			if (action.isEmpty()) {
				return Optional.empty();
			}
			Optional<BookmarkIngredientKey> target = recipeLayout.getSlotUnderMouse(input.getMouseX(), input.getMouseY())
				.map(RecipeSlotUnderMouse::slot)
				.filter(slot -> slot.getRole() == RecipeIngredientRole.OUTPUT)
				.flatMap(targetSelector::keyForSlot);
			if (target.isEmpty()) {
				return Optional.empty();
			}
			return Optional.of(InputAction.run(() -> {
					switch (action.get()) {
						case TOGGLE_FAVORITE -> toggleFavorite(target.get());
						case SAVE_FAVORITE_TREE -> {
							if (saveFavoriteTree(target).isEmpty()) {
								return;
							}
						}
					}
					JeiClientSoundUtil.playClickSound();
				})
				.within((x, y) -> recipeLayout.getSlotUnderMouse(x, y)
					.map(RecipeSlotUnderMouse::slot)
					.filter(slot -> slot.getRole() == RecipeIngredientRole.OUTPUT)
					.flatMap(targetSelector::keyForSlot)
					.equals(target)));
		}
	}

	private class SaveFavoriteTreeInputHandler implements IInputTarget {
		@Override
		public Optional<IInputInteraction> beginInput(Screen screen, UserInput input, IInternalKeyMappings keyBindings) {
			if (focusedRecipe == null || !isSaveFavoriteTreeInput(input, keyBindings)) {
				return Optional.empty();
			}
			Optional<BookmarkIngredientKey> selected = targetSelector.selectedKey();
			return Optional.of(InputAction.run(() -> {
					if (saveFavoriteTree(selected).isPresent()) {
						JeiClientSoundUtil.playClickSound();
					}
				})
				.within(RecipeFavoriteButton.this::isMouseOver));
		}

		private boolean isSaveFavoriteTreeInput(UserInput input, IInternalKeyMappings keyBindings) {
			return isMouseOver(input.getMouseX(), input.getMouseY()) &&
				BookmarkKeyInputs.isShiftBookmarkKey(input, keyBindings);
		}
	}

	private Optional<Integer> saveFavoriteTree(Optional<BookmarkIngredientKey> selectedOutputKey) {
		Optional<Integer> groupId = favoriteTreeBookmarkWriter.save(
			focusedRecipe,
			clientConfig.favoriteTreeDepth().get(),
			selectedOutputKey,
			inputSlotSelectionState.currentSelections(recipeLayout)
		);
		groupId.ifPresent(ignored -> showBookmarkPanel.run());
		return groupId;
	}

	private class ScrollInputHandler implements IInputTarget {
		@Override
		public Optional<IInputInteraction> beginInput(Screen screen, UserInput input, IInternalKeyMappings keyBindings) {
			return Optional.empty();
		}

		@Override
		public boolean scroll(double mouseX, double mouseY, double scrollDeltaX, double scrollDelta) {
			if (!isMouseOver(mouseX, mouseY)) {
				return false;
			}
			if (targetSelector.scroll(scrollDelta)) {
				selectingTarget = true;
				tick();
				return true;
			}
			return false;
		}
	}
}
