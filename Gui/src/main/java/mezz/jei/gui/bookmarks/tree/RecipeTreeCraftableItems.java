package mezz.jei.gui.bookmarks.tree;

import mezz.jei.gui.bookmarks.chain.BookmarkExternalStorageSnapshots;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;

import java.util.Set;

final class RecipeTreeCraftableItems {
	private final Set<ItemStack> checked = ItemStackLinkedSet.createTypeAndTagSet();
	private final Set<ItemStack> craftable = ItemStackLinkedSet.createTypeAndTagSet();

	boolean contains(Object menu, ItemStack stack) {
		if (!checked.contains(stack)) {
			ItemStack key = stack.copyWithCount(1);
			checked.add(key);
			if (BookmarkExternalStorageSnapshots.isCraftable(menu, key)) {
				craftable.add(key);
			}
		}
		return craftable.contains(stack);
	}

	void clear() {
		checked.clear();
		craftable.clear();
	}
}
