package mezz.jei.forge.compat.ae2.patternencoding;

import mezz.jei.common.network.IPacketId;
import mezz.jei.common.network.PacketIdServer;
import mezz.jei.common.network.ServerPacketContext;
import mezz.jei.common.network.ServerPacketData;
import mezz.jei.common.network.packets.PacketJei;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class PacketEncodeRecipeChainPatterns extends PacketJei {
	private final List<JeiPatternEncodeRequestWire> requests;

	private final List<JeiPatternEncodeEntryResult> failures;

	public PacketEncodeRecipeChainPatterns(List<JeiPatternEncodeRequestWire> requests, List<JeiPatternEncodeEntryResult> failures) {
		if ((long) requests.size() + failures.size() > JeiPatternEncodeRequestWire.MAX_REQUESTS) {
			throw new IllegalArgumentException("Too many requests: " + requests.size());
		}
		this.requests = List.copyOf(requests);
		this.failures = List.copyOf(failures);
	}

	@Override
	public IPacketId getPacketId() {
		return PacketIdServer.ENCODE_RECIPE_CHAIN_PATTERNS;
	}

	@Override
	public void writePacketData(FriendlyByteBuf buf) {
		buf.writeVarInt(requests.size());
		for (JeiPatternEncodeRequestWire request : requests) {
			JeiPatternEncodeRequestWire.write(buf, request);
		}
		buf.writeVarInt(failures.size());
		for (var failure : failures) {
			buf.writeResourceLocation(failure.recipeTypeUid());
			buf.writeResourceLocation(failure.recipeUid());
		}
	}

	public static CompletableFuture<Void> readPacketData(ServerPacketData data) {
		FriendlyByteBuf buf = data.buf();
		int requestCount = buf.readVarInt();
		if (requestCount < 0 || requestCount > JeiPatternEncodeRequestWire.MAX_REQUESTS) {
			throw new IllegalArgumentException("Invalid request count: " + requestCount);
		}
		List<JeiPatternEncodeRequestWire> requests = new ArrayList<>(requestCount);
		for (int i = 0; i < requestCount; i++) {
			requests.add(JeiPatternEncodeRequestWire.read(buf));
		}
		boolean acceptsFeedback = buf.isReadable();
		int failed = acceptsFeedback ? buf.readVarInt() : 0;
		if (failed < 0 || failed > JeiPatternEncodeRequestWire.MAX_REQUESTS - requestCount)
			throw new IllegalArgumentException("Invalid failed pattern count: " + failed);
		List<JeiPatternEncodeEntryResult> failures = new ArrayList<>(failed);
		for (int i = 0; i < failed; i++)
			failures.add(new JeiPatternEncodeEntryResult(buf.readResourceLocation(), buf.readResourceLocation(), JeiPatternEncodeEntryStatus.SKIPPED_INVALID_RECIPE));
		ServerPacketContext context = data.context();
		ServerPlayer player = context.player();
		MinecraftServer server = player.server;
		return server.submit(() -> {
			JeiBatchPatternEncodeResult result = JeiRecipeChainPatternEncodingService.encodeRecipeChainPatterns(
				player,
				player.containerMenu,
				requests
			);
			if (acceptsFeedback) {
				var entries = new ArrayList<>(result.entries());
				entries.addAll(failures);
				context.connection().sendPacketToClient(PacketPatternEncodingResult.from(JeiBatchPatternEncodeResult.fromEntries(result.stopReason(), entries)), player);
			} else {
				player.sendSystemMessage(formatResult(result));
			}
		});
	}

	private static Component formatResult(JeiBatchPatternEncodeResult result) {
		if (result.stopReason() == JeiPatternEncodeStopReason.NONE) {
			return Component.translatable(
				"jei.message.ae2.pattern_encoding.result",
				result.encodedCount(),
				result.skippedExistingCount(),
				result.skippedInvalidCount()
			);
		}
		return Component.translatable(
			"jei.message.ae2.pattern_encoding.result_stopped",
			result.encodedCount(),
			result.skippedExistingCount(),
			result.skippedInvalidCount(),
			result.stopReason().name()
		);
	}
}
