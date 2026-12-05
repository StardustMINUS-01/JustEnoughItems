package mezz.jei.gui.recipes.filtering;

import mezz.jei.gui.input.GuiTextFieldFilter;
import mezz.jei.common.config.IClientConfig;
import mezz.jei.gui.input.focus.GuiKeyboardFocus;
import mezz.jei.gui.search.ISearchCompletionProvider;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

public final class RecipeSearchTextField extends GuiTextFieldFilter {
	private static final int PLACEHOLDER_COLOR = 0xFF666666;
	private final Component placeholder;

	public RecipeSearchTextField(IClientConfig clientConfig, GuiKeyboardFocus keyboardFocus, ISearchCompletionProvider completions, BooleanSupplier noResults) {
		super(noResults, clientConfig, completions, keyboardFocus, Component.translatable("gui.jei.recipe_filter.search"), true);
		this.placeholder = getMessage();
		setTextColor(0xFFFFFFFF);
	}

	@Override
	public void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
		drawBackground(guiGraphics);
		if (getValue().isEmpty() && !isFocused()) {
			guiGraphics.drawString(
				Minecraft.getInstance().font,
				placeholder,
				getX(),
				getY(),
				PLACEHOLDER_COLOR,
				true
			);
			return;
		}
		drawForeground(guiGraphics, mouseX, mouseY, partialTicks);
	}
}
