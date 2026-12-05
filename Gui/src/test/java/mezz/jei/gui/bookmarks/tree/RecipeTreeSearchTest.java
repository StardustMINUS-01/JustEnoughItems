package mezz.jei.gui.bookmarks.tree;

import mezz.jei.common.search.compact.PinyinOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeTreeSearchTest {
	@ParameterizedTest
	@ValueSource(strings = {"tie ding", "td", "鐵ding", "MEK　ding", "du"})
	void matchesNodeNames(String text) {
		assertTrue(RecipeTreeSearch.compile(text, PinyinOption.ENABLED.bit).test("mek 鐵锭𬭊"));
	}

	@Test
	void respectsFoldingFuzzySoundsAndMissingWords() {
		assertTrue(RecipeTreeSearch.compile("铁", PinyinOption.FOLD.bit).test("鐵"));
		assertFalse(RecipeTreeSearch.compile("tie", PinyinOption.FOLD.bit).test("鐵"));
		assertFalse(RecipeTreeSearch.compile("铁", 0).test("鐵"));
		assertTrue(RecipeTreeSearch.compile("MEK 铁", 0).test("铁 mek"));
		assertFalse(RecipeTreeSearch.compile("tie gold", PinyinOption.ENABLED.bit).test("铁锭"));
		assertFalse(RecipeTreeSearch.compile("lu", PinyinOption.ENABLED.bit).test("怒"));
		assertTrue(RecipeTreeSearch.compile("lu", PinyinOption.ENABLED.bit | PinyinOption.L_N.bit).test("怒"));
	}
}
