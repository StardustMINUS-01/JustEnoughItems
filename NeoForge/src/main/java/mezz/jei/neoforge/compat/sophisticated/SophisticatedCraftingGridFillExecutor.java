package mezz.jei.neoforge.compat.sophisticated;

import mezz.jei.common.bookmarks.ICraftingGridFillExecutor;
import mezz.jei.neoforge.compat.CompatUtil;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Optional;

/**
 * Optional fill-grid executor for Sophisticated crafting upgrades.
 * Loaded only when SophisticatedCore is installed.
 */
public class SophisticatedCraftingGridFillExecutor implements ICraftingGridFillExecutor {
	public static Optional<SophisticatedCraftingGridFillExecutor> createIfLoaded() {
		return CompatUtil.createIfLoaded(
			"net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase",
			SophisticatedCraftingGridFillExecutor::new
		);
	}

	private SophisticatedCraftingGridFillExecutor() {
	}

	@Override
	public boolean canHandle(AbstractContainerMenu menu) {
		return SophisticatedCraftingGridAccess.find(menu).isPresent();
	}

	@Override
	public int fill(ServerPlayer player, int containerId, List<ItemStack> targetStacks, int multiplier) {
		AbstractContainerMenu menu = player.containerMenu;
		var grid = SophisticatedCraftingGridAccess.prepareGrid(player, containerId, null, targetStacks);
		if (grid.isEmpty()) {
			return 0;
		}
		var access = grid.get();

		int capped = capToMultiplier(player, access, targetStacks, multiplier);
		if (capped > 0) {
			player.getInventory().setChanged();
			menu.broadcastChanges();
		}
		return capped;
	}

	private static int capToMultiplier(ServerPlayer player, SophisticatedCraftingGridAccess access, List<ItemStack> recipeStacks, int multiplier) {
		if (multiplier <= 0) {
			return countFilled(access);
		}
		List<Slot> craftingSlots = access.getCraftingSlots();
		for (int i = 0; i < craftingSlots.size(); i++) {
			Slot slot = craftingSlots.get(i);
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				continue;
			}
			int required = i < recipeStacks.size() ? recipeStacks.get(i).getCount() * multiplier : 0;
			if (stack.getCount() <= required) {
				continue;
			}
			ItemStack excess = stack.copyWithCount(stack.getCount() - required);
			stack.shrink(excess.getCount());
			slot.setChanged();
			insertExcess(player, access, excess);
		}
		return countFilled(access);
	}

	private static void insertExcess(ServerPlayer player, SophisticatedCraftingGridAccess access, ItemStack excess) {
		int remaining = excess.getCount();
		for (int index : access.getInventorySlotIndexes()) {
			if (remaining <= 0) {
				break;
			}
			Slot slot = access.getContainer().getSlot(index);
			ItemStack existing = slot.getItem();
			if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(existing, excess)) {
				continue;
			}
			int room = Math.min(slot.getMaxStackSize(existing), existing.getMaxStackSize()) - existing.getCount();
			if (room <= 0) {
				continue;
			}
			int inserted = Math.min(remaining, room);
			existing.grow(inserted);
			slot.setChanged();
			remaining -= inserted;
		}
		for (int index : access.getInventorySlotIndexes()) {
			if (remaining <= 0) {
				break;
			}
			Slot slot = access.getContainer().getSlot(index);
			if (slot.hasItem() || !slot.mayPlace(excess)) {
				continue;
			}
			ItemStack insertedStack = excess.copy();
			int inserted = Math.min(remaining, Math.min(slot.getMaxStackSize(insertedStack), insertedStack.getMaxStackSize()));
			insertedStack.setCount(inserted);
			slot.set(insertedStack);
			remaining -= inserted;
		}
		if (remaining > 0) {
			ItemStack leftover = excess.copyWithCount(remaining);
			if (!player.getInventory().add(leftover)) {
				player.drop(leftover, false);
			}
		}
	}

	private static int countFilled(SophisticatedCraftingGridAccess access) {
		int filled = 0;
		for (Slot slot : access.getCraftingSlots()) {
			if (!slot.getItem().isEmpty()) {
				filled++;
			}
		}
		return filled;
	}
}
