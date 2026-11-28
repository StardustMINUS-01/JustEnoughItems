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
	private boolean open;
	private int firstRow;
	private int observedChapter = -1;
	private int lastClickedChapter = -1;
	private long lastClickTime;
	private boolean lastClickOnHeader;
	private @Nullable EditBox editor;
	private int editingChapter;
	private boolean editingHeader;

	BookmarkChapterNavigation(BookmarkOverlay overlay) {
		this.overlay = overlay;
	}

	private Component label(BookmarkChapter chapter) {
		if (chapter.favorites()) {
			return Component.literal("★ ").append(chapter.title().isBlank() ? Component.translatable("gui.jei.bookmark.chapter.favorites") : Component.literal(chapter.title()));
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
		if (!open)
			return;
		Minecraft minecraft = Minecraft.getInstance();
		List<BookmarkChapter> chapters = list.getChapters();
		int rows = Math.min(8, chapters.size() + 1);
		firstRow = Math.min(firstRow, chapters.size() + 1 - rows);
		int width = Math.min(Math.max(area.width(), 110), minecraft.getWindow().getGuiScaledWidth());
		int height = rows * 18;
		int y = area.y() + area.height();
		if (y + height > minecraft.getWindow().getGuiScaledHeight())
			y = Math.max(0, area.y() - height);
		menu = new ImmutableRect2i(Math.min(area.x(), minecraft.getWindow().getGuiScaledWidth() - width), y, width, height);
		graphics.pose().pushPose();
		graphics.pose().translate(0, 0, 500);
		graphics.fill(menu.x(), menu.y(), menu.x() + width, menu.y() + height, 0xFF202020);
		for (int row = 0; row < rows; row++) {
			int index = firstRow + row;
			int top = y + row * 18;
			boolean hovered = menu.contains(mouseX, mouseY) && mouseY >= top && mouseY < top + 18;
			if (hovered)
				graphics.fill(menu.x(), top, menu.x() + width, top + 18, 0xFF505050);
			String text = index == chapters.size() ? "+" : label(chapters.get(index)).getString();
			if (editor != null && !editingHeader && index < chapters.size() && chapters.get(index).id() == editingChapter) {
				editor.setRectangle(width - 2, 16, menu.x() + 1, top + 1);
				editor.render(graphics, mouseX, mouseY, partialTicks);
			} else {
				graphics.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(text, width - 8), menu.x() + 4, top + 5,
					index < chapters.size() && chapters.get(index).active() ? 0xFFFFFF55 : 0xFFFFFFFF);
			}
			if (hovered && index == chapters.size())
				graphics.renderTooltip(minecraft.font, Component.translatable("gui.jei.bookmark.chapter.create"), mouseX, mouseY);
		}
		graphics.pose().popPose();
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
		if (!overlay.isListDisplayed() || editor == null && !open &&
			(!input.isMouseInput() || !area.contains(input.getMouseX(), input.getMouseY()))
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
			if (open && input.getKey().getValue() == GLFW.GLFW_KEY_ESCAPE) {
				if (!input.isSimulate())
					open = false;
				return;
			}
			return;
		}
		double x = input.getMouseX(), y = input.getMouseY();
		int click = input.getKey().getValue();
		boolean header = area.contains(x, y);
		boolean popup = open && menu.contains(x, y);
		if (!header && !open)
			return;
		if (!header && !popup) {
			open = false;
			return;
		}
		if (overlay.getSortDragState() != null || overlay.getGroupPanelDrag() != null)
			return;
		List<BookmarkChapter> chapters = overlay.getBookmarkList().getChapters();
		int row = popup ? firstRow + (int) (y - menu.y()) / 18 : -1;
		BookmarkChapter chapter = row >= 0 && row < chapters.size() ? chapters.get(row) : chapters.stream().filter(BookmarkChapter::active).findFirst().orElseThrow();
		if (click == InputConstants.MOUSE_BUTTON_RIGHT) {
			if (row < chapters.size()) {
				if (overlay.getBookmarkList().deleteChapter(chapter.id())) {
					observedChapter = -1;
					overlay.getContents().updateLayout(false);
					BookmarkOverlay.playClickSound();
				}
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
			lastClickOnHeader = header;
			if (header) {
				open = !open;
				firstRow = 0;
			} else if (row >= 0 && row <= chapters.size()) {
				select(row == chapters.size() ? overlay.getBookmarkList().createChapter() : chapters.get(row).id(), x, y);
				open = row < chapters.size();
			}
		}
		return;
	}

	@Override
	public boolean scroll(double x, double y, double dx, double dy) {
		if (!overlay.isListDisplayed())
			return false;
		if (editor != null)
			return true;
		if (dy == 0)
			return false;
		List<BookmarkChapter> chapters = overlay.getBookmarkList().getChapters();
		if (open && menu.contains(x, y)) {
			firstRow = Math.max(0, Math.min(Math.max(0, chapters.size() + 1 - 8), firstRow + (dy > 0 ? -1 : 1)));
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
		open = false;
		lastClickedChapter = -1;
	}

	boolean isMenuHovered(double x, double y) {
		return overlay.isListDisplayed() && (open || editor != null || area.contains(x, y));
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
		ImmutableRect2i bounds = header ? area : new ImmutableRect2i(menu.x() + 1, menu.y() + (row - firstRow) * 18 + 1, menu.width() - 2, 16);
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
