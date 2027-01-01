package anima.client.gui;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import anima.api.AnimaApi;
import anima.client.lang.L10n;

/** 按键入口 / 顶部「切换 mod」：先选择要编辑哪个模组的动画。 */
public class AnimationChooserScreen extends Screen {
	private final Screen parent;
	private final List<AnimaApi.ModAnimationSource> sources;

	public AnimationChooserScreen(Screen parent, List<AnimaApi.ModAnimationSource> sources) {
		super(Component.literal(L10n.tr("anima.ui.chooser.title")));
		this.parent = parent;
		this.sources = sources;
	}

	@Override
	protected void init() {
		clearWidgets();
		int cx = this.width / 2;
		int y = Math.max(20, this.height / 2 - 30);
		for (AnimaApi.ModAnimationSource src : sources) {
			this.addRenderableWidget(ThemeButton.of(cx - 100, y, 200, 18, Component.literal(src.name()), b -> {
				List<AnimaApi.ModAnimation> list = src.animations().get();
				if (list != null && !list.isEmpty()) {
					Minecraft mc = Minecraft.getInstance();
					mc.setScreen(new CompositeEditScreen(parent, mc.level != null, src.name(), list, 0));
				}
			}));
			y += 20;
		}
		this.addRenderableWidget(ThemeButton.of(cx - 50, Math.max(y + 6, this.height / 2 + 40), 100, 18,
			Component.translatable("gui.cancel"), b -> this.onClose()));
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, this.width, this.height, 0xD0101218);
		g.drawString(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, this.height / 2 - 46, 0xFFFFFFFF);
		if (sources.isEmpty()) {
			Component empty = Component.literal(L10n.tr("anima.ui.chooser.empty"));
			g.drawString(this.font, empty, this.width / 2 - this.font.width(empty) / 2, this.height / 2 - 22, 0xFFAAAAAA);
		}
		for (var child : this.children()) {
			if (child instanceof net.minecraft.client.gui.components.Renderable r) {
				r.render(g, mouseX, mouseY, partialTick);
			}
		}
	}

	@Override
	public void onClose() {
		Minecraft.getInstance().setScreen(parent);
	}
}
