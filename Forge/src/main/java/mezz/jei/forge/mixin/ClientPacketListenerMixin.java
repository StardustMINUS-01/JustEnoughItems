package mezz.jei.forge.mixin;

import mezz.jei.common.chat.JeiChatItemLinks;
import mezz.jei.common.chat.JeiChatRecipeLinks;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraftforge.client.ClientCommandHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	// Forge 1.20.1 dispatches typed commands locally, but sends unsigned text clicks straight to the server.
	@Inject(
		method = {"sendUnsignedCommand(Ljava/lang/String;)Z", "m_246979_(Ljava/lang/String;)Z"},
		at = @At("HEAD"),
		cancellable = true,
		remap = false
	)
	private void jei$openExactRecipeLink(String command, CallbackInfoReturnable<Boolean> callback) {
		if (command.startsWith(JeiChatItemLinks.SHOW_RECIPE_COMMAND + " " + JeiChatRecipeLinks.EXACT_PREFIX)) {
			ClientCommandHandler.runCommand(command);
			callback.setReturnValue(true);
		}
	}
}
