package mezz.jei.gui.config;

import mezz.jei.gui.favorites.FavoriteRecipeStore;

import mezz.jei.gui.bookmarks.BookmarkGroup;
import mezz.jei.gui.bookmarks.BookmarkItemMetadata;
import mezz.jei.gui.bookmarks.IBookmark;
import org.jetbrains.annotations.Nullable;

public record BookmarkConfigEntry(
	@Nullable BookmarkGroup group,
	@Nullable IBookmark bookmark,
	@Nullable BookmarkItemMetadata metadata,
	@Nullable mezz.jei.gui.bookmarks.BookmarkChapter chapter,
	@Nullable FavoriteRecipeStore.Entry favorite
) {
	public BookmarkConfigEntry(BookmarkGroup group, IBookmark bookmark, BookmarkItemMetadata metadata) {
		this(group, bookmark, metadata, null, null);
	}

	public BookmarkConfigEntry withFavorite(@Nullable FavoriteRecipeStore.Entry entry) {
		return new BookmarkConfigEntry(group, bookmark, metadata, chapter, entry);
	}

	public static BookmarkConfigEntry chapter(mezz.jei.gui.bookmarks.BookmarkChapter chapter) {
		return new BookmarkConfigEntry(null, null, null, chapter, null);
	}
	public static BookmarkConfigEntry group(BookmarkGroup group) {
		return new BookmarkConfigEntry(group, null, null);
	}

	public static BookmarkConfigEntry bookmark(IBookmark bookmark, BookmarkItemMetadata metadata) {
		return new BookmarkConfigEntry(null, bookmark, metadata);
	}
}
