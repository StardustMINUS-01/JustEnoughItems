package mezz.jei.gui.bookmarks.tree;

import mezz.jei.gui.bookmarks.BookmarkIngredientKey;
import mezz.jei.gui.bookmarks.chain.BookmarkContainerStorageScanner;
import mezz.jei.gui.bookmarks.chain.BookmarkExternalStorageSnapshots;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeTreeCraftableItemsTest {
	@Test
	void recognizesAStoredPatternWithoutStockAndRefreshesByItemAndTag() throws Exception {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		var menu = new Object();
		var patternAvailable = new AtomicBoolean(true);
		var pattern = new ItemStack(Items.DIAMOND);
		pattern.getOrCreateTag().putInt("grade", 1);
		var provider = new BookmarkExternalStorageSnapshots.Provider() {
			@Override
			public Optional<BookmarkContainerStorageScanner.StorageSnapshot> scan(Object menu, Object screen, Function<ItemStack, Optional<BookmarkIngredientKey>> keys) {
				return Optional.empty();
			}

			@Override
			public Optional<Boolean> isCraftable(Object source, ItemStack stack) {
				return Optional.of(source == menu && patternAvailable.get() && ItemStack.isSameItemSameTags(stack, pattern));
			}
		};
		try (var ignored = BookmarkExternalStorageSnapshots.registerProvider(provider)) {
			var items = new RecipeTreeCraftableItems();
			assertTrue(items.contains(menu, pattern.copyWithCount(32)));
			assertFalse(items.contains(menu, new ItemStack(Items.DIAMOND)));
			patternAvailable.set(false);
			items.clear();
			assertFalse(items.contains(menu, pattern));
		}
	}
}
