package mezz.jei.forge.compat.ae2.patternencoding;

import mezz.jei.common.network.ClientPacketData;
import mezz.jei.common.network.PacketIdClient;
import mezz.jei.common.network.packets.PacketJei;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.client.Minecraft;
import java.util.concurrent.CompletableFuture;
import mezz.jei.gui.compat.ae2.PatternEncodingFeedback;
import mezz.jei.gui.compat.ae2.PatternEncodingFeedback.Entry;
import mezz.jei.gui.compat.ae2.PatternEncodingFeedback.Outcome;
import mezz.jei.gui.compat.ae2.PatternEncodingFeedback.RecipeKey;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;

public final class PacketPatternEncodingResult extends PacketJei {
	final Component message;
	final List<Entry> entries;

	private PacketPatternEncodingResult(Component message, List<Entry> entries) {
		this.message = message;
		this.entries = List.copyOf(entries);
	}

	public static PacketPatternEncodingResult invalidRecipes(List<JeiPatternEncodeEntryResult> failures) {
		return from(JeiBatchPatternEncodeResult.fromEntries(JeiPatternEncodeStopReason.NONE, failures));
	}

	static PacketPatternEncodingResult from(JeiBatchPatternEncodeResult result) {
		List<Entry> entries = new ArrayList<>(result.entries().size());
		for (var entry : result.entries()) {
			Outcome outcome = switch (entry.status()) {
				case ENCODED -> Outcome.ENCODED;
				case INVENTORY_FULL -> Outcome.INVENTORY_FULL;
				case FAILED_NO_BLANK_PATTERN, SKIPPED_EXISTING_PRIMARY_OUTPUT, SKIPPED_INVALID_CATALYST, SKIPPED_INVALID_RECIPE, SKIPPED_INVALID_PATTERN -> Outcome.FAILED;
				case NOT_PROCESSED -> Outcome.NONE;
			};
			entries.add(new Entry(new RecipeKey(entry.recipeTypeUid(), entry.recipeUid()), outcome));
		}
		String prefix = "jei.message.ae2.pattern_encoding.";
		List<Component> parts = new ArrayList<>();
		switch (result.stopReason()) {
			case NO_BLANK_PATTERN -> parts.add(Component.translatable(prefix + "no_blank"));
			case NO_INVENTORY_SPACE -> parts.add(Component.translatable(prefix + "inventory_full"));
			case NOT_PATTERN_ENCODING_TERMINAL -> parts.add(Component.translatable(prefix + "not_terminal"));
			case NONE -> {}
		}
		if (result.encodedCount() > 0) {
			parts.add(Component.translatable(prefix + "encoded", result.encodedCount()));
		}
		if (result.skippedExistingCount() > 0) {
			parts.add(result.entries().size() == 1
				? Component.translatableWithFallback(prefix + "existing_single", "This output already has a pattern")
				: Component.translatable(prefix + "existing", result.skippedExistingCount()));
		}
		if (result.skippedInvalidCount() > 0) {
			parts.add(Component.translatable(prefix + "invalid", result.skippedInvalidCount()));
		}
		var message = Component.empty();
		for (Component part : parts) {
			if (!message.getSiblings().isEmpty()) {
				message.append(Component.translatableWithFallback(prefix + "separator", ", "));
			}
			message.append(part);
		}
		return new PacketPatternEncodingResult(message, entries);
	}

	@Override
	public PacketIdClient getPacketId() {
		return PacketIdClient.PATTERN_ENCODING_RESULT;
	}

	@Override
	public void writePacketData(FriendlyByteBuf buf) {
		buf.writeComponent(message);
		buf.writeVarInt(entries.size());
		for (Entry entry : entries) {
			buf.writeResourceLocation(entry.recipe().type());
			buf.writeResourceLocation(entry.recipe().id());
			buf.writeEnum(entry.outcome());
		}
	}

	public static CompletableFuture<Void> readPacketData(ClientPacketData data) {
		var buf = data.buf();
		Component message = buf.readComponent();
		int count = buf.readVarInt();
		if (count < 0 || count > JeiPatternEncodeRequestWire.MAX_REQUESTS)
			throw new IllegalArgumentException("Invalid pattern result count: " + count);
		List<Entry> entries = new ArrayList<>(count);
		for (int i = 0; i < count; i++)
			entries.add(new Entry(new RecipeKey(buf.readResourceLocation(), buf.readResourceLocation()), buf.readEnum(Outcome.class)));
		return Minecraft.getInstance().submit(() -> PatternEncodingFeedback.INSTANCE.show(message, entries));
	}

	public void show() {
		PatternEncodingFeedback.INSTANCE.show(message, entries);
	}
}
