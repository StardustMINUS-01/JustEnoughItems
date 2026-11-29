package mezz.jei.test.gui.recipes.filtering;

import mezz.jei.gui.recipes.filtering.RecipeFilterMode;
import mezz.jei.gui.recipes.filtering.RecipeFilterSettings;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class RecipeFilterSettingsTest {
	@Test
	public void partitionsDisabledAndPreferredRecipes(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) {
		RecipeFilterSettings settings = new RecipeFilterSettings();
		Assertions.assertEquals(RecipeFilterMode.DEFAULT, settings.getMode());
		var disabled = net.minecraft.resources.ResourceLocation.parse("test:disabled");
		var enabled = net.minecraft.resources.ResourceLocation.parse("test:enabled");
		var manual = new mezz.jei.gui.input.FocusedRecipe(enabled, net.minecraft.resources.ResourceLocation.parse("test:manual"));
		var state = new mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.State(java.util.Set.of(disabled), java.util.Set.of(disabled), java.util.Set.of(manual));
		Assertions.assertFalse(state.allows(disabled, RecipeFilterMode.DEFAULT));
		Assertions.assertFalse(state.allows(disabled, RecipeFilterMode.PREFERRED));
		Assertions.assertFalse(state.allows(disabled, RecipeFilterMode.NOT_PREFERRED));
		Assertions.assertTrue(state.allows(disabled, RecipeFilterMode.DISABLED));
		Assertions.assertTrue(state.allows(disabled, RecipeFilterMode.ALL));
		Assertions.assertTrue(state.allows(enabled, RecipeFilterMode.DEFAULT));
		Assertions.assertFalse(state.allows(enabled, RecipeFilterMode.DISABLED));
		Assertions.assertTrue(state.isPreferred(enabled, manual, java.util.Set.of()));
		Assertions.assertTrue(state.isPreferred(disabled, null, java.util.Set.of()), "disabling must not erase category preference");
		try {
			var file = directory.resolve("categories.json");
			var favorites = new mezz.jei.gui.favorites.FavoriteRecipeStore();
			mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.load(file, favorites, () -> {});
			mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.toggle(disabled, true);
			mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.toggle(disabled, false);
			mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.clear();
			mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.load(file, favorites, () -> {});
			Assertions.assertEquals(java.util.Set.of(disabled), mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.get().disabled());
			Assertions.assertEquals(java.util.Set.of(disabled), mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.get().preferred());
		} finally {
			mezz.jei.gui.recipes.filtering.RecipeCategoryPreferences.clear();
		}
	}

	@Test
	public void submitsOnlyTheLatestEditAfterTheQuietPeriod() {
		var settings = new RecipeFilterSettings();
		Assertions.assertFalse(settings.editQuery("i:t", 100, true));
		Assertions.assertFalse(settings.editQuery("i:tie", 250, true));
		Assertions.assertFalse(settings.commitIfDue(429, true));
		settings.editQuery("i:tie", 429, true);
		Assertions.assertTrue(settings.commitIfDue(430, true));
		Assertions.assertEquals("i:tie", settings.getAppliedQuery());
		Assertions.assertFalse(settings.commitIfDue(700, true));
		settings.editQuery("i:tie ", 710, true);
		Assertions.assertFalse(settings.commitIfDue(900, true));
		Assertions.assertTrue(settings.editQuery("", 910, true));
		Assertions.assertFalse(settings.clearQuery());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"i:", "O:", "c:", "r:", "-", "|", "-i:", "铁 | ", "foo -", "foo i:", "o:#", "i:@", "i:\"\"", "i:\"   \"", "i:#\"   \"", "\"oak wood", "foo \\"})
	public void holdsIncompleteQueriesUntilExplicitSubmit(String partial) {
		var settings = new RecipeFilterSettings();
		settings.restore(RecipeFilterMode.DEFAULT, "铁");
		settings.editQuery(partial, 0, true);
		Assertions.assertFalse(settings.commitIfDue(200, true));
		Assertions.assertFalse(settings.commitPendingQuery(true));
		Assertions.assertEquals("铁", settings.getAppliedQuery());
		Assertions.assertTrue(settings.commitQuery());
		Assertions.assertEquals(partial, settings.getAppliedQuery());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"i:铁", "铁 | 铜", "-o:#ingots", "i:\"iron ingot\"", "\"|\"", "\"i:\"", "r:id-with-dash-", "a\\|", "foo\\\\"})
	public void submitsCompleteTerms(String query) {
		var settings = new RecipeFilterSettings();
		settings.editQuery(query, 0, true);
		Assertions.assertTrue(settings.commitIfDue(180, true));
	}

	@Test
	public void explicitSubmitBlurAndResetDisarmTheTimer() {
		var settings = new RecipeFilterSettings();
		settings.editQuery("first", 0, true);
		Assertions.assertTrue(settings.commitQuery());
		Assertions.assertFalse(settings.commitIfDue(180, true));
		settings.editQuery("second", 200, true);
		Assertions.assertTrue(settings.commitPendingQuery(true));
		Assertions.assertFalse(settings.commitIfDue(500, true));
		settings.editQuery("third", 510, true);
		Assertions.assertFalse(settings.commitIfDue(689, true));
		settings.cancelQuery();
		Assertions.assertEquals("second", settings.getDraftQuery());
		Assertions.assertEquals("second", settings.getAppliedQuery());
		Assertions.assertFalse(settings.commitIfDue(800, true));
		settings.editQuery("closing", 810, true);
		settings.cancelPendingSearch();
		Assertions.assertFalse(settings.commitIfDue(1000, true));
	}

	@Test
	public void escapeAfterDebounceKeepsTheAppliedQuery() {
		var settings = new RecipeFilterSettings();
		settings.editQuery("iron", 0, true);
		Assertions.assertTrue(settings.commitIfDue(180, true));
		settings.cancelQuery();
		Assertions.assertEquals("iron", settings.getDraftQuery());
		Assertions.assertEquals("iron", settings.getAppliedQuery());
		Assertions.assertFalse(settings.commitIfDue(400, true));
	}

	@Test
	public void lowMemoryModeWaitsForSubmitAndEscapeRestoresTheAppliedText() {
		var settings = new RecipeFilterSettings();
		settings.editQuery("manual", 0, false);
		Assertions.assertFalse(settings.commitIfDue(500, false));
		Assertions.assertTrue(settings.commitPendingQuery(false));
		settings.editQuery("", 510, false);
		Assertions.assertEquals("manual", settings.getAppliedQuery());
		settings.cancelQuery();
		Assertions.assertEquals("manual", settings.getDraftQuery());
		settings.editQuery("pending", 520, true);
		Assertions.assertFalse(settings.commitIfDue(720, false));
		Assertions.assertFalse(settings.commitIfDue(721, true));
		Assertions.assertTrue(settings.clearQuery());
		Assertions.assertEquals("", settings.getAppliedQuery());
	}

	@Test
	public void restoresSnapshot() {
		RecipeFilterSettings settings = new RecipeFilterSettings();
		settings.editQuery("discarded", 0, true);
		settings.setMode(RecipeFilterMode.PREFERRED);

		settings.restore(RecipeFilterMode.NOT_PREFERRED, "i:#c:ingots");

		Assertions.assertFalse(settings.commitIfDue(300, true));
		Assertions.assertEquals(RecipeFilterMode.NOT_PREFERRED, settings.getMode());
		Assertions.assertEquals("i:#c:ingots", settings.getDraftQuery());
		Assertions.assertEquals("i:#c:ingots", settings.getAppliedQuery());
	}
}
