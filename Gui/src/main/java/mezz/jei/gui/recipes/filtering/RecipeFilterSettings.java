package mezz.jei.gui.recipes.filtering;

import mezz.jei.gui.search.SearchTokenizer;

public final class RecipeFilterSettings {
	private static final long DEBOUNCE_MS = 180;
	private long searchDueAt = Long.MAX_VALUE;
	private RecipeFilterMode mode = RecipeFilterMode.DEFAULT;
	private RecipeSearchScope scope = RecipeSearchScope.NONE;

	public RecipeSearchScope getScope() { return scope; }
	public void setScope(RecipeSearchScope scope) { this.scope = scope; }
	public void setMode(RecipeFilterMode mode) { this.mode = mode; }
	private String draftQuery = "";
	private String appliedQuery = "";

	public RecipeFilterMode getMode() {
		return mode;
	}

	public String getDraftQuery() {
		return draftQuery;
	}

	public boolean editQuery(String text, long now, boolean live) {
		if (draftQuery.equals(text))
			return false;
		draftQuery = text;
		cancelPendingSearch();
		if (!live || draftQuery.equals(appliedQuery))
			return false;
		if (draftQuery.isBlank())
			return commitQuery();
		searchDueAt = now + DEBOUNCE_MS;
		return false;
	}

	public boolean commitIfDue(long now, boolean live) {
		if (!live) {
			cancelPendingSearch();
			return false;
		}
		return now >= searchDueAt && commitPendingQuery(true);
	}

	public boolean commitPendingQuery(boolean live) {
		cancelPendingSearch();
		return (!live || draftQuery.isBlank() || SearchTokenizer.hasCompleteRecipeTermAtEnd(draftQuery)) && commitQuery();
	}

	public void cancelPendingSearch() {
		searchDueAt = Long.MAX_VALUE;
	}

	public String getAppliedQuery() {
		return appliedQuery;
	}

	public boolean commitQuery() {
		cancelPendingSearch();
		boolean changed = !appliedQuery.strip().equals(draftQuery.strip());
		appliedQuery = draftQuery;
		return changed;
	}

	public void cancelQuery() {
		cancelPendingSearch();
		draftQuery = appliedQuery;
	}

	public boolean clearQuery() {
		cancelPendingSearch();
		boolean changed = !appliedQuery.isBlank();
		draftQuery = "";
		appliedQuery = "";
		return changed;
	}

	public void restore(RecipeFilterMode mode, String query) {
		this.mode = mode;
		cancelPendingSearch();
		this.draftQuery = query;
		this.appliedQuery = query;
	}
}
