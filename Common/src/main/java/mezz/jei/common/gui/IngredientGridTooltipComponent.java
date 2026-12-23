package mezz.jei.common.gui;

import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.drawable.IScalableDrawable;
import mezz.jei.common.Internal;
import mezz.jei.common.gui.elements.Scrollbar;
import mezz.jei.common.util.ImmutableRect2i;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.inventory.tooltip.TooltipComponent;

import org.joml.Matrix4fc;

import java.util.List;

public abstract class IngredientGridTooltipComponent<T> implements ClientTooltipComponent, TooltipComponent {
	private static final int CELL_SIZE = 18;
	private static final int BACKGROUND_PADDING = 3;
	private static final int GRID_PADDING = 1;
	private static final int BOTTOM_PADDING = 2;
	private static final int SCROLLBAR_GAP = 2;
	private static final int MAX_COLUMNS = 10;
	private static final int MAX_ROWS = 4;
	protected static final int MAX_VISIBLE_INGREDIENTS = MAX_COLUMNS * MAX_ROWS;
	private static final int MAX_WIDTH = (2 * BACKGROUND_PADDING) + (2 * GRID_PADDING) + (MAX_COLUMNS * CELL_SIZE) + SCROLLBAR_GAP + Scrollbar.WIDTH;

	private final Scrollbar scrollbar;
	private final IDrawableStatic slotBackground;
	private final IScalableDrawable background;
	private final List<T> ingredients;
	private final int columns;
	private final int visibleRows;
	private final int maxRowOffset;
	private final int width;
	private final int height;

	private RenderedBounds bounds = RenderedBounds.EMPTY;
	private float scrollOffsetY;
	private double mouseX;
	private double mouseY;
	private boolean mousePositionSet;

	protected IngredientGridTooltipComponent(List<T> ingredients) {
		this.ingredients = ingredients;
		int count = ingredients.size();
		this.columns = Math.min(count, MAX_COLUMNS);
		int totalRows = GridScrollMath.getTotalRows(count, this.columns);
		this.visibleRows = Math.min(totalRows, MAX_ROWS);
		this.maxRowOffset = GridScrollMath.getHiddenRows(count, this.columns, this.visibleRows);

		int scrollbarSpace = 0;
		if (this.maxRowOffset > 0) {
			scrollbarSpace = SCROLLBAR_GAP + Scrollbar.WIDTH;
		}
		this.width = (2 * BACKGROUND_PADDING) + (2 * GRID_PADDING) + (this.columns * CELL_SIZE) + scrollbarSpace;
		this.height = (2 * BACKGROUND_PADDING) + (2 * GRID_PADDING) + (this.visibleRows * CELL_SIZE) + BOTTOM_PADDING;

		this.scrollbar = new Scrollbar(ImmutableRect2i.EMPTY);
		this.slotBackground = Internal.getTextures().getSlot();
		this.background = Internal.getTextures().getRecipePreviewBackground();
	}

	protected List<T> getIngredientList() {
		return List.copyOf(ingredients);
	}

	static int getMaximumWidth() {
		return MAX_WIDTH;
	}

	@Override
	public int getHeight() {
		return this.height;
	}

	@Override
	public int getWidth(Font font) {
		return this.width;
	}

