package mezz.jei.gui.elements;

import mezz.jei.common.util.ImmutableRect2i;
import net.minecraft.client.gui.GuiGraphics;

public final class PopupMenuRenderer {
	private static final int ROW = 0xFF202020;
	private static final int HIGHLIGHT = 0xFF505050;
	private static final int BORDER = 0xFF818181;

	private PopupMenuRenderer() {}

	public static void drawRow(GuiGraphics graphics, ImmutableRect2i bounds, int top, int rowHeight, boolean hovered) {
		graphics.fill(bounds.x(), top, bounds.x() + bounds.width(), top + rowHeight, hovered ? HIGHLIGHT : ROW);
		graphics.hLine(bounds.x(), bounds.x() + bounds.width() - 1, top, HIGHLIGHT);
	}

	public static void drawBorder(GuiGraphics graphics, ImmutableRect2i bounds) {
		graphics.renderOutline(bounds.x(), bounds.y(), bounds.width(), bounds.height(), BORDER);
	}
}
