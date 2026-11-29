package mezz.jei.gui.overlay.bookmarks;

import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.common.input.IInternalKeyMappings;
import mezz.jei.common.util.ImmutableRect2i;
import mezz.jei.gui.bookmarks.BookmarkChapter;
import mezz.jei.gui.bookmarks.BookmarkList;
import mezz.jei.common.input.IGuiInputLayer;
import mezz.jei.common.input.interaction.IInputInteraction;
import mezz.jei.common.input.interaction.InputAction;
import mezz.jei.gui.input.ITextInputHandler;
import mezz.jei.common.input.UserInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

final class BookmarkChapterNavigation implements IGuiInputLayer, ITextInputHandler {
	private final BookmarkOverlay overlay;
	private final Button button = Button.builder(Component.empty(), b -> {}).build();
	private ImmutableRect2i area = ImmutableRect2i.EMPTY;
	private ImmutableRect2i menu = ImmutableRect2i.EMPTY;
	private static final int ROW_HEIGHT = 18;
	private static final int EDGE_COLOR = 0xFF818181;
	private static final Component RENAME = Component.translatable("gui.jei.bookmark.chapter.rename");
	private static final Component DELETE = Component.translatable("gui.jei.bookmark.chapter.delete");
	private ImmutableRect2i actions = ImmutableRect2i.EMPTY;
	private int actionChapter;
	private boolean actionOnHeader;
	private boolean open;
	private int firstRow;
	private int observedChapter = -1;
	private int lastClickedChapter = -1;
	private long lastClickTime;
	private boolean lastClickOnHeader;
	private double lastClickX, lastClickY;
	private @Nullable EditBox editor;
	private int editingChapter;
	private boolean editingHeader;

	BookmarkChapterNavigation(BookmarkOverlay overlay) {
		this.overlay = overlay;
	}

	private Component label(BookmarkChapter chapter) {
		if (chapter.favorites()) {
			return Component.empty().append(Component.literal("★ ").withStyle(net.minecraft.ChatFormatting.WHITE)).append(chapter.title().isBlank() ? Component.translatable("gui.jei.bookmark.chapter.favorites") : Component.literal(chapter.title()));
		}
		return Component.literal(chapter.title());
	}

