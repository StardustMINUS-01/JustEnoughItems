package mezz.jei.gui.bookmarks.tree;

import mezz.jei.common.search.compact.PinyinQuery;

import java.util.Locale;
import java.util.function.Predicate;

final class RecipeTreeSearch {
	private RecipeTreeSearch() {}

	static Predicate<String> compile(String text, int flags) {
		String[] words = text.strip().toLowerCase(Locale.ROOT).split("(?U)\\s+");
		PinyinQuery[] queries = new PinyinQuery[words.length];
		for (int i = 0; i < words.length; i++) {
			queries[i] = PinyinQuery.compile(words[i], flags);
		}
		return name -> {
			for (int i = 0; i < words.length; i++) {
				if (!name.contains(words[i]) && (queries[i] == null || !queries[i].matches(name))) {
					return false;
				}
			}
			return true;
		};
	}
}
