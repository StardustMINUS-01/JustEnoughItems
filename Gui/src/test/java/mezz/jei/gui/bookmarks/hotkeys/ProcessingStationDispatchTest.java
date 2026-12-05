package mezz.jei.gui.bookmarks.hotkeys;

import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.common.network.packets.PacketProcessingStationCraft;
import mezz.jei.gui.bookmarks.chain.BookmarkCraftingScope;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.gui.bookmarks.BookmarkIngredientKey;
import mezz.jei.gui.bookmarks.BookmarkItemMetadata;
import mezz.jei.gui.bookmarks.BookmarkItemType;
import mezz.jei.gui.bookmarks.chain.RecipeChainInput;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessingStationDispatchTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void waitsForMatchingAckAndInventoryChange(boolean inventoryFirst) {
		var recipe = new ResourceLocation("test:repair");
		var chain = List.of(entry(0, recipe, BookmarkItemType.RESULT, "result", 1), entry(1, recipe, BookmarkItemType.INGREDIENT, "material", 1));
		var inventory = List.of(entry(0, null, BookmarkItemType.ITEM, "material", 2));
		var material = new ItemStack(Items.IRON_INGOT, 2);
		var available = List.of(material);
		int menuId = 7;
		var category = view(IRecipeCategory.class, method -> RecipeTypes.ANVIL);
		var slots = view(IRecipeSlotsView.class, method -> List.of());
		var layout = view(IRecipeLayoutDrawable.class, method -> method.equals("getRecipeCategory") ? category : slots);
		var packets = new ArrayList<PacketProcessingStationCraft>();
		var task = new BookmarkAutoCraftingBridge.Task(chain, Set.of(), 2, menuId, () -> inventory,
			() -> available, uid -> Optional.of(layout), packet -> packets.add(assertInstanceOf(PacketProcessingStationCraft.class, packet)),
			() -> true, false, (view, containerId, amount, taskId, requestId, stacks) -> Optional.of(new PacketProcessingStationCraft(containerId, taskId, requestId, RecipeTypes.ANVIL.getUid(), Optional.of(recipe), amount, stacks, new ItemStack(Items.IRON_NUGGET))));
		try {
			assertTrue(task.start());
			assertEquals(1, packets.size());
			var first = packets.get(0);
			assertEquals(task.taskId(), first.taskId());
			if (inventoryFirst) {
				material.shrink(1);
				task.handleAck(first.requestId() + 1, 1);
			} else {
				task.handleAck(first.requestId(), 1);
			}
			assertTrue(task.tick());
			assertEquals(1, packets.size());

			if (inventoryFirst) {
				task.handleAck(first.requestId(), 1);
			} else {
				material.shrink(1);
			}
			assertTrue(task.tick());
			assertEquals(2, packets.size());
			assertEquals(first.requestId() + 1, packets.get(packets.size() - 1).requestId());
			assertTrue(task.tick());
			assertEquals(2, packets.size());
		} finally {
			if (!packets.isEmpty())
				BookmarkProcessingStations.acknowledge(task.taskId(), packets.get(packets.size() - 1).requestId());
			BookmarkCraftingScope.clear();
		}
	}
	private static RecipeChainInput entry(int index, ResourceLocation recipe, BookmarkItemType type, String uid, int amount) {
		return new RecipeChainInput(index, new BookmarkItemMetadata(0, type, 1, amount, BookmarkItemMetadata.CHANCE_FULL,
			RecipeTypes.ANVIL.getUid(), recipe, Set.of(new BookmarkIngredientKey("test:item", uid, null))));
	}

	private static <T> T view(Class<T> type, java.util.function.Function<String, Object> getter) {
		return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
			(proxy, method, args) -> getter.apply(method.getName())));
	}
}
