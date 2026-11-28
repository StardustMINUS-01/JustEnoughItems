package mezz.jei.gui.bookmarks;

public record BookmarkChapter(int id, String title, int page, boolean active, boolean favorites, boolean favoritesMigrated) {
	public BookmarkChapter(int id, String title, int page, boolean active) {
		this(id, title, page, active, false, false);
	}

	public BookmarkChapter {
		if (!favorites && title.isBlank())
			title = Integer.toString(id);
	}
}