	void draw(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
		BookmarkList list = overlay.getBookmarkList();
		if (observedChapter != list.getActiveChapterId()) {
			restorePage();
			observedChapter = list.getActiveChapterId();
		}
		list.rememberChapterPage(overlay.getContents().getPageDelegate().getPageNumber());
		area = overlay.getContents().getLeadingNavigationArea();
		if (area.isEmpty()) {
			clearFocus();
			return;
		}
		BookmarkChapter current = list.getActiveChapter();
		button.setRectangle(area.width(), area.height(), area.x(), area.y());
		button.setMessage(label(current));
		if (editor != null && editingHeader) {
			editor.setRectangle(area.width(), area.height(), area.x(), area.y());
			editor.render(graphics, mouseX, mouseY, partialTicks);
		} else {
			button.render(graphics, mouseX, mouseY, partialTicks);
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (!open && actions.isEmpty()) {
			if (area.contains(mouseX, mouseY) && editor == null) {
				graphics.renderTooltip(minecraft.font, Component.translatable("gui.jei.bookmark.chapter.controls"), mouseX, mouseY);
			}
			return;
		}
		graphics.pose().pushPose();
		graphics.pose().translate(0, 0, 500);
		if (open) {
			drawChapters(graphics, mouseX, mouseY, partialTicks);
		}
		if (!actions.isEmpty()) {
			for (int i = 0; i < 2; i++) {
				int top = actions.y() + i * ROW_HEIGHT;
				boolean enabled = i == 0 || list.canDeleteChapter(actionChapter);
				drawRow(graphics, actions, top, enabled && actions.contains(mouseX, mouseY) && mouseY >= top && mouseY < top + ROW_HEIGHT);
				graphics.drawString(minecraft.font, i == 0 ? RENAME : DELETE, actions.x() + 4, top + 5, enabled ? 0xFFFFFFFF : 0xFF888888);
			}
			graphics.renderOutline(actions.x(), actions.y(), actions.width(), actions.height(), EDGE_COLOR);
		}
		graphics.pose().popPose();
	}

	private static void drawRow(GuiGraphics graphics, ImmutableRect2i bounds, int top, boolean hovered) {
		graphics.fill(bounds.x(), top, bounds.x() + bounds.width(), top + ROW_HEIGHT, hovered ? 0xFF505050 : 0xFF202020);
		graphics.hLine(bounds.x(), bounds.x() + bounds.width() - 1, top, 0xFF505050);
	}

	private void drawChapters(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
		var minecraft = Minecraft.getInstance();
		var list = overlay.getBookmarkList();
		List<BookmarkChapter> chapters = list.getChapters();
		int rows = Math.min(Math.min(8, Math.max(1, minecraft.getWindow().getGuiScaledHeight() / ROW_HEIGHT)), chapters.size() + 1);
		firstRow = Math.min(firstRow, chapters.size() + 1 - rows);
		int width = Math.min(Math.max(area.width(), 110), minecraft.getWindow().getGuiScaledWidth());
		int height = rows * ROW_HEIGHT;
		int y = area.y() + area.height();
		if (y + height > minecraft.getWindow().getGuiScaledHeight())
			y = Math.max(0, area.y() - height);
		menu = new ImmutableRect2i(Math.min(area.x(), minecraft.getWindow().getGuiScaledWidth() - width), y, width, height);

		for (int row = 0; row < rows; row++) {
			int index = firstRow + row;
			int top = y + row * ROW_HEIGHT;
			boolean hovered = menu.contains(mouseX, mouseY) && mouseY >= top && mouseY < top + ROW_HEIGHT;
			drawRow(graphics, menu, top, hovered && actions.isEmpty());
			if (editor != null && !editingHeader && index < chapters.size() && chapters.get(index).id() == editingChapter) {
				editor.setRectangle(width - 2, 16, menu.x() + 1, top + 1);
				editor.render(graphics, mouseX, mouseY, partialTicks);
			} else {
				Component text = index == chapters.size() ? Component.literal("+") : label(chapters.get(index));
				int color = index == chapters.size() ? 0xFFFFFFFF : chapters.get(index).favorites() ? 0xFFFFCE70 : chapters.get(index).active() ? 0xFFFFFF55 : 0xFFFFFFFF;
				var visibleText = Language.getInstance().getVisualOrder(minecraft.font.substrByWidth(text, width - 8));
				graphics.drawString(minecraft.font, visibleText, menu.x() + 4, top + 5, color);
			}
			if (hovered && actions.isEmpty() && index == chapters.size())
				graphics.renderTooltip(minecraft.font, Component.translatable("gui.jei.bookmark.chapter.create"), mouseX, mouseY);
		}
		graphics.renderOutline(menu.x(), menu.y(), width, height, EDGE_COLOR);
	}

	@Override
	public void draw(GuiGraphics graphics, int mouseX, int mouseY) {
		if (overlay.isListDisplayed())
			draw(graphics, mouseX, mouseY, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
		else
			clearFocus();
	}

	@Override
	public boolean isMouseOver(double x, double y) { return isMenuHovered(x, y); }

	private void restorePage() {
		var pages = overlay.getContents().getPageDelegate();
		int target = Math.min(overlay.getBookmarkList().getChapterPage(), Math.max(0, pages.getPageCount() - 1));
		while (pages.getPageNumber() > target && pages.previousPage()) {}
		while (pages.getPageNumber() < target && pages.nextPage()) {}
	}

	private void select(int id, double mouseX, double mouseY) {
		BookmarkList list = overlay.getBookmarkList();
		list.rememberChapterPage(overlay.getContents().getPageDelegate().getPageNumber());
		BookmarkSortDragState drag = overlay.getSortDragState();
		if (drag != null && drag.isGroupDrag()) {
			int group = list.moveGroupToChapter(drag.getSourceGroupId(), id);
			if (list.getActiveChapterId() != id) {
				return;
			}
			drag.continueGroupDrag(group);
		} else {
			list.selectChapter(id);
		}
		overlay.getContents().updateLayout(false);
		observedChapter = -1;
		open = false;
		BookmarkOverlay.playClickSound();
	}

	@Override
	public Optional<IInputInteraction> beginInput(Screen screen, UserInput input, IInternalKeyMappings keys) {
		if (!overlay.isListDisplayed() || editor == null && !open && actions.isEmpty() &&
			(!input.isMouseInput() || !isMouseOver(input.getMouseX(), input.getMouseY()))
		) {
			return Optional.empty();
		}
		if (editor != null && input.isKeyboardInput()) {
			return Optional.of(new IInputInteraction() {
				@Override
				public boolean consumesCharacters() {
					return false;
				}

				@Override
				public void complete(UserInput completed) {
					completeInput(completed);
				}
			});
		}
		return Optional.of(new InputAction(this::completeInput).when(overlay::isListDisplayed));
	}

	private void completeInput(UserInput input) {
		if (!overlay.isListDisplayed())
			return;
		if (editor != null) {
			if (!input.isSimulate()) {
				int key = input.getKey().getValue();
				if (input.getKey().getType() == InputConstants.Type.MOUSE) {
					if (editor.isMouseOver(input.getMouseX(), input.getMouseY()))
						editor.mouseClicked(input.getMouseX(), input.getMouseY(), key);
					else
						finishEditing(true);
				} else if (key == GLFW.GLFW_KEY_ESCAPE) {
					finishEditing(false);
				} else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
					finishEditing(true);
				} else {
					input.ifKeyboardEvent(editor::keyPressed);
				}
			}
			return;
		}
		if (input.getKey().getType() != InputConstants.Type.MOUSE) {
			if (input.getKey().getValue() == GLFW.GLFW_KEY_ESCAPE && !input.isSimulate()) {
				if (actions.isEmpty())
					open = false;
				else
					actions = ImmutableRect2i.EMPTY;
				return;
			}
			return;
		}
		double x = input.getMouseX(), y = input.getMouseY();
		int click = input.getKey().getValue();
		if (!actions.isEmpty()) {
			var bounds = actions;
			actions = ImmutableRect2i.EMPTY;
			if (bounds.contains(x, y) && click == InputConstants.MOUSE_BUTTON_LEFT) {
				var list = overlay.getBookmarkList();
				if (y >= bounds.y() + ROW_HEIGHT) {
					if (list.deleteChapter(actionChapter)) {
						open = false;
						observedChapter = -1;
						overlay.getContents().updateLayout(false);
						BookmarkOverlay.playClickSound();
					}
				} else {
					var chapters = list.getChapters();
					for (int i = 0; i < chapters.size(); i++) {
						if (chapters.get(i).id() == actionChapter) {
							beginEditing(chapters.get(i), actionOnHeader, i);
							break;
						}
					}
				}
			} else if (!bounds.contains(x, y) && !menu.contains(x, y)) {
				open = false;
			}
			return;
		}
		boolean header = area.contains(x, y);
		boolean popup = open && menu.contains(x, y);
		if (!header && !open) {
			if (click == InputConstants.MOUSE_BUTTON_LEFT && isSecondRowClick(x, y)) {
				lastClickedChapter = -1;
				beginEditing(overlay.getBookmarkList().getActiveChapter(), true, -1);
			}
			return;
		}
		if (!header && !popup) {
			open = false;
			return;
		}
		if (overlay.getSortDragState() != null || overlay.getGroupPanelDrag() != null)
			return;
		List<BookmarkChapter> chapters = overlay.getBookmarkList().getChapters();
		int row = popup ? firstRow + (int) (y - menu.y()) / ROW_HEIGHT : -1;
		BookmarkChapter chapter = row >= 0 && row < chapters.size() ? chapters.get(row) : chapters.stream().filter(BookmarkChapter::active).findFirst().orElseThrow();
		if (click == InputConstants.MOUSE_BUTTON_RIGHT) {
			if (row < chapters.size()) {
				var minecraft = Minecraft.getInstance();
				var window = minecraft.getWindow();
				int width = Math.min(window.getGuiScaledWidth(), Math.max(minecraft.font.width(RENAME), minecraft.font.width(DELETE)) + 12);
				actions = new ImmutableRect2i(Math.clamp((int) x, 0, window.getGuiScaledWidth() - width),
					Math.clamp((int) y, 0, Math.max(0, window.getGuiScaledHeight() - ROW_HEIGHT * 2)), width, ROW_HEIGHT * 2);
				actionOnHeader = header;
				actionChapter = chapter.id();
				lastClickedChapter = -1;
			}
		} else if (click == InputConstants.MOUSE_BUTTON_LEFT) {
			long now = net.minecraft.Util.getMillis();
			if (row < chapters.size() && lastClickedChapter == chapter.id() && lastClickOnHeader == header && now - lastClickTime <= 250) {
				lastClickedChapter = -1;
				beginEditing(chapter, header, row);
				return;
			}
			lastClickedChapter = row == chapters.size() ? -1 : chapter.id();
			lastClickTime = now;
			lastClickX = x;
			lastClickY = y;
			lastClickOnHeader = header;
			if (header) {
				open = !open;
				firstRow = 0;
			} else if (row >= 0 && row <= chapters.size()) {
				select(row == chapters.size() ? overlay.getBookmarkList().createChapter() : chapters.get(row).id(), x, y);
			}
		}
		return;
	}

	@Override
	public boolean scroll(double x, double y, double dx, double dy) {
		if (!overlay.isListDisplayed())
			return false;
		if (editor != null || !actions.isEmpty())
			return true;
		if (dy == 0)
			return false;
		List<BookmarkChapter> chapters = overlay.getBookmarkList().getChapters();
		if (open && menu.contains(x, y)) {
			firstRow = Math.max(0, Math.min(Math.max(0, chapters.size() + 1 - menu.height() / ROW_HEIGHT), firstRow + (dy > 0 ? -1 : 1)));
			return true;
		}
		if (!area.contains(x, y))
			return false;
		var drag = overlay.getSortDragState();
		if (overlay.getGroupPanelDrag() != null || drag != null && !drag.isGroupDrag())
			return true;
		int current = 0;
		while (!chapters.get(current).active())
			current++;
		int next = Math.floorMod(current + (dy > 0 ? -1 : 1), chapters.size());
		if (next != current)
			select(chapters.get(next).id(), x, y);
		return true;
	}

	@Override
	public void clearFocus() {
		finishEditing(false);
		actions = ImmutableRect2i.EMPTY;
		open = false;
		lastClickedChapter = -1;
	}

	private boolean isSecondRowClick(double x, double y) {
		return !lastClickOnHeader && lastClickedChapter >= 0 && lastClickedChapter == overlay.getBookmarkList().getActiveChapterId() &&
			net.minecraft.Util.getMillis() - lastClickTime <= 250 && Math.abs(x - lastClickX) < 3 && Math.abs(y - lastClickY) < 3;
	}

	boolean isMenuHovered(double x, double y) {
		return overlay.isListDisplayed() && (open || !actions.isEmpty() || editor != null || area.contains(x, y) || isSecondRowClick(x, y));
	}

	@Override
	public boolean hasKeyboardPriority() {
		return hasKeyboardFocus() || overlay.isListDisplayed() && (open || !actions.isEmpty());
	}

	@Override
	public boolean hasKeyboardFocus() {
		return overlay.isListDisplayed() && editor != null;
	}

	@Override
	public void focus() {
		if (editor != null) {
			editor.setFocused(true);
		}
	}

	@Override
	public void resetInput() {
		clearFocus();
	}

	@Override
	public boolean onCharTyped(char codePoint, int modifiers) {
		if (editor == null)
			return false;
		editor.charTyped(codePoint, modifiers);
		return true;
	}

	private void beginEditing(BookmarkChapter chapter, boolean header, int row) {
		editingChapter = chapter.id();
		editingHeader = header;
		open = !header;
		ImmutableRect2i bounds = header ? area : new ImmutableRect2i(menu.x() + 1, menu.y() + (row - firstRow) * ROW_HEIGHT + 1, menu.width() - 2, 16);
		editor = new EditBox(Minecraft.getInstance().font, bounds.x(), bounds.y(), bounds.width(), bounds.height(), Component.translatable("gui.jei.bookmark.chapter.rename"));
		editor.setMaxLength(256);
		editor.setValue(chapter.title());
		editor.setFocused(true);
		editor.setCursorPosition(chapter.title().length());
		editor.setHighlightPos(0);
	}

	private void finishEditing(boolean save) {
		if (editor != null) {
			if (save)
				overlay.getBookmarkList().renameChapter(editingChapter, editor.getValue());
			editor = null;
		}
	}

}
