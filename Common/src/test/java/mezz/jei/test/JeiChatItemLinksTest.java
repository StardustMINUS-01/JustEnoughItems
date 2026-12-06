package mezz.jei.test;

import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.common.chat.JeiChatItemLinkHover;
import mezz.jei.common.chat.JeiChatItemLinks;
import mezz.jei.common.chat.JeiChatItemLinks.IngredientLink;
import mezz.jei.common.chat.JeiChatRecipeLinks;
import mezz.jei.common.chat.JeiChatRecipeLinks.RecipeLink;
import mezz.jei.common.chat.SharedChatIngredient;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class JeiChatItemLinksTest {
	@BeforeAll
	public static void setup() {
		SharedConstants.setVersion(DetectedVersion.BUILT_IN);
		Bootstrap.bootStrap();
	}

	@Test
	public void linkMarkersUseIngredientTypeAndUid() {
		// Setup: marker data for an item ingredient that can be resolved by the receiving client.
		IngredientLink ingredientLink = createItemLink("minecraft:diamond");
		String expectedLinkText = createExpectedLinkText(ingredientLink);

		// Operation: create a JEI link marker.
		String marker = createLinkMarker(ingredientLink);
		String linkText = getLinkText(marker);
		Optional<IngredientLink> parsedLink = JeiChatItemLinks.parseCommandArgument(linkText);

		// Assertions: raw ingredient type and UID are visible in the serialized chat text.
		assertEquals(expectedLinkText, linkText);
		assertTrue(linkText.contains(VanillaTypes.ITEM_STACK.getUid()));
		assertTrue(linkText.contains("minecraft:diamond"));
		assertTrue(parsedLink.isPresent());
		IngredientLink link = parsedLink.get();
		assertEquals(VanillaTypes.ITEM_STACK.getUid(), link.ingredientTypeUid());
		assertEquals("minecraft:diamond", link.ingredientUid());
	}

	@Test
	public void fluidLinkMarkersUseReadableTypeAndUid() {
		// Setup: marker data for a fluid ingredient that can be resolved by the receiving client.
		IngredientLink ingredientLink = new IngredientLink("fluid_stack", "minecraft:lava");
		String expectedLinkText = "v1:fluid_stack;minecraft:lava";

		// Operation: create a JEI link marker.
		String marker = createLinkMarker(ingredientLink);
		String linkText = getLinkText(marker);
		Optional<IngredientLink> parsedLink = JeiChatItemLinks.parseCommandArgument(linkText);

		// Assertions: the serialized chat text stays readable for clients without JEI.
		assertEquals("[JEI:" + expectedLinkText + "] ", marker);
		assertEquals(expectedLinkText, linkText);
		assertEquals(Optional.of(ingredientLink), parsedLink);
	}

	@Test
	public void validLinkMarkersAreDetected() {
		// Setup: a chat message with a complete JEI link marker.
		String marker = createLinkMarker("minecraft:diamond");
		String rawText = "Look at " + marker.trim();

		// Operation: check for JEI link markers.
		boolean hasLinkMarkers = JeiChatItemLinks.hasLinkMarkers(rawText);

		// Assertions: complete markers are handled by the platform chat handlers.
		assertTrue(hasLinkMarkers);
	}

	@Test
	public void itemIdLinkMarkersAreIgnored() {
		// Setup: a chat message with a raw item id instead of a complete JEI UID link.
		String rawText = "Look at [JEI:minecraft:diamond]";

		// Operation: check for JEI link markers.
		boolean hasLinkMarkers = JeiChatItemLinks.hasLinkMarkers(rawText);

		// Assertions: this feature has no legacy format, so only complete JEI UID links are accepted.
		assertFalse(hasLinkMarkers);
	}

	@Test
	public void lengthPrefixedLinkMarkersAreIgnored() {
		// Setup: a chat message with the older internal marker shape.
		String rawText = "Look at [JEI:v1:type(10)=item_stack;uid(17)=minecraft:diamond]";
		String linkText = getLinkText("[JEI:v1:type(10)=item_stack;uid(17)=minecraft:diamond] ");

		// Operation: check for JEI link markers.
		boolean hasLinkMarkers = JeiChatItemLinks.hasLinkMarkers(rawText);
		Optional<IngredientLink> parsedLink = JeiChatItemLinks.parseCommandArgument(linkText);

		// Assertions: this feature has no legacy format, so old marker shapes are not accepted.
		assertFalse(hasLinkMarkers);
		assertTrue(parsedLink.isEmpty());
	}

	@Test
	public void incompleteLinkMarkersAreIgnored() {
		// Setup: a chat message that mentions a JEI marker prefix but is not a complete link.
		String rawText = "This is not a link: [JEI:";

		// Operation: check for JEI link markers.
		boolean hasLinkMarkers = JeiChatItemLinks.hasLinkMarkers(rawText);

		// Assertions: incomplete markers should stay as normal chat text.
		assertFalse(hasLinkMarkers);
	}

	@Test
	public void linkMarkersAreParsedIntoClickableComponents() {
		// Setup: a chat message with normal text around a JEI link marker.
		String marker = createLinkMarker("minecraft:diamond");
		String rawText = "Look at " + marker.trim() + "!";

		// Operation: parse the raw chat text.
		Component parsed = JeiChatItemLinks.parse(rawText, JeiChatItemLinksTest::getItemName);
		Component link = parsed.getSiblings().get(1);

		// Assertions: the marker text is replaced by a locally-resolved clickable item-name component.
		assertEquals("Look at [Diamond]!", parsed.getString());
		ClickEvent clickEvent = link.getStyle().getClickEvent();
		assertNotNull(clickEvent);
		IngredientLink diamond = createItemLink("minecraft:diamond");
		assertEquals(ClickEvent.Action.RUN_COMMAND, clickEvent.getAction());
		assertEquals(JeiChatItemLinks.createShowRecipeCommand(diamond), clickEvent.getValue());

		HoverEvent hoverEvent = link.getStyle().getHoverEvent();
		assertNotNull(hoverEvent);
		Component hoverText = hoverEvent.getValue(HoverEvent.Action.SHOW_TEXT);
		assertNotNull(hoverText);
		assertEquals("Diamond", hoverText.getString());
	}

	@Test
	public void rawUidLinkMarkersCanContainReadableCharacters() {
		// Setup: a raw UID with spaces and symbols that are common in readable text.
		IngredientLink ingredientLink = new IngredientLink("test:ingredient", "uid with spaces ; and symbols");
		String marker = createLinkMarker(ingredientLink);
		String rawText = "Look at " + marker.trim() + "!";

		// Operation: parse the raw chat text.
		Component parsed = JeiChatItemLinks.parse(rawText, link -> {
			if (link.equals(ingredientLink)) {
				return Optional.of("Complex Ingredient");
			}
			return Optional.empty();
		});

		// Assertions: the full raw UID is recovered from the readable link marker.
		assertEquals("Look at [Complex Ingredient]!", parsed.getString());
	}

	@Test
	public void showRecipeCommandsParseIngredientLinks() {
		// Setup: a command generated for a JEI chat link.
		IngredientLink link = createItemLink("minecraft:diamond");
		String command = JeiChatItemLinks.createShowRecipeCommand(link);

		// Operation: parse the command back into an ingredient link.
		Optional<IngredientLink> parsedLink = JeiChatItemLinks.parseShowRecipeCommand(command);

		// Assertions: chat screen input handlers can recover the linked ingredient from the style command.
		assertEquals(Optional.of(link), parsedLink);
		assertTrue(command.startsWith("/"), "Minecraft 1.21.1 requires a slash for run_command click events");
		assertEquals(Optional.of(link), JeiChatItemLinks.parseShowRecipeCommand(command.substring(1)));
	}

	@Test
	public void nullHoveredStyleIsIgnored() {
		// Operation: check a missing hovered style, which can be passed by third-party GUI renderers.
		Optional<IngredientLink> parsedLink = JeiChatItemLinkHover.getIngredientLink(null);

		// Assertions: missing styles are not JEI links and should not crash hover rendering.
		assertTrue(parsedLink.isEmpty());
	}

	@Test
	public void nonJeiCommandsAreIgnored() {
		// Setup: a non-JEI command from a different clickable chat component.
		String command = "help";

		// Operation: try to parse it as a JEI chat link command.
		Optional<IngredientLink> parsedLink = JeiChatItemLinks.parseShowRecipeCommand(command);

		// Assertions: unrelated chat links should be left to vanilla handling.
		assertTrue(parsedLink.isEmpty());
	}

	@Test
	public void multipleLinkMarkersAreParsedInOrder() {
		// Setup: a chat message with more than one JEI link marker.
		String diamondMarker = createLinkMarker("minecraft:diamond").trim();
		String stickMarker = createLinkMarker("minecraft:stick").trim();
		String rawText = "Try " + diamondMarker + " or " + stickMarker + ".";

		// Operation: parse the raw chat text.
		Component parsed = JeiChatItemLinks.parse(rawText, JeiChatItemLinksTest::getItemName);
		Component firstLink = parsed.getSiblings().get(1);
		Component secondLink = parsed.getSiblings().get(3);

		// Assertions: each marker becomes a separate clickable component with its own item id.
		assertEquals("Try [Diamond] or [Stick].", parsed.getString());
		assertRunCommand(firstLink, "minecraft:diamond");
		assertRunCommand(secondLink, "minecraft:stick");

		String snapshot = createBookmarkGroupSnapshot();
		String groupMarker = JeiChatItemLinks.createBookmarkGroupLinkMarker(snapshot).trim();
		Component mixed = JeiChatItemLinks.parseChatMessage(
				Component.literal("[JEI-other] " + diamondMarker + " " + groupMarker + " " + stickMarker),
				JeiChatItemLinksTest::getItemName
			)
			.orElseThrow();
		assertEquals("[JEI-other] [Diamond] [Factory] [Stick]", mixed.getString());
		assertRunCommand(mixed.getSiblings().get(1), "minecraft:diamond");
		assertEquals(Optional.of(snapshot), JeiChatItemLinkHover.getBookmarkGroupSnapshot(mixed.getSiblings().get(3).getStyle()));
		assertRunCommand(mixed.getSiblings().get(5), "minecraft:stick");
	}

	@Test
	public void chatMessagesWithoutLinkMarkersAreNotParsed() {
		// Setup: a normal chat message with no JEI link markers.
		Component message = Component.literal("Nothing to see here.");

		// Operation: parse the chat message.
		Optional<Component> parsed = JeiChatItemLinks.parseChatMessage(message);

		// Assertions: platform chat handlers should leave the original message alone.
		assertTrue(parsed.isEmpty());
	}

	@Test
	public void chatMessagesWithLinkMarkersAreParsed() {
		// Setup: a chat message with a JEI link marker.
		String marker = createLinkMarker("minecraft:diamond");
		Component message = Component.literal("Look at " + marker.trim() + "!");

		// Operation: parse the chat message.
		Optional<Component> parsed = JeiChatItemLinks.parseChatMessage(message, JeiChatItemLinksTest::getItemName);

		// Assertions: platform chat handlers can replace the message with the parsed component.
		assertTrue(parsed.isPresent());
		Component parsedMessage = parsed.get();
		assertEquals("Look at [Diamond]!", parsedMessage.getString());
	}

	@Test
	public void bookmarkGroupMarkersBecomeClickableImportLinks() {
		String snapshot = createBookmarkGroupSnapshot();
		String marker = JeiChatItemLinks.createBookmarkGroupLinkMarker(snapshot);

		Component parsed = JeiChatItemLinks.parse("Shared " + marker.trim());
		Component link = parsed.getSiblings().get(1);

		assertEquals("Shared [Factory]", parsed.getString());
		ClickEvent clickEvent = link.getStyle().getClickEvent();
		assertNotNull(clickEvent);
		assertEquals(ClickEvent.Action.RUN_COMMAND, clickEvent.getAction());
		assertEquals(Optional.of(snapshot), JeiChatItemLinks.parseImportBookmarkGroupCommand(clickEvent.getValue()));
		assertEquals(Optional.of(snapshot), JeiChatItemLinkHover.getBookmarkGroupSnapshot(link.getStyle()));

		Component shared = roundTrip(JeiChatItemLinks.createBookmarkGroupLink(snapshot).orElseThrow());
		assertEquals("[Factory]", shared.getString());
		assertEquals(Optional.of(snapshot), JeiChatItemLinkHover.getBookmarkGroupSnapshot(shared.getStyle()));
		assertFalse(shared.getStyle().getHoverEvent().getValue(HoverEvent.Action.SHOW_TEXT).getString().contains(snapshot));
	}

	@ParameterizedTest
	@ValueSource(strings = {"Pickaxe", "[JEI:v1:item_stack;minecraft:diamond]"})
	public void recipeLinkRoundTrip(String title) {
		var recipe = new RecipeLink(ResourceLocation.parse("minecraft:crafting"), ResourceLocation.parse("test:pickaxe"));
		Component shared = roundTrip(JeiChatRecipeLinks.create(recipe, title));
		assertEquals("[" + title + "]", shared.getString());
		assertEquals(Optional.of(recipe), JeiChatRecipeLinks.parse(shared.getStyle()));
		assertEquals(title, shared.getStyle().getHoverEvent().getValue(HoverEvent.Action.SHOW_TEXT).getString());
		assertTrue(JeiChatItemLinks.parseChatMessage(Component.translatable("chat.type.text", Component.literal("Player"), shared)).isEmpty());
	}

	@ParameterizedTest
	@ValueSource(strings = {"jei_internal_show minecraft:crafting test:pickaxe", "jei_internal_recipe minecraft:crafting", "jei_internal_recipe minecraft:crafting ", "jei_internal_recipe minecraft:crafting test:Pickaxe", "jei_internal_recipe minecraft:crafting test:pickaxe extra"})
	public void rejectsInvalidRecipeLinks(String command) {
		Style style = Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
		assertTrue(JeiChatRecipeLinks.parse(style).isEmpty());
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void questDescriptionResolvesTheSelectedRecipeAndOptionalOutput(boolean includeOutput) {
		var output = includeOutput ? Optional.of(new IngredientLink("test:material", "with spaces")) : Optional.<IngredientLink>empty();
		for (String id : new String[]{"test:crafting/plate", "test:press/plate"}) {
			var link = new JeiChatRecipeLinks.ExactLink(new RecipeLink(ResourceLocation.parse("test:machines"), ResourceLocation.parse(id)), output);
			Component component = roundTrip(link.createComponent("Plate \"A\""));
			assertEquals("Plate \"A\"", component.getString());
			var click = component.getStyle().getClickEvent();
			assertEquals(ClickEvent.Action.RUN_COMMAND, click.getAction());
			String prefix = "/" + JeiChatItemLinks.SHOW_RECIPE_COMMAND + " ";
			assertTrue(click.getValue().startsWith(prefix));
			assertEquals(Optional.of(link), JeiChatRecipeLinks.parseExactArgument(click.getValue().substring(prefix.length())));
		}
	}

	private static Component roundTrip(Component message) {
		return Component.Serializer.fromJson(Component.Serializer.toJson(message, RegistryAccess.EMPTY), RegistryAccess.EMPTY);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	public void sharedStackRoundTrip(boolean fluid) {
		var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
		var patch = DataComponentPatch.builder()
			.set(DataComponents.CUSTOM_NAME, Component.literal("Shared sample"))
			.set(DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(17))
			.remove(DataComponents.RARITY)
			.build();
		var original = new SharedChatIngredient(fluid, ResourceLocation.parse(fluid ? "minecraft:water" : "minecraft:diamond"), 4321, patch);
		String snapshot = original.encode(registries).orElseThrow();
		var restored = SharedChatIngredient.decode(snapshot, registries).orElseThrow();
		assertEquals(original, restored);
		if (!fluid) {
			Component message = original.createLink(snapshot);
			Component received = Component.Serializer.fromJson(Component.Serializer.toJson(message, registries), registries);
			assertEquals("[Shared sample x4321]", received.getString());
			assertEquals(Optional.of(snapshot), SharedChatIngredient.getSnapshot(received.getStyle()));
			ItemStack stack = received.getStyle().getHoverEvent().getValue(HoverEvent.Action.SHOW_ITEM).getItemStack();
			assertEquals(99, stack.getCount());
			assertEquals(patch, stack.getComponentsPatch());
			assertTrue(JeiChatItemLinks.parseChatMessage(received).isEmpty());
			Component plain = received.copy().withStyle(style -> style.withClickEvent(null));
			assertTrue(SharedChatIngredient.getSnapshot(plain.getStyle()).isEmpty());
			assertEquals("[Shared sample x4321]", plain.getString());
		}
	}

	@Test
	public void rejectsOversizedStacks() {
		var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
		var patch = DataComponentPatch.builder().set(DataComponents.CUSTOM_NAME, Component.literal("x".repeat(20000))).build();
		var stack = new SharedChatIngredient(false, ResourceLocation.parse("minecraft:diamond"), 1, patch);
		assertTrue(stack.encode(registries).isEmpty());
		assertTrue(SharedChatIngredient.decode("x".repeat(SharedChatIngredient.MAX_LENGTH + 1), registries).isEmpty());
		assertTrue(SharedChatIngredient.decode("not base64", registries).isEmpty());
	}

	@Test
	public void malformedBookmarkGroupMarkersAreIgnored() {
		String rawText = "Shared [JEI-GROUP:not-base64]";

		assertFalse(JeiChatItemLinks.hasLinkMarkers(rawText));
		assertEquals(rawText, JeiChatItemLinks.parse(rawText).getString());
		assertTrue(JeiChatItemLinks.parseChatMessage(Component.literal(rawText)).isEmpty());
	}

	private static void assertRunCommand(Component component, String itemId) {
		ClickEvent clickEvent = component.getStyle().getClickEvent();
		assertNotNull(clickEvent);
		assertEquals(ClickEvent.Action.RUN_COMMAND, clickEvent.getAction());
		IngredientLink link = createItemLink(itemId);
		assertEquals(JeiChatItemLinks.createShowRecipeCommand(link), clickEvent.getValue());
	}

	private static Optional<String> getItemName(IngredientLink link) {
		if (link.equals(createItemLink("minecraft:diamond"))) {
			return Optional.of("Diamond");
		}
		if (link.equals(createItemLink("minecraft:stick"))) {
			return Optional.of("Stick");
		}
		return Optional.empty();
	}

	private static String createBookmarkGroupSnapshot() {
		String json = """
			{"version":2,"group":{"type":"group","id":"shared","title":"Factory","viewMode":"DEFAULT","crafting":true},"bookmarks":[{"type":"item"}]}
			""".trim();
		return Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	private static IngredientLink createItemLink(String itemId) {
		return new IngredientLink(VanillaTypes.ITEM_STACK.getUid(), itemId);
	}

	private static String createLinkMarker(String itemId) {
		IngredientLink link = createItemLink(itemId);
		return createLinkMarker(link);
	}

	private static String createLinkMarker(IngredientLink link) {
		String linkText = JeiChatItemLinks.createCommandArgument(link);
		return "[JEI:" + linkText + "] ";
	}

	private static String createExpectedLinkText(IngredientLink link) {
		String ingredientTypeUid = link.ingredientTypeUid();
		String ingredientUid = link.ingredientUid();
		return "v1:" +
			ingredientTypeUid +
			";" +
			ingredientUid;
	}

	private static String getLinkText(String marker) {
		return marker.substring("[JEI:".length(), marker.length() - "] ".length());
	}
}
