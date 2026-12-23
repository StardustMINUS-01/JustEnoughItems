package mezz.jei.gui.overlay.ingredients;

import mezz.jei.common.util.ImmutablePoint2i;
import mezz.jei.common.util.ImmutableRect2i;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

public class IngredientGridLayoutTest {
	private static final int WIDTH = IngredientGridLayout.INGREDIENT_WIDTH;
	private static final int HEIGHT = IngredientGridLayout.INGREDIENT_HEIGHT;

	private static int usableColumns(ImmutableRect2i area, Set<ImmutableRect2i> exclusions, @Nullable ImmutablePoint2i mouse) {
		var grid = new IngredientGrid(null, null, null, null, null, null, null, false);
		grid.updateBounds(area, exclusions, mouse);
		return grid.getUsableColumnCount();
	}

	@Test
	public void smoothScrollMovesBracketRowsWithoutChangingPageCapacity() {
		var grid = new IngredientGrid(null, null, null, null, null, null, null, false);
		var area = new ImmutableRect2i(0, 0, 4 * WIDTH, 2 * HEIGHT);
		grid.updateBounds(area, Set.of(), new ImmutablePoint2i(1, HEIGHT - 1));
		int version = grid.getLayoutVersion();
		grid.set(0, 6, List.of());
		assertNotEquals(version, grid.getLayoutVersion());
		assertEquals(-6, grid.getSlots().findFirst().orElseThrow().getArea().y());
		assertEquals(List.of(3, 4), grid.getUsableColumnsPerRow());
		assertEquals(8, grid.size());
		grid.updateBounds(area, Set.of(), null);
		assertEquals(List.of(4, 4), grid.getUsableColumnsPerRow());
	}

	@Test
	public void usableColumnCountCountsAllColumnsWhenNothingIsBlocked() {
		ImmutableRect2i area = new ImmutableRect2i(0, 0, 4 * WIDTH, 2 * HEIGHT);
		assertEquals(4, usableColumns(area, Set.of(), null));
	}

	@Test
	public void usableColumnCountExcludesBlockedSlotsInFirstRow() {
		ImmutableRect2i area = new ImmutableRect2i(0, 0, 4 * WIDTH, 2 * HEIGHT);
		ImmutableRect2i blockedSlot = new ImmutableRect2i(3 * WIDTH + 2, 0, 4, HEIGHT);
		assertEquals(3, usableColumns(area, Set.of(blockedSlot), null));
	}

	@Test
	public void usableColumnCountExcludesMouseExclusionPoint() {
		ImmutableRect2i area = new ImmutableRect2i(0, 0, 4 * WIDTH, 2 * HEIGHT);
		assertEquals(3, usableColumns(area, Set.of(), new ImmutablePoint2i(0, 0)));
	}

	@Test
	public void usableColumnCountIgnoresBlockedSlotsInLaterRows() {
		ImmutableRect2i area = new ImmutableRect2i(0, 0, 4 * WIDTH, 2 * HEIGHT);
		ImmutableRect2i blockedSlot = new ImmutableRect2i(0, HEIGHT + 2, WIDTH, 4);
		assertEquals(4, usableColumns(area, Set.of(blockedSlot), null));
	}

	@Test
	public void usableColumnCountIgnoresMouseExclusionPointInLaterRows() {
		ImmutableRect2i area = new ImmutableRect2i(0, 0, 4 * WIDTH, 2 * HEIGHT);
		assertEquals(4, usableColumns(area, Set.of(), new ImmutablePoint2i(3 * WIDTH, HEIGHT)));
	}

	@Test
	public void usableColumnCountIsZeroForEmptyArea() {
		assertEquals(0, usableColumns(ImmutableRect2i.EMPTY, Set.of(), null));
	}
}
