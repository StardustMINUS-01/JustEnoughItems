package mezz.jei.gui.bookmarks;

import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IBookmarkManager;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.common.config.DebugConfig;
import mezz.jei.common.config.IClientConfig;
import mezz.jei.gui.config.IBookmarkConfig;
import mezz.jei.gui.bookmarks.RecipeBookmarkEntryFactory.RecipeBookmarkEntry;
import mezz.jei.gui.bookmarks.hotkeys.BookmarkHotkeyAction;
import mezz.jei.gui.input.InputModifiers;
import mezz.jei.gui.bookmarks.chain.RecipeChainDetails;
import mezz.jei.gui.bookmarks.chain.RecipeChainInput;
import mezz.jei.gui.bookmarks.chain.RecipeChainTooltipModel;
import mezz.jei.gui.bookmarks.chain.RecipeChainItem;
import mezz.jei.gui.input.FocusedRecipe;
import mezz.jei.gui.recipes.FocusedRecipeLayoutResolver;
import mezz.jei.common.input.UserInput;
import mezz.jei.gui.overlay.ingredients.IIngredientGridSource;
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay;
import mezz.jei.gui.overlay.elements.IElement;
import mezz.jei.gui.overlay.elements.LayoutPlaceholderElement;
import mezz.jei.gui.config.BookmarkConfigEntry;
import mezz.jei.gui.config.BookmarkJsonSerializer;
import mezz.jei.gui.overlay.elements.ProjectedBookmarkElement;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import mezz.jei.gui.config.BookmarkConfigEntry;
import mezz.jei.gui.favorites.FavoriteRecipeInputs;
import mezz.jei.gui.favorites.FavoriteRecipeStore;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

public class BookmarkList implements IIngredientGridSource, IBookmarkManager {
	private static final Logger LOGGER = LogManager.getLogger();
	private final Map<Integer, ChapterState> chapters = new java.util.TreeMap<>();
	private int activeChapterId = 1;
	private int lastNormalChapterId = 1;
	private int favoritesChapterId = Integer.MAX_VALUE;
	private boolean favoritesMigrated;
	private final FavoriteRecipeStore favoriteRecipes = new FavoriteRecipeStore();
	private final Map<IBookmark, FavoriteRecipeStore.Entry> activeFavorites = new HashMap<>();

	public FavoriteRecipeStore getFavoriteRecipes() {
		return favoriteRecipes;
	}

	public boolean isFavoritesChapter() {
		return activeChapterId == favoritesChapterId;
	}

	public boolean hasMigratedFavorites() {
		return favoritesMigrated;
	}

	private record ChapterState(String title, int page, List<BookmarkConfigEntry> entries) {}

	public List<BookmarkChapter> getChapters() {
		ensureChapter();
		var result = new ArrayList<BookmarkChapter>(chapters.size());
		result.add(describeChapter(favoritesChapterId, chapters.get(favoritesChapterId)));
		chapters.forEach((id, state) -> {
			if (id != favoritesChapterId) {
				result.add(describeChapter(id, state));
			}
		});
		return List.copyOf(result);
	}

	public BookmarkChapter getActiveChapter() {
		ensureChapter();
		return describeChapter(activeChapterId, chapters.get(activeChapterId));
	}

	private BookmarkChapter describeChapter(int id, ChapterState state) {
		boolean favorites = id == favoritesChapterId;
		return new BookmarkChapter(id, state.title(), state.page(), id == activeChapterId, favorites, favorites && favoritesMigrated);
	}

	public boolean hasBookmarkContent() {
		return !isEmpty() || chapters.size() > 2 || isFavoritesChapter() || !favoriteRecipes.isEmpty();
	}

	private void ensureChapter() {
		chapters.computeIfAbsent(favoritesChapterId, idValue -> new ChapterState("", 0, List.of()));
		chapters.computeIfAbsent(activeChapterId, id -> new ChapterState(Integer.toString(id), 0, List.of()));
	}

	public int getActiveChapterId() {
		return activeChapterId;
	}

	public int getChapterPage() {
		ensureChapter();
		return chapters.get(activeChapterId).page();
	}

	public void rememberChapterPage(int page) {
		ensureChapter();
		ChapterState state = chapters.get(activeChapterId);
		if (state.page() != page) {
			chapters.put(activeChapterId, new ChapterState(state.title(), page, state.entries()));
			saveBookmarks();
		}
	}

	public void renameChapter(int id, String title) {
		ChapterState chapter = chapters.get(id);
		if (chapter != null) {
			chapters.put(id, new ChapterState(title.strip(), chapter.page(), chapter.entries()));
			saveBookmarks();
		}
	}

	public int createChapter() {
		ensureChapter();
		int id = 1;
		while (chapters.containsKey(id))
			id++;
		chapters.put(id, new ChapterState(Integer.toString(id), 0, List.of()));
		saveBookmarks();
		return id;
	}

	public boolean canDeleteChapter(int id) {
		ensureChapter();
		return id != favoritesChapterId && chapters.size() > 2 && chapters.containsKey(id);
	}