	@Override
	public void renderImage(Font font, int x, int y, GuiGraphics guiGraphics) {
		this.background.draw(guiGraphics, x, y, this.width, this.height);

		int contentX = x + BACKGROUND_PADDING;
		int contentY = y + BACKGROUND_PADDING;
		this.bounds = new RenderedBounds(x, y, this.width, this.height, guiGraphics.pose().last().pose());
		int gridX = contentX + GRID_PADDING;
		int gridY = contentY + GRID_PADDING;

		int scrollPixelOffset = getScrollPixelOffset();
		int firstRow = scrollPixelOffset / CELL_SIZE;
		int rowPixelOffset = scrollPixelOffset % CELL_SIZE;
		int firstIndex = firstRow * this.columns;
		int renderedRows = this.visibleRows;
		if (rowPixelOffset > 0) {
			renderedRows++;
		}
		int lastIndex = Math.min(firstIndex + (renderedRows * this.columns), this.ingredients.size());
		int hoveredIndex = -1;
		if (this.mousePositionSet) {
			hoveredIndex = getIngredientIndexUnderMouse(this.mouseX, this.mouseY);
		}
		if (rowPixelOffset > 0) {
			guiGraphics.enableScissor(
				gridX,
				gridY,
				gridX + (this.columns * CELL_SIZE),
				gridY + (this.visibleRows * CELL_SIZE)
			);
		}
		try {
			for (int i = firstIndex; i < lastIndex; i++) {
				int column = i % this.columns;
				int displayRow = (i / this.columns) - firstRow;
				int cellX = gridX + (column * CELL_SIZE);
				int cellY = gridY + (displayRow * CELL_SIZE) - rowPixelOffset;
				this.slotBackground.draw(guiGraphics, cellX, cellY);
				drawIngredient(guiGraphics, this.ingredients.get(i), i, cellX + 1, cellY + 1, i == hoveredIndex);
			}
		} finally {
			if (rowPixelOffset > 0) {
				guiGraphics.disableScissor();
			}
		}

		if (this.maxRowOffset > 0) {
			drawScrollbar(guiGraphics, gridX, gridY);
		}
	}

	protected abstract void drawIngredient(
		GuiGraphics guiGraphics,
		T ingredient,
		int index,
		int x,
		int y,
		boolean hovered
	);

	public void setMousePosition(double mouseX, double mouseY) {
		this.mouseX = mouseX;
		this.mouseY = mouseY;
		this.mousePositionSet = true;
	}

	public boolean mouseScrolled(double scrollDeltaY) {
		if (scrollDeltaY == 0 || this.maxRowOffset == 0) {
			return false;
		}
		float scrollAmount;
		if (isSmoothScrolling()) {
			int hiddenPixels = this.maxRowOffset * CELL_SIZE;
			int smoothScrollRate = Internal.getClientConfigs().getClientConfig().smoothScrollRate().get();
			scrollAmount = (float) (scrollDeltaY * smoothScrollRate / (double) hiddenPixels);
		} else {
			scrollAmount = (float) (scrollDeltaY / this.maxRowOffset);
		}
		float newScrollOffsetY = Math.clamp(this.scrollOffsetY - scrollAmount, 0, 1);
		if (Float.compare(newScrollOffsetY, this.scrollOffsetY) == 0) {
			return false;
		}
		this.scrollOffsetY = newScrollOffsetY;
		return true;
	}

	protected void ensureIngredientVisible(int index) {
		if (this.maxRowOffset == 0) {
			return;
		}
		int row = index / this.columns;
		int pixelOffset = Math.clamp(getScrollPixelOffset(),
			Math.max(0, row - this.visibleRows + 1) * CELL_SIZE,
			Math.min(row, this.maxRowOffset) * CELL_SIZE);
		setScrollOffsetY(pixelOffset / (float) (this.maxRowOffset * CELL_SIZE));
	}

	public boolean isMouseOver(double mouseX, double mouseY) {
		return this.bounds.contains(mouseX, mouseY);
	}

	public void clearRenderedBounds() {
		this.bounds = RenderedBounds.EMPTY;
	}

	public boolean isMouseOverScrollbar(double mouseX, double mouseY) {
		return isMouseOver(mouseX, mouseY) && this.scrollbar.isMouseOver(bounds.toLocalX(mouseX), bounds.toLocalY(mouseY));
	}

	public boolean isDraggingScrollbar() {
		return this.scrollbar.isDragging();
	}

	public boolean startScrollbarDrag(double mouseX, double mouseY) {
		if (!isMouseOver(mouseX, mouseY)) {
			return false;
		}
		Scrollbar.ScrollResult result = this.scrollbar.startDrag(
			bounds.toLocalX(mouseX),
			bounds.toLocalY(mouseY),
			this.visibleRows,
			this.maxRowOffset,
			getScrollOffsetY()
		);
		if (result.handled()) {
			setScrollOffsetY(result.scrollOffsetY());
		}
		return result.handled();
	}

