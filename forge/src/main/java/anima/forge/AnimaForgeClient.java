package anima.forge;

import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import anima.client.gui.EditorKeybinds;
import anima.demo.DemoHud;
import anima.manager.AnimatedTextureManager;
import anima.manager.AnimationJsonLoader;
import anima.forge.ForgePlatformHooks;
import anima.platform.PlatformHooks;

public class AnimaForgeClient {
	public AnimaForgeClient() {
		ForgePlatformHooks hooks = new ForgePlatformHooks();
		PlatformHooks.set(hooks);

		AnimatedTextureManager manager = AnimatedTextureManager.get();
		PlatformHooks.get().addClientTickListener(() -> manager.tickClient(AnimatedTextureManager.clientTickDeltaMs()));
		PlatformHooks.get().addClientTickListener(EditorKeybinds::handle);
		PlatformHooks.get().registerClientReloadListener(anima.Anima.id("animation_definitions"),
			new AnimationJsonLoader(manager));

		PlatformHooks.get().addWorldRenderListener((pose, buffers, camera, partialTick) ->
			anima.client.world.WorldProjection.captureProjection(
				com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix()));

		var modBus = FMLJavaModLoadingContext.get().getModEventBus();
		modBus.addListener((AddPackFindersEvent event) -> hooks.onAddPackFinders(event));
		modBus.addListener((RegisterClientReloadListenersEvent event) -> hooks.onRegisterReloadListeners(event));
		modBus.addListener((RegisterKeyMappingsEvent event) -> {
			event.register(EditorKeybinds.OPEN_EDITOR);
			event.register(EditorKeybinds.PLAY_PAUSE);
		});

		MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
			if (event.phase == TickEvent.Phase.END) {
				hooks.onClientTick();
			}
		});
		MinecraftForge.EVENT_BUS.addListener((RenderGuiEvent.Post event) -> {
			DemoHud.render(event.getGuiGraphics());
		});
		MinecraftForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> hooks.onRenderLevelStage(event));
	}
}