	public boolean deleteChapter(int id) {
		if (!canDeleteChapter(id))
			return false;
		chapters.remove(id);
		if (lastNormalChapterId == id) {
			lastNormalChapterId = firstNormalChapter();
		}
		if (activeChapterId == id) {
			activeChapterId = lastNormalChapterId;
			restoreChapter(chapters.get(activeChapterId));
		}
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public void selectChapter(int id) {
		ensureChapter();
		if (id == activeChapterId || !chapters.containsKey(id))
			return;
		storeActiveChapter();
		activeChapterId = id;
		if (!isFavoritesChapter()) {
			lastNormalChapterId = id;
		}
		restoreChapter(chapters.get(id));
		notifyListenersOfChange();
		saveBookmarks();
	}

	private void storeActiveChapter() {
		ensureChapter();
		ChapterState state = chapters.get(activeChapterId);
		List<BookmarkConfigEntry> entries = new ArrayList<>();
		for (var entry : mezz.jei.gui.config.BookmarkJsonSerializer.createEntries(this)) {
			entries.add(isFavoritesChapter() && entry.bookmark() != null ? entry.withFavorite(activeFavorites.get(entry.bookmark())) : entry);
		}
		chapters.put(activeChapterId, new ChapterState(state.title(), state.page(), List.copyOf(entries)));
	}

	private void restoreChapter(ChapterState chapter) {
		activeFavorites.clear();
		bookmarksList.clear();
		bookmarksSet.clear();
		bookmarkGroups.clear();
		for (var entry : chapter.entries()) {
			if (entry.group() != null) {
				addGroupFromConfig(entry.group());
			} else if (entry.bookmark() != null && entry.metadata() != null) {
				addToListWithoutNotifying(entry.bookmark(), false);
				moveBookmarkMetadataFromConfig(entry.bookmark(), entry.metadata());
				if (isFavoritesChapter() && entry.favorite() != null) {
					activeFavorites.put(entry.bookmark(), entry.favorite());
				}
			}
		}
	}

	public List<BookmarkConfigEntry> createChapterEntries() {
		storeActiveChapter();
		List<BookmarkConfigEntry> entries = new ArrayList<>();
		for (var entry : chapters.entrySet()) {
			ChapterState state = entry.getValue();
			entries.add(BookmarkConfigEntry.chapter(describeChapter(entry.getKey(), state)));
			entries.addAll(state.entries());
		}
		return List.copyOf(entries);
	}

	public void loadChapters(List<BookmarkConfigEntry> entries) {
		chapters.clear();
		favoritesChapterId = -1;
		favoritesMigrated = false;
		int id = 1;
		int selected = 1;
		String title = Integer.toString(id);
		int page = 0;
		List<BookmarkConfigEntry> content = new ArrayList<>();
		for (var entry : entries) {
			if (entry.chapter() != null) {
				if (!content.isEmpty() || chapters.containsKey(id))
					chapters.put(id, new ChapterState(title, page, List.copyOf(content)));
				content.clear();
				BookmarkChapter chapter = entry.chapter();
				id = chapter.id();
				if (chapter.favorites() && favoritesChapterId == -1) {
					favoritesChapterId = id;
					favoritesMigrated = chapter.favoritesMigrated();
				}
				title = chapter.title();
				page = chapter.page();
				chapters.put(id, new ChapterState(title, page, List.of()));
				if (chapter.active())
					selected = id;
			} else {
				if (id != favoritesChapterId || entry.group() != null || entry.bookmark() instanceof RecipeBookmark<?, ?>) {
					content.add(entry);
				}
			}
		}
		chapters.put(id, new ChapterState(title, page, List.copyOf(content)));
		if (favoritesChapterId == -1) {
			favoritesChapterId = Integer.MAX_VALUE;
			while (chapters.containsKey(favoritesChapterId)) {
				favoritesChapterId--;
			}
		}
		chapters.computeIfAbsent(favoritesChapterId, idValue -> new ChapterState("", 0, List.of()));
		if (chapters.size() == 1) {
			int normal = favoritesChapterId == 1 ? 2 : 1;
			chapters.put(normal, new ChapterState(Integer.toString(normal), 0, List.of()));
		}
		refreshFavoriteIndex(chapters.get(favoritesChapterId));
		lastNormalChapterId = firstNormalChapter();
		activeChapterId = chapters.containsKey(selected) ? selected : chapters.keySet().iterator().next();
		if (!isFavoritesChapter()) {
			lastNormalChapterId = activeChapterId;
		}
		restoreChapter(chapters.get(activeChapterId));
		notifyListenersOfChange();
	}

	public Optional<FavoriteRecipeStore.Entry> getFavoriteBinding(IBookmark bookmark) {
		if (!isFavoritesChapter() || !bookmarksSet.contains(bookmark)) {
			return Optional.empty();
		}
		var info = bookmarkGroups.getItemMetadata(bookmark);
		return activeFavorites.entrySet().stream().filter(entry -> bookmarkGroups.getGroupId(entry.getKey()) == info.groupId() &&
			entry.getValue().recipe().recipeUid().equals(info.recipeUid()) && entry.getValue().recipe().recipeTypeUid().equals(info.recipeTypeUid()))
			.map(Map.Entry::getValue).findFirst();
	}

	private int firstNormalChapter() {
		return chapters.keySet().stream().filter(id -> id != favoritesChapterId).findFirst().orElseThrow();
	}

	private void refreshFavoriteIndex(ChapterState state) {
		favoriteRecipes.setFavorites(state.entries().stream().map(BookmarkConfigEntry::favorite).filter(Objects::nonNull).toList());
	}

	private BookmarkIngredientKey keyOf(RecipeBookmark<?, ?> recipe) {
		return BookmarkItemMetadataFactory.createPermutationKey(recipe.getRecipeOutput(), ingredientManager);
	}

	private boolean addFavoriteProjection(RecipeLayoutProjection projection) {
		return addFavoriteProjection(projection, -1);
	}

	private boolean addFavoriteProjection(RecipeLayoutProjection projection, int groupId) {
		var target = projection.selectedOutputKey().or(() -> projection.layout().getRecipeSlotsView()
			.getSlotViews(RecipeIngredientRole.OUTPUT).stream().flatMap(slot -> slot.getAllIngredients())
			.map(value -> BookmarkItemMetadataFactory.createPermutationKey(value, ingredientManager)).findFirst());
		var inputs = FavoriteRecipeInputs.capture(projection.layout(), projection.selectedInputKeys(), ingredientManager);
		return target.isPresent() && upsertFavorite(projection.layout(), target.get(), inputs, groupId);
	}

	private ChapterState favoriteChapter() {
		ensureChapter();
		if (isFavoritesChapter()) {
			storeActiveChapter();
		}
		return chapters.get(favoritesChapterId);
	}

	private static int nextGroupId(List<BookmarkConfigEntry> entries) {
		Set<Integer> ids = new HashSet<>();
		for (var entry : entries) {
			if (entry.group() != null) {
				ids.add(entry.group().id());
			}
		}
		int id = 1;
		while (ids.contains(id)) {
			id++;
		}
		return id;
	}

	public boolean upsertFavorite(IRecipeLayoutDrawable<?> layout, BookmarkIngredientKey target, Map<Integer, FavoriteRecipeStore.FavoriteSlotInput> inputs) {
		return upsertFavorite(layout, target, inputs, -1);
	}

	private boolean upsertFavorite(IRecipeLayoutDrawable<?> layout, BookmarkIngredientKey target, Map<Integer, FavoriteRecipeStore.FavoriteSlotInput> inputs, int requestedGroup) {
		var state = favoriteChapter();
		var entries = new ArrayList<>(state.entries());
		int existing = removeFavoriteRows(entries, target);
		int destination = requestedGroup >= 0 ? requestedGroup : existing;
		boolean newGroup = destination < 0 || hasFavoriteRecipe(entries, destination, layout);
		if (!appendFavorite(entries, layout, target, inputs, newGroup ? nextGroupId(entries) : destination, newGroup)) {
			return false;
		}
		replaceFavoriteEntries(state, entries, true);
		return true;
	}

	public boolean importFavorites(List<FavoriteRecipeStore.Entry> legacy,
		Function<FocusedRecipe, Optional<IRecipeLayoutDrawable<?>>> resolve, BooleanSupplier save) {
		var state = favoriteChapter();
		var entries = new ArrayList<>(state.entries());
		Set<Integer> used = new HashSet<>();
		entries.stream().map(BookmarkConfigEntry::group).filter(Objects::nonNull).forEach(group -> used.add(group.id()));
		Set<BookmarkIngredientKey> targets = new HashSet<>();
		int groupId = 1;
		for (var binding : legacy) {
			if (!targets.add(binding.target())) {
				return false;
			}
			if (favoriteRecipes.containsManual(binding.target())) {
				continue;
			}
			while (used.contains(groupId)) {
				groupId++;
			}
			var layout = resolve.apply(binding.recipe());
			if (layout.isEmpty() || !appendFavorite(entries, layout.get(), binding.target(), binding.inputs(), groupId++, true)) {
				return false;
			}
		}
		boolean saved = false;
		try {
			favoritesMigrated = true;
			replaceFavoriteEntries(state, entries, false);
			saved = save.getAsBoolean();
			return saved;
		} finally {
			if (!saved) {
				favoritesMigrated = false;
				replaceFavoriteEntries(state, state.entries(), false);
			}
		}
	}

	private static <T> boolean hasFavoriteRecipe(List<BookmarkConfigEntry> entries, int groupId, IRecipeLayoutDrawable<T> layout) {
		var category = layout.getRecipeCategory();
		var recipe = new FocusedRecipe(category.getRecipeType().getUid(), category.getRegistryName(layout.getRecipe()));
		return entries.stream().anyMatch(row -> row.favorite() != null && row.metadata().groupId() == groupId && row.favorite().recipe().equals(recipe));
	}

	private boolean appendFavorite(List<BookmarkConfigEntry> entries, IRecipeLayoutDrawable<?> layout, BookmarkIngredientKey target,
		Map<Integer, FavoriteRecipeStore.FavoriteSlotInput> inputs, int id, boolean newGroup) {
		Map<Integer, BookmarkIngredientKey> selected = new LinkedHashMap<>();
		inputs.forEach((slot, input) -> selected.put(slot, input.selected()));
		var projection = new RecipeLayoutProjection(layout, Optional.of(target), selected);
		var rows = recipeBookmarkEntryFactory.createRecipeBookmarkEntries(projection, false, id == BookmarkGroupManager.DEFAULT_GROUP_ID ? null : id);
		var result = rows.stream().filter(row -> row.bookmark() instanceof RecipeBookmark<?, ?> recipe && recipe.getDisplayRole() == RecipeIngredientRole.OUTPUT && target.equals(keyOf(recipe))).findFirst();
		if (result.isEmpty()) {
			return false;
		}
		var metadata = result.get().metadata();
		var binding = new FavoriteRecipeStore.Entry(target, new FocusedRecipe(metadata.recipeTypeUid(), metadata.recipeUid()), inputs);
		if (newGroup) {
			entries.add(BookmarkConfigEntry.group(new BookmarkGroup(id, recipeBookmarkEntryFactory.getRecipeBookmarkGroupTitle(projection))));
		}
		var candidates = getFavoriteInputCandidates(inputs);
		for (var row : rows) {
			if (row.bookmark() instanceof RecipeBookmark<?, ?> recipe) {
				entries.add(createFavoriteRow(recipe, row.metadata().withGroupId(id), candidates, row == result.get() ? binding : null));
			}
		}
		return true;
	}

	private static Map<BookmarkIngredientKey, Set<BookmarkIngredientKey>> getFavoriteInputCandidates(Map<Integer, FavoriteRecipeStore.FavoriteSlotInput> inputs) {
		Map<BookmarkIngredientKey, Set<BookmarkIngredientKey>> candidates = new LinkedHashMap<>();
		for (var input : inputs.values()) {
			candidates.computeIfAbsent(input.selected(), ignored -> new LinkedHashSet<>()).addAll(input.permutations());
		}
		return candidates;
	}

	private BookmarkConfigEntry createFavoriteRow(RecipeBookmark<?, ?> bookmark, BookmarkItemMetadata metadata,
		Map<BookmarkIngredientKey, Set<BookmarkIngredientKey>> candidates, @Nullable FavoriteRecipeStore.Entry favorite) {
		if (metadata.type().recipeRole() == RecipeIngredientRole.INPUT) {
			var options = candidates.get(keyOf(bookmark));
			if (options != null) {
				metadata = metadata.withPermutations(options);
			}
		}
		return BookmarkConfigEntry.bookmark(bookmark, metadata).withFavorite(favorite);
	}

	public void removeFavorite(BookmarkIngredientKey target) {
		var state = favoriteChapter();
		var entries = new ArrayList<>(state.entries());
		int id = removeFavoriteRows(entries, target);
		if (id >= 0) {
			if (entries.stream().noneMatch(entry -> entry.metadata() != null && entry.metadata().groupId() == id)) {
				entries.removeIf(entry -> entry.group() != null && entry.group().id() == id && id != BookmarkGroupManager.DEFAULT_GROUP_ID);
			}
			replaceFavoriteEntries(state, entries, true);
		}
	}

	private static int removeFavoriteRows(List<BookmarkConfigEntry> entries, BookmarkIngredientKey target) {
		for (var entry : entries) {
			if (entry.favorite() != null && entry.favorite().target().equals(target)) {
				var info = entry.metadata();
				entries.removeIf(row -> row.metadata() != null && row.metadata().groupId() == info.groupId() &&
					Objects.equals(row.metadata().recipeUid(), info.recipeUid()) && Objects.equals(row.metadata().recipeTypeUid(), info.recipeTypeUid()));
				return info.groupId();
			}
		}
		return -1;
	}

	private void replaceFavoriteEntries(ChapterState state, List<BookmarkConfigEntry> entries, boolean save) {
		var updated = new ChapterState(state.title(), state.page(), List.copyOf(entries));
		chapters.put(favoritesChapterId, updated);
		if (isFavoritesChapter()) {
			restoreChapter(updated);
			notifyListenersOfChange();
		} else {
			refreshFavoriteIndex(updated);
		}
		if (save) {
			saveBookmarks();
		}
	}

	public Optional<Integer> importFavoriteGroup(BookmarkGroup group, List<BookmarkConfigEntry> source) {
		if (source.isEmpty() || source.stream().anyMatch(row -> !(row.bookmark() instanceof RecipeBookmark<?, ?>) || row.metadata() == null)) {
			return Optional.empty();
		}
		Map<FocusedRecipe, List<BookmarkConfigEntry>> recipes = new LinkedHashMap<>();
		for (var row : source) {
			var info = row.metadata();
			recipes.computeIfAbsent(new FocusedRecipe(info.recipeTypeUid(), info.recipeUid()), ignored -> new ArrayList<>()).add(row);
		}
		ensureChapter();
		if (isFavoritesChapter()) {
			storeActiveChapter();
		}
		var state = chapters.get(favoritesChapterId);
		var entries = new ArrayList<>(state.entries());
		int id = nextGroupId(entries);
		entries.add(BookmarkConfigEntry.group(new BookmarkGroup(id, group.title(), group.viewMode(), group.collapsed(), group.craftingMode(), group.collapsedRecipeIds())));
		for (var recipe : recipes.entrySet()) {
			var rows = recipe.getValue();
			var result = rows.stream().filter(row -> row.metadata().type() == BookmarkItemType.RESULT).findFirst();
			if (result.isEmpty()) {
				return Optional.empty();
			}
			var output = (RecipeBookmark<?, ?>) result.get().bookmark();
			var layout = createRecipeLayoutDrawable(output);
			if (layout.isEmpty()) {
				return Optional.empty();
			}
			var target = keyOf(output);
			var saved = new ArrayList<RecipeChainInput>();
			for (var row : rows) {
				var value = (RecipeBookmark<?, ?>) row.bookmark();
				saved.add(new RecipeChainInput(saved.size(), row.metadata(), keyOf(value), value.getRecipeOutput()));
			}
			var selection = new BookmarkRecipeSelection(layout.get(), saved, ingredientManager);
			var inputs = FavoriteRecipeInputs.capture(layout.get(), selection.selectedKeys(), ingredientManager);
			var favorite = new FavoriteRecipeStore.Entry(target, recipe.getKey(), inputs);
			int oldGroup = removeFavoriteRows(entries, target);
			if (oldGroup > 0 && oldGroup != id && entries.stream().noneMatch(row -> row.metadata() != null && row.metadata().groupId() == oldGroup)) {
				entries.removeIf(row -> row.group() != null && row.group().id() == oldGroup);
			}
			var candidates = getFavoriteInputCandidates(inputs);
			for (var row : rows) {
				var bookmark = ((RecipeBookmark<?, ?>) row.bookmark()).withEqualityScope(id);
				entries.add(createFavoriteRow(bookmark, row.metadata().withGroupId(id), candidates, row == result.get() ? favorite : null));
			}
		}
		replaceFavoriteEntries(state, entries, isFavoritesChapter());
		return Optional.of(id);
	}

	public int moveGroupToChapter(int groupId, int chapterId) {
		if (chapterId == activeChapterId || !chapters.containsKey(chapterId) || groupId == BookmarkGroupManager.DEFAULT_GROUP_ID)
			return groupId;
		BookmarkGroup group = bookmarkGroups.getGroup(groupId).orElseThrow();
		List<BookmarkConfigEntry> entries = bookmarksList.stream()
			.filter(bookmark -> bookmarkGroups.getGroupId(bookmark) == groupId)
			.map(bookmark -> BookmarkConfigEntry.bookmark(bookmark, bookmarkGroups.getItemMetadata(bookmark))).toList();
		if (chapterId == favoritesChapterId) {
			var imported = importFavoriteGroup(group, entries);
			if (imported.isEmpty()) {
				return groupId;
			}
			for (var entry : entries) {
				removeBookmarkWithoutNotifying(entry.bookmark());
			}
			bookmarkGroups.removeGroup(groupId);
			selectChapter(chapterId);
			return imported.get();
		}
		for (var entry : entries)
			removeBookmarkWithoutNotifying(entry.bookmark());
		bookmarkGroups.removeGroup(groupId);
		if (isFavoritesChapter()) {
			notifyListenersOfChange();
		}
		selectChapter(chapterId);
		int targetGroup = bookmarkGroups.createGroup(group.title());
		addGroupFromConfig(new BookmarkGroup(targetGroup, group.title(), group.viewMode(), group.collapsed(), group.craftingMode(), group.collapsedRecipeIds()));
		for (var entry : entries) {
			IBookmark bookmark = BookmarkJsonSerializer.withGroupId(entry.bookmark(), targetGroup);
			addToListWithoutNotifying(bookmark, false);
			moveBookmarkMetadataFromConfig(bookmark, entry.metadata().withGroupId(targetGroup));
		}
		notifyListenersOfChange();
		saveBookmarks();
		return targetGroup;
	}

	private final List<IBookmark> bookmarksList = new LinkedList<>();
	private final Set<IBookmark> bookmarksSet = new HashSet<>();
	private final BookmarkGroupManager<IBookmark> bookmarkGroups = new BookmarkGroupManager<>();

	private final IRecipeManager recipeManager;
	private final IFocusFactory focusFactory;
	private final IIngredientManager ingredientManager;
	private final RecipeBookmarkEntryFactory recipeBookmarkEntryFactory;
	private final RegistryAccess registryAccess;
	private final IBookmarkConfig bookmarkConfig;
	private final IClientConfig clientConfig;
	private final IGuiHelper guiHelper;
	private final FocusedRecipeLayoutResolver focusedRecipeLayoutResolver;
	private final Function<BookmarkIngredientKey, Optional<FocusedRecipe>> preferredRecipeLookup;
	private java.lang.ref.WeakReference<BookmarkCandidateSource> candidateSource = new java.lang.ref.WeakReference<>(null);
	private final List<SourceListChangedListener> listeners = new ArrayList<>();
	private long changeVersion;
	private final BookmarkCandidateTooltipState candidateTooltipState = new BookmarkCandidateTooltipState();
	private long cachedDisplaySlotsVersion = -1;
	private int cachedDisplaySlotsColumns = -1;
	private List<Integer> cachedDisplaySlotsPerRow = List.of();
	private List<BookmarkDisplaySlot<IBookmark>> cachedDisplaySlots = List.of();
	private int latestDisplaySlotsColumns = 0;

	public BookmarkList(
		IRecipeManager recipeManager,
		IFocusFactory focusFactory,
		IIngredientManager ingredientManager,
		RegistryAccess registryAccess,
		IBookmarkConfig bookmarkConfig,
		IClientConfig clientConfig,
		IGuiHelper guiHelper
	) {
		this(
			recipeManager,
			focusFactory,
			ingredientManager,
			registryAccess,
			bookmarkConfig,
			clientConfig,
			guiHelper,
			null
		);
	}

	public BookmarkList(
		IRecipeManager recipeManager,
		IFocusFactory focusFactory,
		IIngredientManager ingredientManager,
		RegistryAccess registryAccess,
		IBookmarkConfig bookmarkConfig,
		IClientConfig clientConfig,
		IGuiHelper guiHelper,
		Function<BookmarkIngredientKey, Optional<FocusedRecipe>> preferredRecipeLookup
	) {
		this.recipeManager = recipeManager;
		this.focusFactory = focusFactory;
		this.ingredientManager = ingredientManager;
		this.recipeBookmarkEntryFactory = new RecipeBookmarkEntryFactory(ingredientManager);
		this.registryAccess = registryAccess;
		this.bookmarkConfig = bookmarkConfig;
		this.clientConfig = clientConfig;
		this.guiHelper = guiHelper;
		this.focusedRecipeLayoutResolver = new FocusedRecipeLayoutResolver(recipeManager);
		this.preferredRecipeLookup = preferredRecipeLookup == null ? favoriteRecipes::getFavorite : preferredRecipeLookup;
	}

	public boolean add(IBookmark value) {
		if (isFavoritesChapter()) {
			return value instanceof RecipeBookmark<?, ?> recipe && recipe.getDisplayRole() == RecipeIngredientRole.OUTPUT && createRecipeLayoutDrawable(recipe)
				.map(layout -> addFavoriteProjection(new RecipeLayoutProjection(layout, Optional.of(keyOf(recipe)), Map.of()))).orElse(false);
		}
		if (!addToListWithoutNotifying(value, clientConfig.isAddingBookmarksToFrontEnabled())) {
			return false;
		}
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public void moveBookmark(IBookmark previousBookmark, IBookmark newBookmark, int offset) {
		int i = identityIndexOf(previousBookmark);
		int j = identityIndexOf(newBookmark);
		if (i < 0 || j < 0) {
			return;
		}
		moveBookmarkToGroup(newBookmark, Math.floorMod(i + offset, bookmarksList.size()), bookmarkGroups.getGroupId(previousBookmark));
	}

	public void moveBookmark(IBookmark bookmark, int index) {
		Objects.checkIndex(index, bookmarksList.size());
		moveBookmarkToGroup(bookmark, index, bookmarkGroups.getGroupId(bookmarksList.get(index)));
	}

	private void moveBookmarkToGroup(IBookmark bookmark, int index, int targetGroupId) {
		int oldIndex = identityIndexOf(bookmark);
		if (oldIndex < 0 || (oldIndex == index && bookmarkGroups.getGroupId(bookmark) == targetGroupId) ||
			!canGroupFavoriteRows(List.of(bookmark), targetGroupId)
		) {
			return;
		}
		Set<Integer> sourceGroupIds = collectSourceGroupIds(List.of(bookmark));
		bookmarksList.remove(oldIndex);
		bookmarksList.add(index, bookmark);
		bookmarkGroups.moveItemToGroup(bookmark, targetGroupId);
		deduplicateGroup(targetGroupId);
		keepRecipeBlocksContiguous(targetGroupId);
		ensureRecipeBookmarkScope(bookmark);
		sourceGroupIds.remove(targetGroupId);
		cleanupAfterGroupChange(sourceGroupIds);
		notifyListenersOfChange();
		saveBookmarks();
	}

	void moveBookmarks(List<IBookmark> bookmarks, IBookmark targetBookmark, int targetGroupId, int offset) {
		List<IBookmark> movingBookmarks = bookmarks.stream()
			.filter(bookmark -> identityIndexOf(bookmark) >= 0)
			.distinct()
			.toList();
		if (movingBookmarks.isEmpty() || !canGroupFavoriteRows(movingBookmarks, targetGroupId) ||
			movingBookmarks.contains(targetBookmark) ||
			identityIndexOf(targetBookmark) < 0
		) {
			return;
		}

		Set<Integer> sourceGroupIds = collectSourceGroupIds(movingBookmarks);
		bookmarksList.removeAll(movingBookmarks);
		int targetIndex = bookmarksList.indexOf(targetBookmark);
		for (IBookmark bookmark : movingBookmarks) {
			bookmarkGroups.moveItemToGroup(bookmark, targetGroupId);
		}
		int insertionIndex = targetIndex < 0 ? bookmarksList.size() : Math.max(0, Math.min(bookmarksList.size(), targetIndex + offset));
		bookmarksList.addAll(insertionIndex, movingBookmarks);
		deduplicateGroup(targetGroupId);
		sourceGroupIds.remove(targetGroupId);
		if (!sourceGroupIds.isEmpty()) {
			cleanupAfterGroupChange(sourceGroupIds);
		}

		notifyListenersOfChange();
		saveBookmarks();
	}

	public void moveBookmarkToFront(IBookmark value) {
		moveBookmark(value, 0);
	}

	public boolean contains(IBookmark value) {
		// The list is the source of truth: the set is only a rebuildable index and
		// can miss entries whose hashCode drifted (RecipeBookmark.hashCode depends on
		// the mutable ItemStack NBT tag, which GT/TConstruct tools change at runtime).
		return identityIndexOf(value) >= 0 || this.bookmarksList.contains(value);
	}

	/**
	 * Rebuilds the set from the list so membership checks always agree with the
	 * visible bookmarks, regardless of hashCode drift in mutable ingredients.
	 */
	private void rebuildBookmarksSet() {
		bookmarksSet.clear();
		bookmarksSet.addAll(bookmarksList);
	}

	public boolean contains(ITypedIngredient<?> ingredient) {
		return contains(IngredientBookmark.create(ingredient, ingredientManager));
	}

	public <T> boolean onElementBookmarked(IElement<T> element, UserInput input, BookmarkOverlay bookmarkOverlay) {
		if (bookmarkOverlay.isBookmarkElementUnderMouse(element, input.getMouseX(), input.getMouseY())) {
			return element.getBookmark()
				.map(this::removeBookmarkFromOverlay)
				.orElse(false);
		}

		if (InputModifiers.hasShift(input)) {
			BookmarkHotkeyAction action = InputModifiers.hasControl(input) ? BookmarkHotkeyAction.ADD_RECIPE_BOOKMARK_WITH_COUNT : BookmarkHotkeyAction.ADD_RECIPE_BOOKMARK;
			return onElementBookmarked(element, action);
		}

		BookmarkHotkeyAction action = InputModifiers.hasControl(input) ? BookmarkHotkeyAction.ADD_BOOKMARK_WITH_COUNT : BookmarkHotkeyAction.ADD_BOOKMARK;
		return onElementBookmarked(element, action);
	}

	private boolean removeBookmarkFromOverlay(IBookmark bookmark) {
		var binding = getFavoriteBinding(bookmark);
		if (binding.isPresent()) {
			removeFavorite(binding.get().target());
			return true;
		}
		BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
		if (metadata.recipeUid() != null && metadata.type().isRecipeAssociated()) {
			return removeRecipeBookmark(bookmark, false);
		}
		return remove(bookmark);
	}

	public <T> boolean onElementBookmarked(IElement<T> element, BookmarkHotkeyAction action) {
		return switch (action) {
			case ADD_BOOKMARK -> addIngredientBookmark(element, false);
			case ADD_BOOKMARK_WITH_COUNT -> addIngredientBookmark(element, true);
			case ADD_RECIPE_BOOKMARK -> addRecipeBookmarkForElement(element, false);
			case ADD_RECIPE_BOOKMARK_WITH_COUNT -> addRecipeBookmarkForElement(element, true);
			case REMOVE_ITEM_BOOKMARK -> element.getBookmark()
				.map(this::remove)
				.orElse(false);
			case REMOVE_RECIPE_BOOKMARK -> element.getBookmark()
				.map(bookmark -> removeRecipeBookmark(bookmark, false))
				.orElse(false);
			default -> false;
		};
	}

	private <T> boolean addIngredientBookmark(IElement<T> element, boolean preserveAmount) {
		ITypedIngredient<T> ingredient = element.getTypedIngredient();
		return addIngredientBookmark(ingredient, preserveAmount);
	}

	public <T> boolean addIngredientBookmark(ITypedIngredient<T> ingredient, boolean preserveAmount) {
		if (ingredientManager == null) {
			return false;
		}
		IBookmark bookmark = preserveAmount ? IngredientBookmark.createPreservingAmount(ingredient, ingredientManager) : IngredientBookmark.create(ingredient, ingredientManager);
		boolean added = add(bookmark);
		if (DebugConfig.isDebugModeEnabled()) {
			LOGGER.info("[Bug5] ADD-BOOKMARK item={} preserve={} added={}",
				bookmark.getElement().getTypedIngredient(), preserveAmount, added);
		}
		return added;
	}

	public <T> boolean addRecipeBookmarkForElement(IElement<T> element) {
		return addRecipeBookmarkForElement(element, false);
	}

	public <T> boolean addRecipeBookmarkForElement(IElement<T> element, boolean preserveAmount) {
		if (recipeManager == null || focusFactory == null || ingredientManager == null) {
			return false;
		}

		ITypedIngredient<T> ingredient = element.getTypedIngredient();
		IFocus<T> focus = focusFactory.createFocus(RecipeIngredientRole.OUTPUT, ingredient);
		List<IFocus<?>> focuses = List.of(focus);
		if (addPreferredRecipeBookmarks(ingredient, focuses, preserveAmount)) {
			return true;
		}
		List<IRecipeCategory<?>> recipeCategories = recipeManager.createRecipeCategoryLookup()
			.limitFocus(focuses)
			.get()
			.toList();

		for (IRecipeCategory<?> recipeCategory : recipeCategories) {
			if (addFirstRecipeBookmarks(recipeCategory, focuses, preserveAmount)) {
				return true;
			}
		}
		return false;
	}

	private boolean addFocusedRecipeBookmarks(IRecipeLayoutDrawable<?> layout, IFocus<?> focus, boolean preserveAmount) {
		if (isFavoritesChapter()) {
			var target = BookmarkItemMetadataFactory.createPermutationKey(focus.getTypedValue(), ingredientManager);
			return addFavoriteProjection(new RecipeLayoutProjection(layout, Optional.of(target), Map.of()));
		}
		return addRecipeBookmarks(layout, preserveAmount);
	}

	private <T> boolean addPreferredRecipeBookmarks(ITypedIngredient<T> ingredient, List<IFocus<?>> focuses, boolean preserveAmount) {
		BookmarkIngredientKey target = BookmarkItemMetadataFactory.createPermutationKey(ingredient, ingredientManager);
		return preferredRecipeLookup.apply(target)
			.flatMap(recipe -> createRecipeLayoutDrawable(recipe, focuses))
			.map(layout -> addFocusedRecipeBookmarks(layout, focuses.get(0), preserveAmount))
			.orElse(false);
	}

	private Optional<IRecipeLayoutDrawable<?>> createRecipeLayoutDrawable(FocusedRecipe focusedRecipe, List<IFocus<?>> focuses) {
		if (focusFactory == null) {
			return Optional.empty();
		}
		return focusedRecipeLayoutResolver.resolve(focusedRecipe, focusFactory.createFocusGroup(focuses));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private boolean addFirstRecipeBookmarks(IRecipeCategory recipeCategory, List<IFocus<?>> focuses, boolean preserveAmount) {
		RecipeType recipeType = recipeCategory.getRecipeType();
		Optional<?> recipe = recipeManager.createRecipeLookup(recipeType)
			.limitFocus(focuses)
			.get()
			.findFirst();
		if (recipe.isEmpty()) {
			return false;
		}

		IFocusGroup focusGroup = focusFactory.createFocusGroup(focuses);
		Optional<IRecipeLayoutDrawable> recipeLayout = recipeManager.createRecipeLayoutDrawable(recipeCategory, recipe.get(), focusGroup)
			.map(layout -> (IRecipeLayoutDrawable) layout);
		return recipeLayout
			.map(layout -> addFocusedRecipeBookmarks(layout, focuses.get(0), preserveAmount))
			.orElse(false);
	}

	public <T> boolean addIngredientBookmark(ITypedIngredient<T> ingredient) {
		return addIngredientBookmark(ingredient, false);
	}

	public void toggleBookmark(IBookmark bookmark) {
		if (isFavoritesChapter() && bookmark instanceof RecipeBookmark<?, ?> recipe && recipe.getDisplayRole() == RecipeIngredientRole.OUTPUT) {
			var target = keyOf(recipe);
			if (favoriteRecipes.getManualEntry(target).filter(entry -> entry.recipe().recipeUid().equals(recipe.getRecipeUid()) &&
				entry.recipe().recipeTypeUid().equals(recipe.getRecipeCategory().getRecipeType().getUid()))
				.isPresent()
			) {
				removeFavorite(target);
				return;
			}
		}
		if (remove(bookmark)) {
			return;
		}
		add(bookmark);
	}

	public boolean toggleRecipeBookmark(IRecipeLayoutDrawable<?> recipeLayout, boolean preserveAmount) {
		if (ingredientManager == null) {
			return false;
		}
		Optional<RecipeBookmarkEntry> entry = recipeBookmarkEntryFactory.createPrimaryRecipeBookmarkEntry(recipeLayout, preserveAmount);
		if (entry.isEmpty()) {
			return false;
		}

		if (isFavoritesChapter() && entry.get().bookmark() instanceof RecipeBookmark<?, ?> recipe) {
			var key = keyOf(recipe);
			if (favoriteRecipes.getManualEntry(key).filter(favorite -> favorite.recipe().recipeUid().equals(recipe.getRecipeUid()) &&
				favorite.recipe().recipeTypeUid().equals(recipe.getRecipeCategory().getRecipeType().getUid()))
				.isPresent()
			) {
				removeFavorite(key);
				return true;
			}
			return addRecipeBookmarks(recipeLayout, preserveAmount);
		}
		Optional<IBookmark> existingRecipeBookmark = findRecipeBookmark(entry.get().metadata());
		if (existingRecipeBookmark.isPresent()) {
			return removeRecipeBookmark(existingRecipeBookmark.get(), true);
		}

		return addRecipeBookmarks(recipeLayout, preserveAmount);
	}

	@Override
	public boolean add(ITypedIngredient<?> ingredient) {
		return addIngredientBookmark(ingredient);
	}

	public boolean remove(ITypedIngredient<?> ingredient) {
		return remove(IngredientBookmark.create(ingredient, ingredientManager));
	}

	@Override
	public boolean containsElement(IElement<?> element) {
		return bookmarksList.stream().anyMatch(bookmark -> bookmark.getElement() == element);
	}

	public boolean remove(IBookmark ingredient) {
		var binding = getFavoriteBinding(ingredient);
		if (binding.isPresent()) {
			removeFavorite(binding.get().target());
			return true;
		}
		// Remove by identity (the instance under the mouse) and never trust
		// set.remove alone: it can silently fail when the bookmark's hashCode
		// drifted (mutable ItemStack NBT), leaving an orphan in the list.
		if (identityIndexOf(ingredient) < 0 && !bookmarksList.contains(ingredient)) {
			return false;
		}
		removeBookmarkWithoutNotifying(ingredient);
		removeEmptyGroupsWithoutNotifying();
		rebuildBookmarksSet();

		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public boolean removeRecipeBookmark(IBookmark bookmark) {
		return removeRecipeBookmark(bookmark, true);
	}

	public boolean removeExpandedRecipeBookmark(IBookmark bookmark) {
		return removeRecipeBookmark(bookmark, false, false);
	}

	public boolean removeRecipeBookmark(IBookmark bookmark, boolean removeFullRecipe) {
		return removeRecipeBookmark(bookmark, removeFullRecipe, true);
	}

	private boolean removeRecipeBookmark(IBookmark bookmark, boolean removeFullRecipe, boolean respectCollapsedClosure) {
		var binding = getFavoriteBinding(bookmark);
		if (binding.isPresent()) {
			removeFavorite(binding.get().target());
			return true;
		}
		int index = identityIndexOf(bookmark);
		if (index < 0) {
			if (DebugConfig.isDebugModeEnabled()) {
				LOGGER.info("[Bug5] REMOVE-BOOKMARK-MISS bookmark={}", bookmark.getElement().getTypedIngredient());
			}
			return false;
		}
		// Operate on the list instance (the one under the mouse / in the grid),
		// never trust set membership: hashCode can drift for NBT-mutable items.
		bookmark = bookmarksList.get(index);
		BookmarkItemMetadata targetMetadata = bookmarkGroups.getItemMetadata(bookmark);
		ResourceLocation recipeUid = targetMetadata.recipeUid();
		if (recipeUid == null || !targetMetadata.type().isRecipeAssociated()) {
			return remove(bookmark);
		}
		int groupId = targetMetadata.groupId();
		Optional<BookmarkGroup> group = bookmarkGroups.getGroup(groupId);
		if (respectCollapsedClosure && group.filter(BookmarkGroup::craftingMode).isPresent()) {
			Set<ResourceLocation> relatedRecipes = getRelatedRecipeIds(groupId, recipeUid);
			if (!relatedRecipes.isEmpty()) {
				return removeRecipes(groupId, relatedRecipes);
			}
		}
		if (!removeFullRecipe &&
			targetMetadata.type().isGraphOutput() &&
			isLastResultForRecipe(bookmark, targetMetadata)
		) {
			removeFullRecipe = true;
		}
		if (DebugConfig.isDebugModeEnabled()) {
			LOGGER.info("[Bug5] REMOVE-BOOKMARK index={} type={} recipeUid={} removeFullRecipe={}",
				index, targetMetadata.type(), recipeUid, removeFullRecipe);
		}
		if (!removeFullRecipe) {
			removeBookmarkWithoutNotifying(bookmark);
			normalizeIncompleteRecipes(groupId);
			removeEmptyGroupsWithoutNotifying();
			pruneCollapsedRecipeIds(groupId);
			notifyListenersOfChange();
			saveBookmarks();
			return true;
		}
		return removeRecipes(groupId, Set.of(recipeUid));
	}

	private boolean removeRecipes(int groupId, Set<ResourceLocation> recipeUids) {
		List<IBookmark> removedBookmarks = bookmarksList.stream()
			.filter(candidate -> {
				BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(candidate);
				return groupId == metadata.groupId() &&
					metadata.recipeUid() != null &&
					recipeUids.contains(metadata.recipeUid());
			})
			.toList();
		if (removedBookmarks.isEmpty()) {
			return false;
		}
		for (IBookmark removedBookmark : removedBookmarks) {
			removeBookmarkWithoutNotifying(removedBookmark);
		}
		removeEmptyGroupsWithoutNotifying();
		pruneCollapsedRecipeIds(groupId);

		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	private Set<ResourceLocation> getRelatedRecipeIds(int groupId, ResourceLocation recipeUid) {
		return bookmarkGroups.getRecipeChainDetails(groupId)
			.map(details -> {
				Set<ResourceLocation> directRelations = details.recipeRelations().get(recipeUid);
				if (directRelations != null && !directRelations.isEmpty()) {
					return directRelations;
				}
				return details.recipeRelations().values().stream()
					.filter(relations -> relations.contains(recipeUid))
					.findFirst()
					.orElse(Set.of());
			})
			.orElse(Set.of());
	}

	private boolean isLastResultForRecipe(IBookmark targetBookmark, BookmarkItemMetadata targetMetadata) {
		return bookmarksList.stream()
			.filter(candidate -> candidate != targetBookmark)
			.map(bookmarkGroups::getItemMetadata)
			.noneMatch(metadata -> metadata.type().isGraphOutput() &&
				metadata.equalsRecipe(targetMetadata)
			);
	}

	private void normalizeIncompleteRecipes(int groupId) {
		Map<ResourceLocation, Integer> recipeStates = new HashMap<>();
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			ResourceLocation recipeUid = metadata.recipeUid();
			if (groupId != metadata.groupId() || recipeUid == null || !metadata.type().isGraphMember()) {
				continue;
			}
			int bit = metadata.type().isGraphInput() ? 1 : 2;
			recipeStates.merge(recipeUid, bit, (first, second) -> first | second);
		}
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			ResourceLocation recipeUid = metadata.recipeUid();
			if (groupId != metadata.groupId() || recipeUid == null || !metadata.type().isGraphMember()) {
				continue;
			}
			if (recipeStates.getOrDefault(recipeUid, 0) != 3) {
				bookmarkGroups.setItemMetadata(bookmark, demoteToItem(metadata));
			}
		}
	}

	private void removeBookmarkWithoutNotifying(IBookmark bookmark) {
		bookmarksSet.remove(bookmark);
		// Remove by identity: the equals-based List.remove could delete a different
		// equal instance, leaving this bookmark orphaned in the list.
		bookmarksList.removeIf(candidate -> candidate == bookmark);
		bookmarkGroups.removeItem(bookmark);
	}

	private void removeEmptyGroupsWithoutNotifying() {
		List<BookmarkGroup> emptyGroups = bookmarkGroups.getGroups().stream()
			.filter(group -> BookmarkGroupManager.DEFAULT_GROUP_ID != group.id())
			.filter(group -> bookmarksList.stream()
				.map(bookmarkGroups::getGroupId)
				.noneMatch(gid -> group.id() == gid))
			.toList();
		for (BookmarkGroup emptyGroup : emptyGroups) {
			bookmarkGroups.removeGroup(emptyGroup.id());
		}
	}

	private static BookmarkItemMetadata demoteToItem(BookmarkItemMetadata metadata) {
		return new BookmarkItemMetadata(
			metadata.groupId(),
			BookmarkItemType.ITEM,
			metadata.multiplier(),
			metadata.factor(),
			metadata.chance(),
			null,
			null,
			metadata.permutations()
		);
	}

	public boolean addToListWithoutNotifying(IBookmark value, boolean addToFront) {
		if (isFavoritesChapter() && !(value instanceof RecipeBookmark<?, ?>)) {
			return false;
		}
		if (contains(value)) {
			return false;
		}
		if (addToFront) {
			bookmarksList.add(0, value);
			bookmarksSet.add(value);
		} else {
			bookmarksList.add(value);
			bookmarksSet.add(value);
		}
		bookmarkGroups.addItem(value, addToFront);
		bookmarkGroups.setItemMetadata(value, createDefaultMetadata(value, BookmarkGroupManager.DEFAULT_GROUP_ID));
		return true;
	}

	public void setFromConfigFile(List<IBookmark> bookmarks) {
		bookmarksList.clear();
		bookmarksSet.clear();
		bookmarkGroups.clear();
		for (IBookmark bookmark : bookmarks) {
			addToListWithoutNotifying(bookmark, false);
		}
		notifyListenersOfChange();
	}

	public boolean addRecipeBookmarks(IRecipeLayoutDrawable<?> recipeLayout, boolean preserveAmount) {
		return addProjectedRecipeBookmarks(new RecipeLayoutProjection(recipeLayout), preserveAmount);
	}

	public boolean addRecipeBookmarks(
		IRecipeLayoutDrawable<?> recipeLayout,
		boolean preserveAmount,
		Map<Integer, BookmarkIngredientKey> selectedInputKeys
	) {
		return addProjectedRecipeBookmarks(new RecipeLayoutProjection(recipeLayout, selectedInputKeys), preserveAmount);
	}

	public boolean addRecipeBookmarks(
		IRecipeLayoutDrawable<?> recipeLayout,
		boolean preserveAmount,
		Map<Integer, BookmarkIngredientKey> selectedInputKeys,
		Map<Integer, List<ITypedIngredient<?>>> filteredInputCandidates
	) {
		return addRecipeBookmarks(new RecipeLayoutProjection(recipeLayout, selectedInputKeys, filteredInputCandidates), preserveAmount);
	}

	public boolean addRecipeBookmarks(RecipeLayoutProjection projection, boolean preserveAmount) {
		if (isFavoritesChapter()) {
			return addFavoriteProjection(projection);
		}
		List<RecipeBookmarkEntry> recipeBookmarks = recipeBookmarkEntryFactory.createRecipeBookmarkEntries(projection, preserveAmount, null);
		if (recipeBookmarks.isEmpty()) {
			return false;
		}
		addRecipeBookmarkEntries(recipeBookmarks);
		return true;
	}

	public boolean addRecipeToGroup(int groupId, RecipeLayoutProjection projection) {
		if (bookmarkGroups.getGroup(groupId).isEmpty()) {
			return false;
		}
		if (isFavoritesChapter()) {
			return addFavoriteProjection(projection, groupId);
		}
		List<RecipeBookmarkEntry> entries = recipeBookmarkEntryFactory.createRecipeBookmarkEntries(projection, false, groupId == BookmarkGroupManager.DEFAULT_GROUP_ID ? null : groupId);
		if (entries.isEmpty() || entries.get(0).metadata().recipeUid() == null) {
			return false;
		}
		BookmarkItemMetadata recipe = entries.get(0).metadata();
		if (bookmarksList.stream().map(bookmarkGroups::getItemMetadata).anyMatch(metadata -> metadata.groupId() == groupId &&
			java.util.Objects.equals(metadata.recipeTypeUid(), recipe.recipeTypeUid()) &&
			java.util.Objects.equals(metadata.recipeUid(), recipe.recipeUid()))
		) {
			return false;
		}
		addRecipeBookmarkEntries(entries.stream()
			.map(entry -> new RecipeBookmarkEntry(entry.bookmark(), entry.metadata().withGroupId(groupId)))
			.toList());
		return true;
	}

	public boolean addProjectedRecipeBookmarks(RecipeLayoutProjection projection, boolean preserveAmount) {
		List<RecipeBookmarkEntry> recipeBookmarks = recipeBookmarkEntryFactory.createRecipeBookmarkEntries(projection, preserveAmount, null);
		if (recipeBookmarks.isEmpty()) {
			return false;
		}
		addRecipeBookmarkEntries(recipeBookmarks);
		return true;
	}

	/**
	 * @deprecated since 15.49.0 — the groupId type changed from String to int internally to mirror JEI 1.21.1.
	 * This overload is kept for backward compatibility with addons (e.g. tenshis_jei_addon) compiled
	 * against the pre-fca26f40b Optional<String> signature. The returned String is the integer groupId
	 * rendered as a String and has no semantic meaning — addons should not parse it. Use the new
	 * {@link #addRecipeLayoutProjectionBookmarkGroupInt(List, boolean)} if you need the integer groupId.
	 */
	@Deprecated
	public Optional<String> addRecipeLayoutProjectionBookmarkGroup(
		List<RecipeLayoutProjection> recipeLayouts,
		boolean preserveAmount
	) {
		return addRecipeLayoutProjectionBookmarkGroupInt(recipeLayouts, preserveAmount).map(String::valueOf);
	}

	/**
	 * New integer-typed entry point matching JEI 1.21.1's groupId convention. Returns the int groupId
	 * of the freshly-created bookmark group, or {@link Optional#empty()} if no bookmarks were created.
	 *
	 * @since 15.49.0
	 */
	public Optional<Integer> addRecipeLayoutProjectionBookmarkGroupInt(
		List<RecipeLayoutProjection> recipeLayouts,
		boolean preserveAmount
	) {
		if (recipeLayouts.isEmpty()) {
			return Optional.empty();
		}
		String title = recipeBookmarkEntryFactory.getRecipeBookmarkGroupTitle(recipeLayouts.get(0));
		return addRecipeLayoutProjectionBookmarkGroup(title, recipeLayouts, preserveAmount);
	}

	private Optional<Integer> addRecipeLayoutProjectionBookmarkGroup(
		String title,
		List<RecipeLayoutProjection> recipeLayouts,
		boolean preserveAmount
	) {
		Object recipeTreeScope = new Object();
		List<RecipeBookmarkEntry> recipeBookmarks = new ArrayList<>();
		for (RecipeLayoutProjection recipeLayout : recipeLayouts) {
			recipeBookmarks.addAll(recipeBookmarkEntryFactory.createRecipeBookmarkEntries(recipeLayout, preserveAmount, recipeTreeScope));
		}
		if (recipeBookmarks.isEmpty()) {
			return Optional.empty();
		}
		if (isFavoritesChapter()) {
			selectChapter(lastNormalChapterId);
		}
		return Optional.ofNullable(addRecipeBookmarkEntryGroup(title, recipeBookmarks));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	public Optional<IRecipeLayoutDrawable<?>> createRecipeLayoutDrawable(int groupId, ResourceLocation recipeUid) {
		if (recipeManager == null || focusFactory == null) {
			return Optional.empty();
		}
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			if (groupId != metadata.groupId() || !recipeUid.equals(metadata.recipeUid())) {
				continue;
			}
			if (bookmark instanceof RecipeBookmark recipeBookmark) {
				return recipeManager.createRecipeLayoutDrawable(
						recipeBookmark.getRecipeCategory(),
						recipeBookmark.getRecipe(),
						focusFactory.getEmptyFocusGroup()
					)
					.map(layout -> (IRecipeLayoutDrawable<?>) layout);
			}
		}
		return Optional.empty();
	}

	public Optional<IRecipeLayoutDrawable<?>> createRecipeLayoutDrawable(RecipeBookmark<?, ?> recipeBookmark) {
		return createRecipeLayoutDrawableForBookmark(recipeBookmark);
	}

	private <R> Optional<IRecipeLayoutDrawable<?>> createRecipeLayoutDrawableForBookmark(RecipeBookmark<R, ?> recipeBookmark) {
		if (recipeManager == null || focusFactory == null) {
			return Optional.empty();
		}
		return recipeManager.createRecipeLayoutDrawable(
				recipeBookmark.getRecipeCategory(),
				recipeBookmark.getRecipe(),
				focusFactory.getEmptyFocusGroup()
			)
			.map(layout -> (IRecipeLayoutDrawable<?>) layout);
	}

	public Optional<IRecipeLayoutDrawable<?>> createUniqueRecipeLayoutDrawable(ITypedIngredient<?> ingredient) {
		if (recipeManager == null || focusFactory == null) {
			return Optional.empty();
		}
		IFocus<?> focus = focusFactory.createFocus(RecipeIngredientRole.OUTPUT, ingredient);
		List<IFocus<?>> focuses = List.of(focus);
		IFocusGroup focusGroup = focusFactory.createFocusGroup(focuses);
		List<IRecipeLayoutDrawable<?>> layouts = new ArrayList<>(1);
		List<IRecipeCategory<?>> recipeCategories = recipeManager.createRecipeCategoryLookup()
			.limitFocus(focuses)
			.get()
			.toList();
		for (IRecipeCategory<?> recipeCategory : recipeCategories) {
			addRecipeLayoutsForFocus(layouts, recipeCategory, focuses, focusGroup);
			if (layouts.size() > 1) {
				return Optional.empty();
			}
		}
		if (layouts.size() != 1) {
			return Optional.empty();
		}
		return Optional.of(layouts.get(0));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private void addRecipeLayoutsForFocus(
		List<IRecipeLayoutDrawable<?>> layouts,
		IRecipeCategory recipeCategory,
		List<IFocus<?>> focuses,
		IFocusGroup focusGroup
	) {
		List<?> recipes = recipeManager.createRecipeLookup(recipeCategory.getRecipeType())
			.limitFocus(focuses)
			.get()
			.limit(2)
			.toList();
		for (Object recipe : recipes) {
			recipeManager.createRecipeLayoutDrawable(recipeCategory, recipe, focusGroup)
				.map(layout -> (IRecipeLayoutDrawable<?>) layout)
				.ifPresent(layout -> layouts.add((IRecipeLayoutDrawable<?>) layout));
		}
	}

	public void addRecipeBookmarks(List<IBookmark> recipeBookmarks) {
		if (isFavoritesChapter()) {
			recipeBookmarks.stream().filter(value -> value instanceof RecipeBookmark<?, ?> recipe && recipe.getDisplayRole() == RecipeIngredientRole.OUTPUT).forEach(this::add);
			return;
		}
		boolean addToFront = clientConfig != null && clientConfig.isAddingBookmarksToFrontEnabled();
		for (IBookmark recipeBookmark : recipeBookmarks) {
			addToListWithoutNotifying(recipeBookmark, addToFront);
		}
		notifyListenersOfChange();
		saveBookmarks();
	}

	private void addRecipeBookmarkEntries(List<RecipeBookmarkEntry> recipeBookmarks) {
		boolean addToFront = clientConfig != null && clientConfig.isAddingBookmarksToFrontEnabled();
		for (RecipeBookmarkEntry recipeBookmark : recipeBookmarks) {
			addRecipeBookmarkEntryWithoutNotifying(recipeBookmark, addToFront);
		}
		keepRecipeBlocksContiguous(recipeBookmarks);
		notifyListenersOfChange();
		saveBookmarks();
	}

	private void addRecipeBookmarkEntryWithoutNotifying(RecipeBookmarkEntry recipeBookmark, boolean addToFront) {
		BookmarkItemMetadata recipeMetadata = recipeBookmark.metadata();
		int existingIndex = findExistingRecipeBookmarkEntry(recipeBookmark);
		if (existingIndex >= 0) {
			IBookmark existingBookmark = bookmarksList.get(existingIndex);
			BookmarkItemMetadata existingMetadata = bookmarkGroups.getItemMetadata(existingBookmark);
			if (existingMetadata.type() == BookmarkItemType.ITEM && recipeMetadata.recipeUid() != null) {
				bookmarkGroups.setItemMetadata(existingBookmark, recipeMetadata.withGroupId(existingMetadata.groupId()));
			}
			return;
		}
		if (addToListWithoutNotifying(recipeBookmark.bookmark(), addToFront)) {
			bookmarkGroups.setItemMetadata(recipeBookmark.bookmark(), recipeMetadata);
		}
	}

	private int findExistingRecipeBookmarkEntry(RecipeBookmarkEntry recipeBookmark) {
		int existingIndex = bookmarksList.indexOf(recipeBookmark.bookmark());
		if (existingIndex >= 0) {
			return existingIndex;
		}
		BookmarkItemMetadata metadata = recipeBookmark.metadata();
		ItemMergeKey itemKey = getExactItemKey(recipeBookmark.bookmark());
		for (int index = 0; index < bookmarksList.size(); index++) {
			BookmarkItemMetadata existingMetadata = bookmarkGroups.getItemMetadata(bookmarksList.get(index));
			if (existingMetadata.type() == metadata.type() &&
				existingMetadata.groupId() == metadata.groupId() &&
				Objects.equals(existingMetadata.recipeTypeUid(), metadata.recipeTypeUid()) &&
				Objects.equals(existingMetadata.recipeUid(), metadata.recipeUid()) &&
				existingMetadata.permutations().equals(metadata.permutations()) &&
				Objects.equals(getExactItemKey(bookmarksList.get(index)), itemKey)
			) {
				return index;
			}
		}
		return -1;
	}

	private void keepRecipeBlocksContiguous(List<RecipeBookmarkEntry> recipeBookmarks) {
		Set<RecipeBlockKey> keys = new LinkedHashSet<>();
		for (RecipeBookmarkEntry recipeBookmark : recipeBookmarks) {
			createRecipeBlockKey(recipeBookmark.metadata()).ifPresent(keys::add);
		}
		for (RecipeBlockKey key : keys) {
			keepRecipeBlockContiguous(key);
		}
	}

	private void keepRecipeBlocksContiguous(int groupId) {
		Set<RecipeBlockKey> keys = new LinkedHashSet<>();
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			if (groupId == metadata.groupId()) {
				createRecipeBlockKey(metadata).ifPresent(keys::add);
			}
		}
		for (RecipeBlockKey key : keys) {
			keepRecipeBlockContiguous(key);
		}
	}

	private Optional<RecipeBlockKey> createRecipeBlockKey(BookmarkItemMetadata metadata) {
		ResourceLocation recipeUid = metadata.recipeUid();
		ResourceLocation recipeTypeUid = metadata.recipeTypeUid();
		if (!metadata.type().isRecipeAssociated() || recipeUid == null || recipeTypeUid == null) {
			return Optional.empty();
		}
		return Optional.of(new RecipeBlockKey(metadata.groupId(), recipeTypeUid, recipeUid));
	}

	private void keepRecipeBlockContiguous(RecipeBlockKey key) {
		List<IBookmark> recipeBookmarks = bookmarksList.stream()
			.filter(bookmark -> matchesRecipeBlock(bookmarkGroups.getItemMetadata(bookmark), key))
			.toList();
		if (recipeBookmarks.size() < 2) {
			return;
		}

		int firstIndex = bookmarksList.indexOf(recipeBookmarks.get(0));
		bookmarksList.removeAll(recipeBookmarks);
		int insertionIndex = Math.max(0, Math.min(firstIndex, bookmarksList.size()));
		List<IBookmark> ordered = new ArrayList<>(recipeBookmarks.size());
		for (IBookmark bookmark : recipeBookmarks) {
			if (bookmarkGroups.getItemMetadata(bookmark).type() == BookmarkItemType.RESULT) {
				ordered.add(bookmark);
			}
		}
		for (IBookmark bookmark : recipeBookmarks) {
			if (bookmarkGroups.getItemMetadata(bookmark).type() != BookmarkItemType.RESULT) {
				ordered.add(bookmark);
			}
		}
		bookmarksList.addAll(insertionIndex, ordered);
	}

	private static boolean matchesRecipeBlock(BookmarkItemMetadata metadata, RecipeBlockKey key) {
		return metadata.type().isRecipeAssociated() &&
			key.groupId() == metadata.groupId() &&
			key.recipeTypeUid().equals(metadata.recipeTypeUid()) &&
			key.recipeUid().equals(metadata.recipeUid());
	}

	private Optional<IBookmark> findRecipeBookmark(BookmarkItemMetadata targetMetadata) {
		ResourceLocation recipeUid = targetMetadata.recipeUid();
		ResourceLocation recipeTypeUid = targetMetadata.recipeTypeUid();
		if (recipeUid == null || recipeTypeUid == null) {
			return Optional.empty();
		}
		return bookmarksList.stream()
			.filter(bookmark -> {
				BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
				return metadata.type().isRecipeAssociated() &&
					targetMetadata.groupId() == metadata.groupId() &&
					recipeUid.equals(metadata.recipeUid()) &&
					recipeTypeUid.equals(metadata.recipeTypeUid());
			})
			.findFirst();
	}

	public int addRecipeBookmarkGroup(String title, List<IBookmark> recipeBookmarks) {
		if (isFavoritesChapter()) {
			return importFavoriteGroup(new BookmarkGroup(0, title), recipeBookmarks.stream().map(row -> BookmarkConfigEntry.bookmark(row, createDefaultMetadata(row, 0))).toList()).orElse(BookmarkGroupManager.DEFAULT_GROUP_ID);
		}
		if (recipeBookmarks.isEmpty()) {
			return BookmarkGroupManager.DEFAULT_GROUP_ID;
		}

		boolean addToFront = clientConfig != null && clientConfig.isAddingBookmarksToFrontEnabled();
		List<IBookmark> addedOrExistingBookmarks = new ArrayList<>();
		for (IBookmark recipeBookmark : recipeBookmarks) {
			IBookmark bookmark = addOrGetWithoutNotifying(recipeBookmark, addToFront);
			if (!addedOrExistingBookmarks.contains(bookmark)) {
				addedOrExistingBookmarks.add(bookmark);
			}
		}

		int groupId = bookmarkGroups.createGroup(title);
		for (IBookmark bookmark : addedOrExistingBookmarks) {
			bookmarkGroups.moveItemToGroup(bookmark, groupId);
		}
		bookmarksList.removeAll(addedOrExistingBookmarks);
		if (addToFront) {
			bookmarksList.addAll(0, addedOrExistingBookmarks);
		} else {
			bookmarksList.addAll(addedOrExistingBookmarks);
		}
		for (IBookmark bookmark : addedOrExistingBookmarks) {
			ensureRecipeBookmarkScope(bookmark);
		}
		notifyListenersOfChange();
		saveBookmarks();
		return groupId;
	}

	private Integer addRecipeBookmarkEntryGroup(String title, List<RecipeBookmarkEntry> recipeBookmarks) {
		boolean addToFront = clientConfig != null && clientConfig.isAddingBookmarksToFrontEnabled();
		List<RecipeBookmarkEntry> addedOrExistingBookmarks = new ArrayList<>();
		for (RecipeBookmarkEntry recipeBookmark : recipeBookmarks) {
			IBookmark bookmark = addOrGetWithoutNotifying(recipeBookmark.bookmark(), addToFront);
			if (addedOrExistingBookmarks.stream().noneMatch(entry -> entry.bookmark().equals(bookmark))) {
				addedOrExistingBookmarks.add(new RecipeBookmarkEntry(bookmark, recipeBookmark.metadata()));
			}
		}

		int groupId = bookmarkGroups.createGroup(title);
		for (RecipeBookmarkEntry recipeBookmark : addedOrExistingBookmarks) {
			IBookmark bookmark = recipeBookmark.bookmark();
			bookmarkGroups.moveItemToGroup(bookmark, groupId);
			bookmarkGroups.setItemMetadata(bookmark, recipeBookmark.metadata().withGroupId(groupId));
		}
		bookmarksList.removeAll(addedOrExistingBookmarks.stream()
			.map(RecipeBookmarkEntry::bookmark)
			.toList());
		List<IBookmark> orderedBookmarks = addedOrExistingBookmarks.stream()
			.map(RecipeBookmarkEntry::bookmark)
			.toList();
		if (addToFront) {
			bookmarksList.addAll(0, orderedBookmarks);
		} else {
			bookmarksList.addAll(orderedBookmarks);
		}
		for (RecipeBookmarkEntry recipeBookmark : addedOrExistingBookmarks) {
			ensureRecipeBookmarkScope(recipeBookmark.bookmark());
		}
		bookmarkGroups.setViewMode(groupId, BookmarkViewMode.TODO_LIST);
		bookmarkGroups.setCraftingMode(groupId, true);
		notifyListenersOfChange();
		saveBookmarks();
		return groupId;
	}

	private IBookmark addOrGetWithoutNotifying(IBookmark bookmark, boolean addToFront) {
		int index = bookmarksList.indexOf(bookmark);
		if (index >= 0) {
			return bookmarksList.get(index);
		}
		addToListWithoutNotifying(bookmark, addToFront);
		return bookmark;
	}

	@Override
	public List<IElement<?>> getElements() {
		return getDisplayEntries().stream()
			.map(this::createDisplayElement)
			.toList();
	}

	@Override
	public List<IElement<?>> getElements(int columns) {
		return getElements(columns, List.of());
	}

	@Override
	public List<IElement<?>> getElements(int columns, List<Integer> usableColumnsPerRow) {
		if (columns <= 0) {
			return getElements();
		}
		List<BookmarkDisplaySlot<IBookmark>> displaySlots = getDisplaySlots(columns, usableColumnsPerRow);
		if (displaySlots.isEmpty()) {
			return List.of();
		}
		Map<Integer, BookmarkDisplaySlot<IBookmark>> slotByIndex = new HashMap<>();
		int maxSlotIndex = 0;
		for (BookmarkDisplaySlot<IBookmark> displaySlot : displaySlots) {
			slotByIndex.put(displaySlot.slotIndex(), displaySlot);
			maxSlotIndex = Math.max(maxSlotIndex, displaySlot.slotIndex());
		}
		List<IElement<?>> elements = new ArrayList<>(maxSlotIndex + 1);
		for (int slotIndex = 0; slotIndex <= maxSlotIndex; slotIndex++) {
			BookmarkDisplaySlot<IBookmark> displaySlot = slotByIndex.get(slotIndex);
			if (displaySlot == null) {
				elements.add(LayoutPlaceholderElement.INSTANCE);
			} else {
				elements.add(createDisplayElement(displaySlot.entry()));
			}
		}
		return List.copyOf(elements);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	public IElement<?> createDisplayElement(BookmarkDisplayEntry<IBookmark> entry) {
		IElement<?> element = entry.item().getElement();
		if (!needsProjectedElement(entry)) {
			return element;
		}
		return new ProjectedBookmarkElement((IElement) element, entry, this);
	}

	static boolean needsProjectedElement(BookmarkDisplayEntry<?> entry) {
		return entry.recipeChainItem().isPresent() ||
			entry.metadata().recipeUid() != null ||
			!entry.metadata().isDefault();
	}

	public List<BookmarkDisplayEntry<IBookmark>> getDisplayEntries() {
		return bookmarkGroups.getDisplayEntries(bookmarksList);
	}

	public List<BookmarkDisplaySlot<IBookmark>> getDisplaySlots() {
		return bookmarkGroups.getDisplaySlots(bookmarksList);
	}

	public List<BookmarkDisplaySlot<IBookmark>> getDisplaySlots(int columns) {
		return getDisplaySlots(columns, List.of());
	}

	public List<BookmarkDisplaySlot<IBookmark>> getDisplaySlots(int columns, List<Integer> usableColumnsPerRow) {
		if (columns > 0) {
			latestDisplaySlotsColumns = columns;
		}
		if (cachedDisplaySlotsVersion != changeVersion ||
			cachedDisplaySlotsColumns != columns ||
			!cachedDisplaySlotsPerRow.equals(usableColumnsPerRow)
		) {
			cachedDisplaySlotsVersion = changeVersion;
			cachedDisplaySlotsColumns = columns;
			cachedDisplaySlotsPerRow = List.copyOf(usableColumnsPerRow);
			cachedDisplaySlots = bookmarkGroups.getDisplaySlots(bookmarksList, columns, usableColumnsPerRow);
		}
		return cachedDisplaySlots;
	}
	public <R> RecipeBookmark<R, ?> getMatchingBookmark(RecipeType<R> recipeType, R recipe) {
		for (IBookmark bookmark : bookmarksList) {
			if (bookmark instanceof RecipeBookmark<?, ?> recipeBookmark) {
				if (BookmarkGroupManager.DEFAULT_GROUP_ID == bookmarkGroups.getGroupId(bookmark) &&
					recipeBookmark.isRecipe(recipeType, recipe)
				) {
					@SuppressWarnings("unchecked")
					RecipeBookmark<R, ?> castBookmark = (RecipeBookmark<R, ?>) recipeBookmark;
					return castBookmark;
				}
			}
		}
		return null;
	}

	public Optional<BookmarkDisplayEntry<IBookmark>> getDisplayEntry(IBookmark bookmark) {
		List<BookmarkDisplaySlot<IBookmark>> displaySlots = latestDisplaySlotsColumns > 0 ? getDisplaySlots(latestDisplaySlotsColumns) : getDisplaySlots();
		return displaySlots.stream()
			.map(BookmarkDisplaySlot::entry)
			.filter(entry -> entry.item().equals(bookmark))
			.findFirst();
	}

	public List<IBookmark> getBookmarks() {
		return List.copyOf(bookmarksList);
	}

	public List<BookmarkGroup> getBookmarkGroups() {
		return bookmarkGroups.getGroups();
	}

	public Optional<mezz.jei.gui.bookmarks.tree.RecipeTreeViewState> getTreeViewState(int groupId) {
		return bookmarkGroups.getTreeViewState(groupId);
	}

	public void cacheTreeViewState(int groupId, mezz.jei.gui.bookmarks.tree.RecipeTreeViewState state) {
		bookmarkGroups.cacheTreeViewState(groupId, state);
	}

	public Optional<RecipeChainDetails> getRecipeChainDetails(int groupId) {
		return bookmarkGroups.getRecipeChainDetails(groupId);
	}

	public java.util.List<mezz.jei.gui.bookmarks.BookmarkDisplaySlot<IBookmark>> getGroupEditorSlots(int groupId, int columns) {
		var group = bookmarkGroups.getGroup(groupId);
		if (group.isEmpty()) {
			return java.util.List.of();
		}
		var saved = group.get();
		var expanded = new BookmarkGroup(groupId, saved.title(), BookmarkViewMode.TODO_LIST, false, saved.craftingMode(), java.util.Set.of());
		var details = getRecipeChainDetails(groupId);
		if (saved.craftingMode() && !saved.collapsedRecipeIds().isEmpty()) {
			details = java.util.Optional.of(mezz.jei.gui.bookmarks.chain.RecipeChainMath.refresh(getRecipeChainTooltipInputs(groupId), java.util.Set.of()));
		}
		return BookmarkDisplayGenerator.generate(bookmarksList, this::getBookmarkMetadata, java.util.Map.of(groupId, expanded),
			details.map(value -> java.util.Map.of(groupId, value)).orElse(java.util.Map.of()), columns, java.util.List.of(), id -> id == groupId);
	}

	public List<RecipeChainInput> getRecipeChainInputs(int groupId) {
		return hydrateRecipeInputs(bookmarkGroups.getRecipeChainInputs(bookmarksList, groupId));
	}

	/**
	 * A display-only chain snapshot. Normal bracket hover uses the details that
	 * are already refreshed with the bookmark group, so only legacy entries that
	 * have no saved permutations need recipe-layout hydration here.
	 */
	public List<RecipeChainInput> getRecipeChainTooltipInputs(int groupId) {
		List<RecipeChainInput> recipeInputs = bookmarkGroups.getRecipeChainInputs(bookmarksList, groupId);
		List<RecipeChainInput> inputs = new ArrayList<>(recipeInputs.size());
		for (RecipeChainInput input : recipeInputs) {
			IBookmark bookmark = bookmarksList.get(input.index());
			BookmarkItemMetadata metadata = input.metadata();
			if (metadata.permutations().isEmpty()) {
				metadata = hydrateRecipeChainMetadata(bookmark, metadata);
			}
			inputs.add(new RecipeChainInput(
				input.index(),
				metadata,
				getSelectedKey(bookmark, metadata).orElse(null),
				bookmark.getElement().getTypedIngredient()
			));
		}
		return List.copyOf(inputs);
	}

	public Map<BookmarkIngredientKey, ITypedIngredient<?>> getRecipeChainTooltipIngredients(int groupId) {
		Map<BookmarkIngredientKey, ITypedIngredient<?>> ingredients = new LinkedHashMap<>();
		for (RecipeChainInput input : bookmarkGroups.getRecipeChainInputs(bookmarksList, groupId)) {
			IBookmark bookmark = bookmarksList.get(input.index());
			ITypedIngredient<?> typedIngredient = bookmark.getElement().getTypedIngredient();
			if (typedIngredient != null) {
				BookmarkIngredientKey key = BookmarkItemMetadataFactory.createPermutationKey(typedIngredient, ingredientManager);
				ingredients.putIfAbsent(key, typedIngredient);
			}
		}
		return Map.copyOf(ingredients);
	}

	public List<RecipeChainInput> getGroupRecipeInputs(int groupId) {
		return hydrateRecipeInputs(bookmarkGroups.getGroupRecipeInputs(bookmarksList, groupId));
	}

	public List<RecipeChainInput> getRecipeInputs(IBookmark bookmark) {
		BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
		ResourceLocation recipeUid = metadata.recipeUid();
		if (recipeUid == null) {
			return List.of();
		}
		return getGroupRecipeInputs(metadata.groupId()).stream()
			.filter(input -> recipeUid.equals(input.metadata().recipeUid()))
			.toList();
	}

	private List<RecipeChainInput> hydrateRecipeInputs(List<RecipeChainInput> recipeInputs) {
		List<RecipeChainInput> inputs = new ArrayList<>();
		for (RecipeChainInput input : recipeInputs) {
			IBookmark bookmark = bookmarksList.get(input.index());
			BookmarkItemMetadata metadata = hydrateRecipeChainMetadata(bookmark, input.metadata());
			inputs.add(new RecipeChainInput(
				input.index(),
				metadata,
				getSelectedKey(bookmark, metadata).orElse(null),
				bookmark.getElement().getTypedIngredient()
			));
		}
		return List.copyOf(inputs);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private BookmarkItemMetadata hydrateRecipeChainMetadata(IBookmark bookmark, BookmarkItemMetadata metadata) {
		// Ported from 1.21.1 fork (commit 3937793e6): when an ordinary item bookmark
		// is rendered as a recipe-chain tooltip target, it needs a permutation key
		// built from the ingredient itself so the demand math can resolve it. Without
		// this, ordinary (non-recipe) bookmarks have empty permutations and the
		// chain input/output amounts are stuck at the first adjustment.
		if (metadata.type() == BookmarkItemType.ITEM && metadata.permutations().isEmpty() && ingredientManager != null) {
			ITypedIngredient<?> ingredient = bookmark.getElement().getTypedIngredient();
			if (ingredient != null) {
				return metadata.withPermutations(Set.of(BookmarkItemMetadataFactory.createPermutationKey(ingredient, ingredientManager)));
			}
		}
		if (recipeManager == null ||
			focusFactory == null ||
			ingredientManager == null ||
			metadata.recipeUid() == null ||
			!metadata.type().isRecipeAssociated() ||
			!(bookmark instanceof RecipeBookmark recipeBookmark)
		) {
			return metadata;
		}
		Optional<IRecipeLayoutDrawable<?>> layout = recipeManager.createRecipeLayoutDrawable(
				recipeBookmark.getRecipeCategory(),
				recipeBookmark.getRecipe(),
				focusFactory.getEmptyFocusGroup()
			)
			.map(recipeLayout -> (IRecipeLayoutDrawable<?>) recipeLayout);
		if (layout.isEmpty()) {
			return metadata;
		}
		Set<BookmarkIngredientKey> hydratedPermutations = hydratePermutations(bookmark, metadata, layout.get());
		if (hydratedPermutations.equals(metadata.permutations())) {
			return metadata;
		}
		return metadata.withPermutations(hydratedPermutations);
	}

	private Set<BookmarkIngredientKey> hydratePermutations(IBookmark bookmark, BookmarkItemMetadata metadata, IRecipeLayoutDrawable<?> layout) {
		RecipeIngredientRole role = metadata.type().recipeRole();
		if (role == null) {
			return metadata.permutations();
		}

		Set<BookmarkIngredientKey> seedKeys = new LinkedHashSet<>(metadata.permutations());
		if (seedKeys.isEmpty()) {
			ITypedIngredient<?> currentIngredient = bookmark.getElement().getTypedIngredient();
			if (currentIngredient == null || ingredientManager == null) {
				return metadata.permutations();
			}
			seedKeys.add(BookmarkItemMetadataFactory.createPermutationKey(currentIngredient, ingredientManager));
		}

		Set<BookmarkIngredientKey> hydrated = new LinkedHashSet<>(seedKeys);
		List<IRecipeSlotView> slots = layout.getRecipeSlotsView().getSlotViews(role);
		for (IRecipeSlotView slot : slots) {
			Set<BookmarkIngredientKey> slotKeys = slot.getAllIngredients()
				.map(ingredient -> BookmarkItemMetadataFactory.createPermutationKey(ingredient, ingredientManager))
				.collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
			// Match seed keys by same ingredient (type+uid) so bookmarks whose NBT snapshot
			// differs slightly from the layout variants still hydrate their full permutation set.
			boolean seedMatched = slotKeys.stream().anyMatch(slotKey -> seedKeys.stream().anyMatch(seed -> seed.equals(slotKey)));
			if (seedMatched) {
				hydrated.addAll(slotKeys);
			}
		}
		return Set.copyOf(hydrated);
	}

	private Optional<BookmarkIngredientKey> getSelectedKey(IBookmark bookmark, BookmarkItemMetadata metadata) {
		ITypedIngredient<?> currentIngredient = bookmark.getElement().getTypedIngredient();
		if (currentIngredient == null || ingredientManager == null) {
			return Optional.empty();
		}
		BookmarkIngredientKey key = BookmarkItemMetadataFactory.createPermutationKey(currentIngredient, ingredientManager);
		if (metadata.permutations().contains(key)) {
			return Optional.of(key);
		}
		// Same-ingredient fallback: the bookmark's snapshot may differ from the stored variants
		// (e.g. tool damage/materials), but the permutation is still the same ingredient kind.
		return metadata.permutations().stream()
			.filter(permutation -> permutation.equals(key))
			.findFirst();
	}

	public Set<ResourceLocation> getCollapsedRecipeIds(int groupId) {
		return bookmarkGroups.getCollapsedRecipeIds(groupId);
	}

	public Optional<RecipeChainItem> getRecipeChainItem(IBookmark bookmark) {
		int index = bookmarksList.indexOf(bookmark);
		if (index < 0) {
			return Optional.empty();
		}
		int groupId = bookmarkGroups.getGroupId(bookmark);
		return bookmarkGroups.getRecipeChainDetails(groupId)
			.map(RecipeChainDetails::calculatedItems)
			.map(items -> items.get(index));
	}

	public boolean isGroupCraftingMode(int groupId) {
		return bookmarkGroups.isCraftingMode(groupId);
	}

	public int createGroup(String title) {
		int groupId = bookmarkGroups.createGroup(title);
		notifyListenersOfChange();
		saveBookmarks();
		return groupId;
	}

	public void addMissingRecipeChainGroup(
		int sourceGroupId,
		List<RecipeChainTooltipModel.Item> missingItems
	) {
		if (isFavoritesChapter()) {
			return;
		}
		BookmarkGroup sourceGroup = bookmarkGroups.getGroup(sourceGroupId).orElseThrow();
		int groupId = bookmarkGroups.createGroup(sourceGroup.title());
		for (var item : missingItems) {
			ITypedIngredient<?> ingredient = item.ingredient();
			if (ingredient == null) {
				// Saved permutation keys do not carry a live typed ingredient.
				ingredient = bookmarksList.get(item.sourceIndex()).getElement().getTypedIngredient();
			}
			IBookmark bookmark = IngredientBookmark.createWithAmount(ingredient, 1, ingredientManager).withEqualityScope(groupId);
			if (addToListWithoutNotifying(bookmark, false)) {
				bookmarkGroups.setItemMetadata(bookmark, BookmarkItemMetadata.defaultForGroup(groupId)
					.withMultiplier(item.amount()).withPermutations(Set.of(item.key())));
			}
		}
		bookmarkGroups.setCraftingMode(groupId, true);
		notifyListenersOfChange();
		saveBookmarks();
	}

	private boolean canGroupFavoriteRows(List<IBookmark> rows, int destination) {
		if (!isFavoritesChapter()) {
			return true;
		}
		var moving = new HashSet<>(rows);
		record RecipeGroup(int groupId, ResourceLocation category, ResourceLocation recipe) {}
		Set<RecipeGroup> movingRecipes = new HashSet<>();
		for (var row : rows) {
			var info = bookmarkGroups.getItemMetadata(row);
			if (info.groupId() != destination) {
				movingRecipes.add(new RecipeGroup(info.groupId(), info.recipeTypeUid(), info.recipeUid()));
			}
		}
		for (var row : bookmarksList) {
			var info = bookmarkGroups.getItemMetadata(row);
			if (!moving.contains(row) && movingRecipes.contains(new RecipeGroup(info.groupId(), info.recipeTypeUid(), info.recipeUid()))) {
				return false;
			}
		}
		Set<FocusedRecipe> recipes = new HashSet<>();
		for (var favorite : activeFavorites.entrySet()) {
			if (moving.contains(favorite.getKey()) || bookmarkGroups.getGroupId(favorite.getKey()) == destination) {
				if (!recipes.add(favorite.getValue().recipe())) {
					return false;
				}
			}
		}
		return true;
	}

	public int createGroupForBookmarks(String title, List<IBookmark> bookmarks) {
		if (!canGroupFavoriteRows(bookmarks, -1)) {
			return BookmarkGroupManager.DEFAULT_GROUP_ID;
		}
		Set<Integer> sourceGroupIds = collectSourceGroupIds(bookmarks);
		int groupId = bookmarkGroups.createGroup(title);
		for (IBookmark bookmark : bookmarks) {
			if (identityIndexOf(bookmark) >= 0) {
				bookmarkGroups.moveItemToGroup(bookmark, groupId);
			}
		}
		deduplicateGroup(groupId);
		if (!sourceGroupIds.isEmpty()) {
			cleanupAfterGroupChange(sourceGroupIds);
		}
		notifyListenersOfChange();
		saveBookmarks();
		return groupId;
	}

	public void moveBookmarkToGroup(IBookmark bookmark, int groupId) {
		moveBookmarksToGroup(List.of(bookmark), groupId);
	}

	public boolean moveBookmarksToGroup(List<IBookmark> bookmarks, int groupId) {
		List<IBookmark> movingBookmarks = bookmarks.stream()
			.filter(bookmark -> identityIndexOf(bookmark) >= 0 && bookmarkGroups.getGroupId(bookmark) != groupId)
			.distinct()
			.toList();
		if (movingBookmarks.isEmpty() || !canGroupFavoriteRows(movingBookmarks, groupId)) {
			return false;
		}
		Set<Integer> sourceGroupIds = collectSourceGroupIds(movingBookmarks);
		for (IBookmark bookmark : movingBookmarks) {
			bookmarkGroups.moveItemToGroup(bookmark, groupId);
		}
		deduplicateGroup(groupId);
		cleanupAfterGroupChange(sourceGroupIds);
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public void addGroupFromConfig(BookmarkGroup group) {
		bookmarkGroups.addGroup(group);
	}

	public void moveBookmarkToGroupFromConfig(IBookmark bookmark, int groupId) {
		moveBookmarkMetadataFromConfig(bookmark, BookmarkItemMetadata.defaultForGroup(groupId));
	}

	public void moveBookmarkMetadataFromConfig(IBookmark bookmark, BookmarkItemMetadata metadata) {
		if (identityIndexOf(bookmark) >= 0) {
			bookmarkGroups.setItemMetadata(bookmark, metadata);
			ensureRecipeBookmarkScope(bookmark);
		}
	}

	public BookmarkItemMetadata getBookmarkMetadata(IBookmark bookmark) {
		return bookmarkGroups.getItemMetadata(bookmark);
	}

	public int getBookmarkGroupId(IBookmark bookmark) {
		return bookmarkGroups.getGroupId(bookmark);
	}

	public void setBookmarkMetadata(IBookmark bookmark, BookmarkItemMetadata metadata) {
		int index = identityIndexOf(bookmark);
		if (index < 0) {
			return;
		}
		bookmark = bookmarksList.get(index);
		bookmarkGroups.setItemMetadata(bookmark, metadata);
		ensureRecipeBookmarkScope(bookmark);
		notifyListenersOfChange();
		saveBookmarks();
	}

	public List<IBookmark> expandToRecipeBlocks(List<IBookmark> bookmarks) {
		Set<IBookmark> expanded = new LinkedHashSet<>();
		for (IBookmark bookmark : bookmarks) {
			if (identityIndexOf(bookmark) < 0) {
				expanded.add(bookmark);
				continue;
			}
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			ResourceLocation recipeUid = metadata.recipeUid();
			if (recipeUid == null || !metadata.type().isRecipeAssociated()) {
				expanded.add(bookmark);
				continue;
			}
			int groupId = metadata.groupId();
			ResourceLocation recipeTypeUid = metadata.recipeTypeUid();
			for (IBookmark candidate : bookmarksList) {
				BookmarkItemMetadata candidateMetadata = bookmarkGroups.getItemMetadata(candidate);
				if (groupId == candidateMetadata.groupId() &&
					Objects.equals(recipeTypeUid, candidateMetadata.recipeTypeUid()) &&
					recipeUid.equals(candidateMetadata.recipeUid())
				) {
					expanded.add(candidate);
				}
			}
		}
		return List.copyOf(expanded);
	}

	private Set<Integer> collectSourceGroupIds(List<IBookmark> bookmarks) {
		Set<Integer> sourceGroupIds = new HashSet<>();
		for (IBookmark bookmark : bookmarks) {
			int groupId = bookmarkGroups.getGroupId(bookmark);
			if (BookmarkGroupManager.DEFAULT_GROUP_ID != groupId) {
				sourceGroupIds.add(groupId);
			}
		}
		return sourceGroupIds;
	}

	private void cleanupAfterGroupChange(Set<Integer> sourceGroupIds) {
		for (int groupId : sourceGroupIds) {
			normalizeIncompleteRecipes(groupId);
			pruneCollapsedRecipeIds(groupId);
		}
		removeEmptyGroupsWithoutNotifying();
	}

	private void pruneCollapsedRecipeIds(int groupId) {
		Optional<BookmarkGroup> group = bookmarkGroups.getGroup(groupId);
		if (group.isEmpty() || group.get().collapsedRecipeIds().isEmpty()) {
			return;
		}
		Set<ResourceLocation> remaining = new HashSet<>();
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			ResourceLocation recipeUid = metadata.recipeUid();
			if (groupId == metadata.groupId() &&
				recipeUid != null &&
				group.get().collapsedRecipeIds().contains(recipeUid)
			) {
				remaining.add(recipeUid);
			}
		}
		if (!remaining.equals(group.get().collapsedRecipeIds())) {
			bookmarkGroups.setCollapsedRecipeIds(groupId, remaining);
		}
	}

	private void deduplicateGroup(int groupId) {
		Set<Object> seen = new HashSet<>();
		List<IBookmark> retained = new ArrayList<>();
		boolean removed = bookmarksList.removeIf(bookmark -> {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			if (metadata.groupId() != groupId) {
				return false;
			}
			Object key = createMergeKey(bookmark, metadata)
				.orElseGet(() -> bookmark instanceof IngredientBookmark<?> ingredient ? ingredient.withEqualityScope(null) : bookmark);
			if (seen.add(key)) {
				retained.add(bookmark);
				return false;
			}
			bookmarkGroups.removeItem(bookmark);
			return true;
		});
		// Apply scope changes after removing duplicates, since changing scope can replace a bookmark.
		retained.forEach(this::ensureRecipeBookmarkScope);
		if (removed) {
			rebuildBookmarksSet();
		}
		keepRecipeBlocksContiguous(groupId);
	}

	private Optional<Object> createMergeKey(IBookmark bookmark, BookmarkItemMetadata metadata) {
		ResourceLocation recipeUid = metadata.recipeUid();
		if (recipeUid == null || !metadata.type().isRecipeAssociated()) {
			return Optional.empty();
		}
		Object ingredientKey = getExactItemKey(bookmark);
		if (ingredientKey == null) {
			if (ingredientManager != null && bookmark instanceof RecipeBookmark<?, ?> recipeBookmark) {
				ingredientKey = Set.of(BookmarkItemMetadataFactory.createPermutationKey(recipeBookmark.getRecipeOutput(), ingredientManager));
			} else {
				ingredientKey = metadata.permutations();
			}
		}
		return Optional.of(new RecipeMergeKey(metadata.type(), metadata.recipeTypeUid(), recipeUid, ingredientKey));
	}

	private static @Nullable ItemMergeKey getExactItemKey(IBookmark bookmark) {
		if (bookmark instanceof RecipeBookmark<?, ?> recipeBookmark &&
			recipeBookmark.getRecipeOutput().getIngredient() instanceof ItemStack stack
		) {
			return new ItemMergeKey(stack.getItem(), stack.getTag());
		}
		return null;
	}

	private void ensureRecipeBookmarkScope(IBookmark bookmark) {
		if (bookmark instanceof IngredientBookmark<?> ingredientBookmark) {
			int groupId = bookmarkGroups.getGroupId(bookmark);
			Object desiredScope = BookmarkGroupManager.DEFAULT_GROUP_ID == groupId ? null : groupId;
			if (!Objects.equals(ingredientBookmark.getEqualityScope(), desiredScope)) {
				replaceBookmarkInstance(bookmark, ingredientBookmark.withEqualityScope(desiredScope));
			}
			return;
		}
		if (!(bookmark instanceof RecipeBookmark<?, ?> recipeBookmark)) {
			return;
		}
		int groupId = bookmarkGroups.getGroupId(bookmark);
		Object desiredScope = BookmarkGroupManager.DEFAULT_GROUP_ID == groupId ? null : groupId;
		if (Objects.equals(recipeBookmark.getEqualityScope(), desiredScope)) {
			return;
		}
		replaceBookmarkInstance(bookmark, recipeBookmark.withEqualityScope(desiredScope));
	}

	private void replaceBookmarkInstance(IBookmark oldBookmark, IBookmark replacement) {
		int index = identityIndexOf(oldBookmark);
		if (index < 0) {
			return;
		}
		var favorite = activeFavorites.remove(oldBookmark);
		if (favorite != null) {
			activeFavorites.put(replacement, favorite);
		}
		// Never gate on the set: set.remove can fail when hashCode drifted
		// (mutable ItemStack NBT), and set.add can fail on equals-duplicates.
		// The list is the source of truth; rebuild the set afterwards.
		BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(oldBookmark);
		bookmarkGroups.removeItem(oldBookmark);
		bookmarksList.set(index, replacement);
		bookmarkGroups.setItemMetadata(replacement, metadata);
		rebuildBookmarksSet();
	}

	private int identityIndexOf(IBookmark bookmark) {
		for (int i = 0; i < bookmarksList.size(); i++) {
			if (bookmarksList.get(i) == bookmark) {
				return i;
			}
		}
		return -1;
	}

	public boolean shiftBookmarkAmount(IBookmark bookmark, long shift) {
		int index = identityIndexOf(bookmark);
		if (index < 0 || shift == 0) {
			return false;
		}
		bookmark = bookmarksList.get(index);
		int groupId = bookmarkGroups.getGroupId(bookmark);
		boolean groupCollapsed = getBookmarkGroups().stream()
			.filter(group -> group.id() == groupId)
			.findFirst()
			.map(group -> group.collapsed())
			.orElse(false);
		if (groupCollapsed && BookmarkGroupManager.DEFAULT_GROUP_ID != groupId) {
			return shiftGroupAmount(groupId, shift);
		}
		return shiftRecipeAmount(bookmark, shift);
	}

	/**
	 * Ported from 1.21.1 fork: adjust this recipe independently of how its group is
	 * displayed. Used by the recipe tree panel, which always shows the group
	 * expanded for display but must NOT route through the collapsed-group path
	 * (otherwise scrolling on one item would shift the entire group and the chain
	 * re-order would visually displace every other item on the same page).
	 */
	public boolean shiftRecipeAmount(IBookmark bookmark, long shift) {
		if (shift == 0) {
			return false;
		}
		int index = identityIndexOf(bookmark);
		if (index < 0) {
			return false;
		}
		bookmark = bookmarksList.get(index);
		int groupId = bookmarkGroups.getGroupId(bookmark);
		BookmarkItemMetadata targetMetadata = bookmarkGroups.getItemMetadata(bookmark);
		if (targetMetadata.type().isNonConsumable()) {
			return false;
		}
		ResourceLocation recipeUid = targetMetadata.recipeUid();
		boolean changed = false;
		if (recipeUid != null && targetMetadata.type().isGraphMember()) {
			long multiplier = getShiftedRecipeMultiplier(groupId, recipeUid, shift);
			for (IBookmark candidate : bookmarksList) {
				BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(candidate);
				if (groupId == metadata.groupId() &&
					recipeUid.equals(metadata.recipeUid()) &&
					metadata.type().isGraphMember() &&
					metadata.multiplier() != multiplier
				) {
					bookmarkGroups.setItemMetadata(candidate, metadata.withMultiplier(multiplier));
					changed = true;
				}
			}
		} else {
			long multiplier = shiftMultiplier(targetMetadata.multiplier(), shift, 0);
			if (targetMetadata.multiplier() != multiplier) {
				bookmarkGroups.setItemMetadata(bookmark, targetMetadata.withMultiplier(multiplier));
				changed = true;
			}
		}
		if (changed) {
			notifyListenersOfChange();
			saveBookmarks();
		}
		return changed;
	}

	public boolean shiftGroupAmount(int groupId, long shift) {
		if (shift == 0) {
			return false;
		}
		Optional<RecipeChainDetails> chainDetails = bookmarkGroups.getRecipeChainDetails(groupId);
		if (chainDetails.isPresent()) {
			return shiftCraftingGroupAmount(groupId, shift, chainDetails.get());
		}
		boolean changed = false;
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			if (groupId == metadata.groupId() && metadata.type().scalesWithMultiplier() && metadata.factor() > 0) {
				long multiplier = shiftMultiplier(metadata.multiplier(), shift, 0);
				if (metadata.multiplier() != multiplier) {
					bookmarkGroups.setItemMetadata(bookmark, metadata.withMultiplier(multiplier));
					changed = true;
				}
			}
		}
		if (changed) {
			notifyListenersOfChange();
			saveBookmarks();
		}
		return changed;
	}

	private boolean shiftCraftingGroupAmount(int groupId, long shift, RecipeChainDetails chainDetails) {
		Map<ResourceLocation, Long> recipeMultipliers = new HashMap<>();
		List<IBookmark> shiftedBookmarks = new ArrayList<>();
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			ResourceLocation recipeUid = metadata.recipeUid();
			if (groupId == metadata.groupId() &&
				recipeUid != null &&
				metadata.type().isGraphMember() &&
				metadata.factor() > 0 &&
				chainDetails.outputRecipes().contains(recipeUid)
			) {
				long minMultiplier = chainDetails.middleRecipes().contains(recipeUid) ? 1 : 0;
				long multiplier = shiftMultiplier(Math.max(minMultiplier, metadata.multiplier()), shift, minMultiplier);
				recipeMultipliers.merge(recipeUid, multiplier, Math::min);
				shiftedBookmarks.add(bookmark);
			}
		}
		boolean changed = false;
		for (IBookmark bookmark : shiftedBookmarks) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			Long multiplier = recipeMultipliers.get(metadata.recipeUid());
			if (multiplier != null && metadata.multiplier() != multiplier) {
				bookmarkGroups.setItemMetadata(bookmark, metadata.withMultiplier(multiplier));
				changed = true;
			}
		}
		if (changed) {
			notifyListenersOfChange();
			saveBookmarks();
		}
		return changed;
	}

	public boolean cycleBookmarkPermutation(IBookmark bookmark, long shift) {
		if (!bookmarksSet.contains(bookmark) || shift == 0 || ingredientManager == null) {
			return false;
		}
		BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
		List<BookmarkIngredientKey> permutations = new ArrayList<>(metadata.permutations());
		if (permutations.size() <= 1) {
			return false;
		}
		ITypedIngredient<?> currentIngredient = bookmark.getElement().getTypedIngredient();
		if (currentIngredient == null) {
			return false;
		}
		BookmarkIngredientKey currentKey = BookmarkItemMetadataFactory.createPermutationKey(currentIngredient, ingredientManager);
		if (isFavoritesChapter() && metadata.type().recipeRole() == RecipeIngredientRole.INPUT) {
			getFavoriteBinding(bookmark).ifPresent(entry -> entry.inputs().values().stream()
				.filter(input -> input.selected().equals(currentKey)).forEach(input -> permutations.retainAll(input.permutations())));
			if (permutations.size() <= 1) {
				return false;
			}
		}
		int currentIndex = permutations.indexOf(currentKey);
		if (currentIndex < 0) {
			currentIndex = 0;
		}
		int nextIndex = Math.floorMod(currentIndex - (int) Math.signum(shift), permutations.size());
		return selectBookmarkPermutation(bookmark, permutations.get(nextIndex), false).isPresent();
	}

	public Optional<IBookmark> selectBookmarkPermutation(IBookmark bookmark, BookmarkIngredientKey selected, boolean synchronize) {
		var replacement = applyBookmarkPermutation(bookmark, selected, synchronize);
		replacement.ifPresent(value -> Optional.ofNullable(candidateSource.get()).ifPresent(source -> source.replaceBookmark(bookmark, value)));
		return replacement;
	}

	public BookmarkCandidateTooltipState getCandidateTooltipState() { return candidateTooltipState; }

	public BookmarkCandidateSource getCandidateSource(IBookmark bookmark) {
		var source = candidateSource.get();
		if (source == null || !source.isFor(bookmark) || !source.isValid()) {
			source = new BookmarkCandidateSource(this, bookmark);
			candidateSource = new java.lang.ref.WeakReference<>(source);
		}
		return source;
	}

	private Optional<IBookmark> applyBookmarkPermutation(IBookmark bookmark, BookmarkIngredientKey selected, boolean synchronize) {
		int index = identityIndexOf(bookmark);
		if (index < 0 || ingredientManager == null) {
			return Optional.empty();
		}
		bookmark = bookmarksList.get(index);
		var metadata = bookmarkGroups.getItemMetadata(bookmark);
		var candidate = metadata.permutations().stream().filter(selected::equals).findFirst().orElse(null);
		ITypedIngredient<?> typed = candidate == null ? null : candidate.typedIngredient();
		if (typed == null && candidate != null) {
			typed = resolvePermutation(candidate).orElse(null);
		}
		if (candidate == null || typed == null) {
			return Optional.empty();
		}
		if (!synchronize && getSelectedKey(bookmark, metadata).filter(selected::equals).isPresent()) {
			return Optional.of(bookmark);
		}
		if (metadata.type().recipeRole() == RecipeIngredientRole.INPUT) {
			List<BookmarkRecipeSelection.Choice> choices = new ArrayList<>();
			for (var iterator = bookmarksList.listIterator(); iterator.hasNext();) {
				int entryIndex = iterator.nextIndex();
				IBookmark entry = iterator.next();
				var info = bookmarkGroups.getItemMetadata(entry);
				if (entry != bookmark && (!synchronize || metadata.recipeUid() == null ||
					info.groupId() != metadata.groupId() ||
					!java.util.Objects.equals(metadata.recipeUid(), info.recipeUid()) ||
					!java.util.Objects.equals(metadata.recipeTypeUid(), info.recipeTypeUid()) ||
					info.type() != metadata.type() || !info.permutations().equals(metadata.permutations()))
				) {
					continue;
				}
				choices.add(new BookmarkRecipeSelection.Choice(entryIndex, getSelectedKey(entry, info).orElse(selected), selected, info.factor()));
			}
			if (choices.stream().allMatch(choice -> java.util.Objects.equals(choice.before(), choice.after()))) {
				return Optional.of(bookmark);
			}
			if (!applyRecipeInputChoices(choices)) {
				return Optional.empty();
			}
			return bookmarksList.stream().filter(entry -> {
					var info = bookmarkGroups.getItemMetadata(entry);
					return info.groupId() == metadata.groupId() && java.util.Objects.equals(info.recipeUid(), metadata.recipeUid()) &&
						java.util.Objects.equals(info.recipeTypeUid(), metadata.recipeTypeUid()) && info.type() == metadata.type() &&
						getSelectedKey(entry, info).filter(selected::equals).isPresent();
				})
				.findFirst();
		}
		IBookmark replacement = createPermutationBookmark(bookmark, typed);
		return replaceBookmark(bookmark, replacement, metadata) ? Optional.of(replacement) : Optional.empty();
	}

	public boolean applyRecipeInputChoices(List<BookmarkRecipeSelection.Choice> choices) {
		if (ingredientManager == null || choices.stream().noneMatch(choice -> !java.util.Objects.equals(choice.before(), choice.after()))) {
			return false;
		}
		Map<IBookmark, List<BookmarkRecipeSelection.Choice>> bySource = new LinkedHashMap<>();
		for (var choice : choices) {
			if (choice.sourceIndex() < 0 || choice.sourceIndex() >= bookmarksList.size() || choice.before() == null || choice.after() == null || choice.amount() < 0) {
				return false;
			}
			IBookmark source = bookmarksList.get(choice.sourceIndex());
			var metadata = bookmarkGroups.getItemMetadata(source);
			if (metadata.type().recipeRole() != RecipeIngredientRole.INPUT ||
				!getSelectedKey(source, metadata).filter(choice.before()::equals).isPresent() ||
				(!choice.after().equals(choice.before()) && !metadata.permutations().contains(choice.after()))
			) {
				return false;
			}
			bySource.computeIfAbsent(source, ignored -> new ArrayList<>()).add(choice);
		}
		Map<IBookmark, BookmarkItemMetadata> replacements = new LinkedHashMap<>();
		for (var entry : bySource.entrySet()) {
			var metadata = bookmarkGroups.getItemMetadata(entry.getKey());
			long remaining = metadata.factor();
			for (var choice : entry.getValue()) {
				if (choice.amount() > remaining) {
					return false;
				}
				remaining -= choice.amount();
				var candidate = metadata.permutations().stream().filter(choice.after()::equals).findFirst().orElse(choice.after());
				ITypedIngredient<?> typed = candidate.typedIngredient();
				if (typed == null && choice.after().equals(choice.before())) {
					typed = entry.getKey().getElement().getTypedIngredient();
				}
				if (typed == null) {
					typed = resolvePermutation(candidate).orElse(null);
				}
				if (typed == null) {
					return false;
				}
				IBookmark replacement = createPermutationBookmark(entry.getKey(), ingredientManager.normalizeTypedIngredient(typed));
				if (!mergeInputChoice(replacements, replacement, metadata.withFactor(choice.amount()))) {
					return false;
				}
			}
			if (remaining > 0 && !mergeInputChoice(replacements, entry.getKey(), metadata.withFactor(remaining))) {
				return false;
			}
		}
		if (replacements.keySet().stream().anyMatch(bookmark -> bookmarksSet.contains(bookmark) && !bySource.containsKey(bookmark))) {
			return false;
		}
		if (isFavoritesChapter() && !updateFavoriteInputChoices(bySource)) {
			return false;
		}
		int insertAt = bySource.keySet().stream().mapToInt(bookmarksList::indexOf).min().orElseThrow();
		for (IBookmark source : bySource.keySet()) {
			removeBookmarkWithoutNotifying(source);
		}
		for (var entry : replacements.entrySet()) {
			bookmarksSet.add(entry.getKey());
			bookmarksList.add(insertAt++, entry.getKey());
			bookmarkGroups.setItemMetadata(entry.getKey(), entry.getValue());
		}
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	private boolean updateFavoriteInputChoices(Map<IBookmark, List<BookmarkRecipeSelection.Choice>> bySource) {
		Map<FavoriteRecipeStore.Entry, List<BookmarkRecipeSelection.Choice>> changes = new HashMap<>();
		for (var source : bySource.entrySet()) {
			getFavoriteBinding(source.getKey()).ifPresent(entry -> changes.computeIfAbsent(entry, ignored -> new ArrayList<>()).addAll(source.getValue()));
		}
		Map<BookmarkIngredientKey, FavoriteRecipeStore.Entry> updated = new HashMap<>();
		for (var change : changes.entrySet()) {
			var entry = change.getKey();
			var inputs = new LinkedHashMap<>(entry.inputs());
			for (var slot : entry.inputs().entrySet()) {
				var before = slot.getValue();
				for (var choice : change.getValue()) {
					if ((choice.inputSlot() == -1 || choice.inputSlot() == slot.getKey()) && choice.before().equals(before.selected())) {
						if (!before.permutations().contains(choice.after())) {
							return false;
						}
						inputs.put(slot.getKey(), new FavoriteRecipeStore.FavoriteSlotInput(choice.after(), before.permutations()));
						break;
					}
				}
			}
			updated.put(entry.target(), new FavoriteRecipeStore.Entry(entry.target(), entry.recipe(), inputs));
		}
		activeFavorites.replaceAll((row, entry) -> updated.getOrDefault(entry.target(), entry));
		return true;
	}

	private static boolean mergeInputChoice(Map<IBookmark, BookmarkItemMetadata> entries, IBookmark bookmark, BookmarkItemMetadata metadata) {
		var previous = entries.get(bookmark);
		if (previous != null) {
			if (!previous.withFactor(0).equals(metadata.withFactor(0))) {
				return false;
			}
			metadata = metadata.withFactor(mezz.jei.common.util.SaturatedMath.add(previous.factor(), metadata.factor()));
		}
		entries.put(bookmark, metadata);
		return true;
	}

	public boolean toggleBookmarkInputCatalyst(IBookmark bookmark) {
		int index = identityIndexOf(bookmark);
		if (index < 0) {
			return false;
		}
		bookmark = bookmarksList.get(index);
		if (bookmark instanceof RecipeBookmark<?, ?> recipeBookmark && recipeBookmark.getDisplayRole() != RecipeIngredientRole.INPUT) {
			return false;
		}
		BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
		BookmarkItemType type = metadata.type();
		BookmarkItemType toggledType;
		if (type == BookmarkItemType.INGREDIENT) {
			toggledType = BookmarkItemType.NONCONSUMABLE;
		} else if (type == BookmarkItemType.NONCONSUMABLE) {
			toggledType = BookmarkItemType.INGREDIENT;
		} else {
			return false;
		}
		if (metadata.recipeUid() == null) {
			return false;
		}
		bookmarkGroups.setItemMetadata(bookmark, metadata.withType(toggledType));
		rebuildBookmarksSet();
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	private Optional<ITypedIngredient<?>> resolvePermutation(BookmarkIngredientKey key) {
		return key.resolveIngredient(ingredientManager);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private IBookmark createPermutationBookmark(IBookmark bookmark, ITypedIngredient<?> typedIngredient) {
		if (bookmark instanceof RecipeBookmark<?, ?> recipeBookmark) {
			return new RecipeBookmark(
				recipeBookmark.getRecipeCategory(),
				recipeBookmark.getRecipe(),
				recipeBookmark.getRecipeUid(),
				typedIngredient,
				recipeBookmark.getDisplayRole(),
				recipeBookmark.getEqualityScope()
			);
		}
		int groupId = bookmarkGroups.getGroupId(bookmark);
		return createIngredientBookmark((ITypedIngredient) typedIngredient)
			.withEqualityScope(groupId == BookmarkGroupManager.DEFAULT_GROUP_ID ? null : groupId);
	}

	private <T> IngredientBookmark<T> createIngredientBookmark(ITypedIngredient<T> typedIngredient) {
		return IngredientBookmark.createPreservingAmount(typedIngredient, ingredientManager);
	}

	private boolean replaceBookmark(IBookmark bookmark, IBookmark replacement, BookmarkItemMetadata metadata) {
		// Use identity (==) lookup: with equal-but-distinct duplicate bookmarks in the list,
		// the equals-based indexOf can hit a different instance than the one under the mouse,
		// leaving the mouse-hit bookmark orphaned (in list but not in set) so later
		// toggleBookmarkInputCatalyst / cycle calls fail with NOT-IN-SET.
		int index = identityIndexOf(bookmark);
		if (index < 0) {
			return false;
		}
		// The list is the source of truth. set.add can fail (equals-duplicate) or the
		// bookmark's hashCode may have drifted, so never gate the replacement on set:
		// swap in the list and rebuild the set afterwards.
		bookmarksList.set(index, replacement);
		bookmarkGroups.removeItem(bookmark);
		bookmarkGroups.setItemMetadata(replacement, metadata);
		rebuildBookmarksSet();
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	private long getShiftedRecipeMultiplier(int groupId, ResourceLocation recipeUid, long shift) {
		boolean recipeInMiddle = bookmarkGroups.getRecipeChainDetails(groupId)
			.map(details -> details.middleRecipes().contains(recipeUid))
			.orElse(false);
		long minMultiplier = recipeInMiddle ? 1 : 0;
		long multiplier = Long.MAX_VALUE;
		for (IBookmark bookmark : bookmarksList) {
			BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
			if (groupId == metadata.groupId() &&
				recipeUid.equals(metadata.recipeUid()) &&
				metadata.type().isGraphMember() &&
				metadata.factor() > 0
			) {
				long currentMultiplier = Math.max(minMultiplier, metadata.multiplier());
				multiplier = Math.min(multiplier, shiftMultiplier(currentMultiplier, shift, minMultiplier));
			}
		}
		return multiplier == Long.MAX_VALUE ? 0 : multiplier;
	}

	private static long shiftMultiplier(long multiplier, long shift, long minMultiplier) {
		if (shift > 0 && multiplier > Integer.MAX_VALUE - shift) {
			return Integer.MAX_VALUE;
		}
		return Math.min(Integer.MAX_VALUE, Math.max(minMultiplier, multiplier + shift));
	}

	public void setGroupCraftingMode(int groupId, boolean craftingMode) {
		bookmarkGroups.setCraftingMode(groupId, craftingMode);
		notifyListenersOfChange();
		saveBookmarks();
	}

	public void setGroupViewMode(int groupId, BookmarkViewMode viewMode) {
		bookmarkGroups.setViewMode(groupId, viewMode);
		notifyListenersOfChange();
		saveBookmarks();
	}

	public void setGroupCollapsedRecipeIds(int groupId, Set<ResourceLocation> collapsedRecipeIds) {
		bookmarkGroups.setCollapsedRecipeIds(groupId, collapsedRecipeIds);
		notifyListenersOfChange();
		saveBookmarks();
	}

	public boolean toggleGroupCollapsedRecipeId(int groupId, ResourceLocation recipeUid) {
		Optional<BookmarkGroup> group = bookmarkGroups.getGroup(groupId);
		if (group.isEmpty()) {
			return false;
		}
		ResourceLocation collapsedRecipeId = bookmarkGroups.getRecipeChainDetails(groupId)
			.map(details -> details.recipeRelations().entrySet().stream()
				.filter(entry -> entry.getValue().contains(recipeUid))
				.map(Map.Entry::getKey)
				.findFirst()
				.orElse(recipeUid))
			.orElse(recipeUid);
		Set<ResourceLocation> collapsedRecipeIds = new HashSet<>(group.get().collapsedRecipeIds());
		boolean collapsed = !collapsedRecipeIds.contains(collapsedRecipeId);
		if (collapsed) {
			collapsedRecipeIds.add(collapsedRecipeId);
		} else {
			collapsedRecipeIds.remove(collapsedRecipeId);
		}
		boolean middleRecipe = bookmarkGroups.getRecipeChainDetails(groupId)
			.map(details -> details.middleRecipes().contains(collapsedRecipeId))
			.orElse(false);
		if (middleRecipe) {
			long fromMultiplier = collapsed ? 1 : 0;
			long toMultiplier = collapsed ? 0 : 1;
			for (IBookmark bookmark : bookmarksList) {
				BookmarkItemMetadata metadata = bookmarkGroups.getItemMetadata(bookmark);
				if (groupId == metadata.groupId() &&
					collapsedRecipeId.equals(metadata.recipeUid()) &&
					metadata.multiplier() == fromMultiplier
				) {
					bookmarkGroups.setItemMetadata(bookmark, metadata.withMultiplier(toMultiplier));
				}
			}
		}
		bookmarkGroups.setCollapsedRecipeIds(groupId, collapsedRecipeIds);
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public boolean toggleGroupViewMode(int groupId) {
		Optional<BookmarkGroup> group = bookmarkGroups.getGroup(groupId);
		if (group.isEmpty()) {
			return false;
		}
		bookmarkGroups.toggleViewMode(groupId);
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public boolean toggleGroupCollapsed(int groupId) {
		Optional<BookmarkGroup> group = bookmarkGroups.getGroup(groupId);
		if (group.isEmpty()) {
			return false;
		}
		bookmarkGroups.toggleCollapsed(groupId);
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public boolean removeGroup(int groupId) {
		List<IBookmark> removedBookmarks = bookmarksList.stream()
			.filter(bookmark -> groupId == bookmarkGroups.getGroupId(bookmark))
			.toList();
		if (!bookmarkGroups.removeGroup(groupId)) {
			return false;
		}
		for (IBookmark bookmark : removedBookmarks) {
			removeBookmarkWithoutNotifying(bookmark);
		}
		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public boolean moveGroupToBookmark(int groupId, IBookmark targetBookmark) {
		return moveGroupToBookmark(groupId, targetBookmark, 0);
	}

	public boolean moveGroupToEnd(int groupId) {
		if (BookmarkGroupManager.DEFAULT_GROUP_ID == groupId) {
			return false;
		}

		List<IBookmark> groupBookmarks = bookmarksList.stream()
			.filter(bookmark -> groupId == bookmarkGroups.getGroupId(bookmark))
			.toList();
		if (groupBookmarks.isEmpty()) {
			return false;
		}

		bookmarksList.removeAll(groupBookmarks);
		bookmarksList.addAll(groupBookmarks);

		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public boolean moveGroupToBookmark(int groupId, IBookmark targetBookmark, int offset) {
		if (BookmarkGroupManager.DEFAULT_GROUP_ID == groupId || identityIndexOf(targetBookmark) < 0) {
			return false;
		}

		List<IBookmark> groupBookmarks = bookmarksList.stream()
			.filter(bookmark -> groupId == bookmarkGroups.getGroupId(bookmark))
			.toList();
		if (groupBookmarks.isEmpty() || groupBookmarks.contains(targetBookmark)) {
			return false;
		}

		bookmarksList.removeAll(groupBookmarks);
		int targetIndex = bookmarksList.indexOf(targetBookmark);
		if (targetIndex < 0) {
			bookmarksList.addAll(groupBookmarks);
		} else {
			int insertionIndex = Math.max(0, Math.min(bookmarksList.size(), targetIndex + offset));
			bookmarksList.addAll(insertionIndex, groupBookmarks);
		}

		notifyListenersOfChange();
		saveBookmarks();
		return true;
	}

	public boolean isEmpty() {
		return bookmarksSet.isEmpty();
	}

	public long getChangeVersion() {
		return changeVersion;
	}

	@Override
	public void addSourceListChangedListener(SourceListChangedListener listener) {
		listeners.add(listener);
	}

	public void notifyListenersOfChange() {
		if (isFavoritesChapter()) {
			activeFavorites.keySet().retainAll(bookmarksSet);
			favoriteRecipes.setFavorites(bookmarksList.stream().map(activeFavorites::get).filter(Objects::nonNull).toList());
		}
		changeVersion++;
		bookmarkGroups.markRecipeChainDetailsDirty(bookmarksList);
		for (SourceListChangedListener listener : listeners) {
			listener.onSourceListChanged();
		}
	}

	private void saveBookmarks() {
		if (bookmarkConfig != null) {
			bookmarkConfig.saveBookmarks(
				recipeManager,
				focusFactory,
				guiHelper,
				ingredientManager,
				registryAccess,
				getBookmarks()
			);
		}
	}

	private static BookmarkItemMetadata createDefaultMetadata(IBookmark bookmark, int groupId) {
		if (bookmark instanceof RecipeBookmark<?, ?> recipeBookmark) {
			return recipeBookmark.createDefaultMetadata(groupId);
		}
		return BookmarkItemMetadata.defaultForGroup(groupId);
	}

	private record RecipeBlockKey(int groupId, ResourceLocation recipeTypeUid, ResourceLocation recipeUid) {
	}

	private record RecipeMergeKey(
		BookmarkItemType type,
		ResourceLocation recipeTypeUid,
		ResourceLocation recipeUid,
		Object ingredientKey
	) {
	}

	private record ItemMergeKey(Item item, @Nullable CompoundTag tag) {
	}
}
