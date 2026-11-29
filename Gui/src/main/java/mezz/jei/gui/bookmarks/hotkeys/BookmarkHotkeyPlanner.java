package mezz.jei.gui.bookmarks.hotkeys;

import java.util.EnumSet;
import java.util.Set;

public final class BookmarkHotkeyPlanner {
	private BookmarkHotkeyPlanner() {
	}

	public static Set<BookmarkHotkeyAction> plan(BookmarkHotkeyContext context) {
		Set<BookmarkHotkeyAction> actions = EnumSet.noneOf(BookmarkHotkeyAction.class);
		switch (context.subject()) {
			case INGREDIENT -> addIngredientActions(actions, context);
			case ITEM_BOOKMARK -> addItemBookmarkActions(actions, context);
			case RECIPE_BOOKMARK -> addRecipeBookmarkActions(actions, context);
			case EMPTY_GROUP_PANEL -> actions.add(BookmarkHotkeyAction.GROUP_CREATE_OR_INCLUDE_DRAG);
			case DEFAULT_GROUP_CONTROL -> addDefaultGroupActions(actions);
			case GROUP -> addGroupActions(actions, context);
		}
		addCopyActions(actions, context);
		return actions;
	}

	private static void addIngredientActions(Set<BookmarkHotkeyAction> actions, BookmarkHotkeyContext context) {
		if (!context.hasIngredient()) {
			return;
		}
		actions.add(BookmarkHotkeyAction.OPEN_RECIPE);
		actions.add(BookmarkHotkeyAction.OPEN_USAGE);
		actions.add(BookmarkHotkeyAction.ADD_BOOKMARK);
		actions.add(BookmarkHotkeyAction.ADD_BOOKMARK_WITH_COUNT);
		if (context.hasRecipe()) {
			actions.add(BookmarkHotkeyAction.ADD_RECIPE_BOOKMARK);
			actions.add(BookmarkHotkeyAction.ADD_RECIPE_BOOKMARK_WITH_COUNT);
		}
	}

	private static void addItemBookmarkActions(Set<BookmarkHotkeyAction> actions, BookmarkHotkeyContext context) {
		if (!context.hasIngredient()) {
			return;
		}
		actions.add(BookmarkHotkeyAction.OPEN_RECIPE);
		actions.add(BookmarkHotkeyAction.OPEN_USAGE);
		actions.add(BookmarkHotkeyAction.REMOVE_ITEM_BOOKMARK);
		addScrollActions(actions);
	}

	private static void addRecipeBookmarkActions(Set<BookmarkHotkeyAction> actions, BookmarkHotkeyContext context) {
		actions.add(BookmarkHotkeyAction.REMOVE_RECIPE_BOOKMARK);
		addScrollActions(actions);
		actions.add(BookmarkHotkeyAction.TOGGLE_INPUT_NONCONSUMABLE);
		if (context.canTransferRecipe()) {
			actions.add(BookmarkHotkeyAction.TRANSFER_RECIPE_ONCE);
		}
		if (context.canMaxTransferRecipe()) {
			actions.add(BookmarkHotkeyAction.TRANSFER_RECIPE_MAX);
		}
	}

	private static void addGroupActions(Set<BookmarkHotkeyAction> actions, BookmarkHotkeyContext context) {
		actions.add(BookmarkHotkeyAction.GROUP_CREATE_OR_INCLUDE_DRAG);
		if (!context.isGrouped()) {
			return;
		}
		actions.add(BookmarkHotkeyAction.GROUP_EXCLUDE_DRAG);
		actions.add(BookmarkHotkeyAction.GROUP_MOVE_DRAG);
		actions.add(BookmarkHotkeyAction.GROUP_DROP_DRAG);
		actions.add(BookmarkHotkeyAction.GROUP_TOGGLE_VIEW_MODE);
		actions.add(BookmarkHotkeyAction.GROUP_TOGGLE_COLLAPSED);
		actions.add(BookmarkHotkeyAction.GROUP_TOGGLE_CRAFTING);
		actions.add(BookmarkHotkeyAction.GROUP_REMOVE);
		actions.add(BookmarkHotkeyAction.SHIFT_AMOUNT);
		actions.add(BookmarkHotkeyAction.SHIFT_AMOUNT_STEP);
		actions.add(BookmarkHotkeyAction.SHIFT_GROUP_AMOUNT);
		actions.add(BookmarkHotkeyAction.CYCLE_PERMUTATION);
	}

	private static void addDefaultGroupActions(Set<BookmarkHotkeyAction> actions) {
		actions.add(BookmarkHotkeyAction.GROUP_TOGGLE_VIEW_MODE);
		actions.add(BookmarkHotkeyAction.GROUP_TOGGLE_COLLAPSED);
		actions.add(BookmarkHotkeyAction.GROUP_TOGGLE_CRAFTING);
		actions.add(BookmarkHotkeyAction.SHIFT_AMOUNT);
		actions.add(BookmarkHotkeyAction.SHIFT_AMOUNT_STEP);
	}

	private static void addScrollActions(Set<BookmarkHotkeyAction> actions) {
		actions.add(BookmarkHotkeyAction.SHIFT_AMOUNT);
		actions.add(BookmarkHotkeyAction.SHIFT_AMOUNT_STEP);
		actions.add(BookmarkHotkeyAction.CYCLE_PERMUTATION);
	}

	private static void addCopyActions(Set<BookmarkHotkeyAction> actions, BookmarkHotkeyContext context) {
		if (!context.hasIngredient()) {
			return;
		}
		actions.add(BookmarkHotkeyAction.COPY_NAME);
		actions.add(BookmarkHotkeyAction.COPY_OREDICT);
		actions.add(BookmarkHotkeyAction.COPY_ID);
	}
}