	public boolean mouseDragged(double mouseY) {
		if (bounds.isEmpty()) {
			return false;
		}
		Scrollbar.ScrollResult result = this.scrollbar.dragTo(
			bounds.toLocalY(mouseY),
			this.visibleRows,
			this.maxRowOffset,
			getScrollOffsetY()
		);
		if (result.handled()) {
			setScrollOffsetY(result.scrollOffsetY());
		}
		return result.handled();
	}

	public void stopScrollbarDrag() {
		this.scrollbar.stopDrag();
	}

	protected int getIngredientIndexUnderMouse(double mouseX, double mouseY) {
		if (bounds.isEmpty()) {
			return -1;
		}
		return bounds.getIngredientIndex(mouseX, mouseY, columns, visibleRows, getScrollPixelOffset(), ingredients.size());
	}

	record RenderedBounds(int x, int y, int width, int height, float scaleX, float scaleY, float translateX, float translateY) {
		static final RenderedBounds EMPTY = new RenderedBounds(0, 0, 0, 0, 1, 1, 0, 0);

		RenderedBounds(int x, int y, int width, int height, Matrix4fc pose) {
			this(x, y, width, height, pose.m00(), pose.m11(), pose.m30(), pose.m31());
		}

		boolean isEmpty() {
			return width == 0 || height == 0 || scaleX == 0 || scaleY == 0;
		}

		double toLocalX(double screenX) {
			return (screenX - translateX) / scaleX;
		}

		double toLocalY(double screenY) {
			return (screenY - translateY) / scaleY;
		}

		boolean contains(double screenX, double screenY) {
			double localX = toLocalX(screenX) - x;
			double localY = toLocalY(screenY) - y;
			return localX >= 0 && localX < width && localY >= 0 && localY < height;
		}

		int getIngredientIndex(double screenX, double screenY, int columns, int visibleRows, int scrollPixels, int count) {
			double cellX = toLocalX(screenX) - x - BACKGROUND_PADDING - GRID_PADDING;
			double cellY = toLocalY(screenY) - y - BACKGROUND_PADDING - GRID_PADDING;
			if (!(cellX >= 0 && cellX < columns * CELL_SIZE && cellY >= 0 && cellY < visibleRows * CELL_SIZE)) {
				return -1;
			}
			int index = (((int) cellY + scrollPixels) / CELL_SIZE) * columns + (int) cellX / CELL_SIZE;
			return index < count ? index : -1;
		}
	}

	protected T getIngredient(int index) {
		return this.ingredients.get(index);
	}

	private void drawScrollbar(GuiGraphics guiGraphics, int gridX, int gridY) {
		int scrollAreaX = gridX + (this.columns * CELL_SIZE) + SCROLLBAR_GAP;
		ImmutableRect2i scrollbarArea = new ImmutableRect2i(scrollAreaX, gridY, Scrollbar.WIDTH, this.visibleRows * CELL_SIZE);
		this.scrollbar.updateBounds(scrollbarArea);
		int amountMultiplier = 1;
		if (isSmoothScrolling()) {
			amountMultiplier = CELL_SIZE;
		}
		this.scrollbar.draw(
			guiGraphics,
			this.visibleRows * amountMultiplier,
			this.maxRowOffset * amountMultiplier,
			getScrollOffsetY()
		);
	}

	private float getScrollOffsetY() {
		if (this.maxRowOffset == 0) {
			return 0;
		}
		return this.scrollOffsetY;
	}

	private void setScrollOffsetY(float scrollOffsetY) {
		this.scrollOffsetY = Math.clamp(scrollOffsetY, 0, 1);
	}

	private boolean isSmoothScrolling() {
		return Internal.getClientConfigs()
			.getClientConfig()
			.smoothScrollingEnabled()
			.get();
	}

	private int getScrollPixelOffset() {
		if (isSmoothScrolling()) {
			return GridScrollMath.getSmoothScrollPixelOffset(this.maxRowOffset, CELL_SIZE, this.scrollOffsetY);
		}
		int rowOffset = GridScrollMath.getFirstRowForScrollOffset(this.maxRowOffset, this.scrollOffsetY);
		return rowOffset * CELL_SIZE;
	}
}
