package mezz.jei.gui.search;

import mezz.jei.common.config.SearchMode;
import mezz.jei.common.search.PrefixInfo;
import mezz.jei.common.search.compact.PinyinOption;
import mezz.jei.gui.ingredients.IListElement;
import mezz.jei.gui.ingredients.IListElementInfo;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeCompletionTest {
	private static final ISearchCompletionProvider PROVIDER = new ISearchCompletionProvider() {
		@Override
		public long getCompletionRevision() { return 0; }
		@Override
		public int getPinyinFlags() { return PinyinOption.ENABLED.bit; }
		@Override
		public List<PrefixInfo<IListElementInfo<?>, IListElement<?>>> getAllPrefixInfos() {
			return List.of(field('\0'), field('@'), field('#'));
		}

		private PrefixInfo<IListElementInfo<?>, IListElement<?>> field(char prefix) {
			return new PrefixInfo<>("test", prefix, Component.empty(), true,
				() -> prefix == '\0' ? SearchMode.ENABLED : SearchMode.REQUIRE_PREFIX, ignored -> List.of(), null);
		}

		@Override
		public List<String> getCompletionStrings(PrefixInfo<IListElementInfo<?>, IListElement<?>> prefix) {
			return switch (prefix.getPrefix()) {
				case '@' -> List.of("example");
				case '#' -> List.of("ingots/iron");
				default -> List.of("Iron Ingot", "铁锭");
			};
		}
	};

	@ParameterizedTest
	@CsvSource({"i:@ex,i:@example", "-o:#ing,-o:#ingots/iron", "i:tie,i:铁锭", "o:ir,o:\"Iron Ingot\"",
		"c:,c:@", "o,o:", "r,r:", "x|-I:@e,x|-I:@example"})
	void completesOnlyTheActiveValue(String text, String expected) {
		var overlay = new SearchCompletionOverlay(PROVIDER, null, () -> 8, true);
		assertEquals(expected, overlay.accept(text, text.length()).orElseThrow().text());
	}

	@Test
	void explicitSelectionBelongsToTheTextAndCursorThatProducedIt() {
		var overlay = new SearchCompletionOverlay(PROVIDER, null, () -> 8, true);
		overlay.update("i:ir", 4);
		overlay.moveSelection(1);
		assertTrue(overlay.hasExplicitSelection("i:ir", 4));
		assertFalse(overlay.hasExplicitSelection("i:ti", 4));
		assertFalse(overlay.hasExplicitSelection("i:ir", 3));
	}

	@Test
	void preservesOperatorsAndSuffixWhenEditingAQuotedPhrase() {
		var overlay = new SearchCompletionOverlay(PROVIDER, null, () -> 8, true);
		String text = "a | -o:\"Iron xyz\" c:coal";
		var edit = overlay.accept(text, text.indexOf(" xyz")).orElseThrow();
		assertEquals("a | -o:\"Iron Ingot\" c:coal", edit.text());
		assertEquals(edit.text().indexOf(" c:coal"), edit.cursor());
	}

	@Test
	void showsPathHelpWithoutOfferingItemNames() {
		var overlay = new SearchCompletionOverlay(PROVIDER, null, () -> 8, true);
		overlay.update("r:", 2);
		assertTrue(overlay.isVisible());
		assertTrue(overlay.accept("r:", 2).isEmpty());
		overlay.update("r:ir", 4);
		assertFalse(overlay.isVisible());
		var items = new SearchCompletionOverlay(PROVIDER, null, () -> 8, false);
		assertTrue(items.accept("i:@ex", 5).isEmpty());
	}

	@Test
	void colorsRolesOnlyInRecipeFieldsAndKeepsQuotedOperatorsLiteral() {
		String text = "-i:#\"x|y\" | o:iron";
		var recipe = colors(text, true, false);
		var items = colors(text, false, false);
		assertNotEquals(recipe.get(1), items.get(1));
		assertEquals(recipe.get(1), recipe.get(3));
		assertEquals(recipe.get(4), recipe.get(6));
		assertEquals(recipe.get(0), recipe.get(text.lastIndexOf('|')));
		assertNotEquals(recipe.get(0), recipe.get(6));
		assertEquals(1, colors(text, true, true).stream().distinct().count());
	}

	private static List<Integer> colors(String text, boolean roles, boolean empty) {
		List<Integer> colors = new ArrayList<>();
		new SearchSyntaxHighlighter(() -> empty, () -> text, PROVIDER, roles).format(text, 0).accept((i, style, cp) -> {
			colors.add(Objects.requireNonNull(style.getColor()).getValue());
			return true;
		});
		return colors;
	}
}
