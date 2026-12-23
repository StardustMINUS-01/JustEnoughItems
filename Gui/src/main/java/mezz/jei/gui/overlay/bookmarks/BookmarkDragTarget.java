package mezz.jei.gui.overlay.bookmarks;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import mezz.jei.common.util.ImmutableRect2i;
import mezz.jei.gui.bookmarks.IBookmark;
import mezz.jei.gui.overlay.elements.IElement;
import mezz.jei.gui.overlay.ingredients.IngredientListSlot;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** A drop area and the bookmark's destination index after it is removed from its old position. */
public record BookmarkDragTarget(ImmutableRect2i area, int index) {
	static List<BookmarkDragTarget> createSlotTargets(List<IngredientListSlot> slots, List<IElement<?>> elements, IBookmark draggedBookmark) {
		List<BookmarkDragTarget> targets = new ArrayList<>(slots.size() + 3);
		// Short lists cost less to scan directly than to build a lookup table.
		ToIntFunction<IElement<?>> indexOf = elements.size() > 256 && slots.size() > 32
			? indexVisibleElements(slots, elements)::getInt
			: elements::indexOf;
		int draggedIndex = elements.indexOf(draggedBookmark.getElement());
		int nextIndex = -1;
		// Walk backwards so gaps can use the next occupied slot as their insertion point.
		for (IngredientListSlot slot : slots.reversed()) {
			IElement<?> element = slot.getElement();
			if (element != null) {
				int index = indexOf.applyAsInt(element);
				targets.add(new BookmarkDragTarget(slot.getArea(), index));
				nextIndex = index;
				if (draggedIndex < index) {
					nextIndex--;
				}
			} else if (nextIndex >= 0) {
				targets.add(new BookmarkDragTarget(slot.getArea(), nextIndex));
			}
		}
		return targets.reversed();
	}

	private static Object2IntOpenHashMap<IElement<?>> indexVisibleElements(List<IngredientListSlot> slots, List<IElement<?>> elements) {
		var indices = new Object2IntOpenHashMap<IElement<?>>(slots.size());
		indices.defaultReturnValue(-1);
		for (var slot : slots) {
			if (slot.getElement() != null)
				indices.put(slot.getElement(), -1);
		}
		int remaining = indices.size();
		for (int i = 0; i < elements.size() && remaining > 0; i++) {
			if (indices.replace(elements.get(i), -1, i))
				remaining--;
		}
		return indices;
	}
}
