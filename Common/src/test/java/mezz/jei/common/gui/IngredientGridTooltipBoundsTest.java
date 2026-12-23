package mezz.jei.common.gui;

import mezz.jei.common.gui.IngredientGridTooltipComponent.RenderedBounds;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IngredientGridTooltipBoundsTest {
	@Test
	void translatedAndScaledGridHitsVisibleCandidates() {
		var pose = new Matrix4f().translate(100, 30, 400).scale(2, 0.5f, 1);
		var bounds = new RenderedBounds(-10, 20, 44, 46, pose);
		pose.identity();

		assertTrue(bounds.contains(80, 40));
		assertFalse(bounds.contains(79.99, 40));
		assertFalse(bounds.contains(168, 40));
		assertFalse(bounds.contains(80, 63));
		assertEquals(-1, bounds.getIngredientIndex(87.99, 42, 2, 2, 0, 3));
		assertEquals(0, bounds.getIngredientIndex(88, 42, 2, 2, 0, 3));
		assertEquals(0, bounds.getIngredientIndex(123.99, 42, 2, 2, 0, 3));
		assertEquals(1, bounds.getIngredientIndex(124, 42, 2, 2, 0, 3));
		assertEquals(2, bounds.getIngredientIndex(88, 51, 2, 2, 0, 3));
		assertEquals(-1, bounds.getIngredientIndex(124, 51, 2, 2, 0, 3));
		assertEquals(2, bounds.getIngredientIndex(88, 46.5, 2, 2, 9, 3));
	}

	@Test
	void gridWithNoVisibleAreaDoesNotCaptureInput() {
		assertFalse(RenderedBounds.EMPTY.contains(0, 0));
		var collapsed = new RenderedBounds(0, 0, 44, 46, new Matrix4f().translation(30, 50, 0).scale(0, 1, 1));
		assertTrue(collapsed.isEmpty());
		assertFalse(collapsed.contains(30, 55));
		assertEquals(-1, collapsed.getIngredientIndex(30, 55, 2, 2, 0, 4));
	}
}
