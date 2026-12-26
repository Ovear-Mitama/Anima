package anima.neoforge;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddPackFindersEvent;

import anima.client.gui.EditorKeybinds;
import anima.client.world.WorldProjection;
import anima.demo.DemoHud;
import anima.engine.AnimationEngine;
import anima.platform.NeoForgePlatformHooks;
import anima.platform.PlatformHooks;

/** NeoForge entrypoint. Client-only: 该入口引用了 Minecraft 等客户端类，专用服务端不能构造。 */
@Mod(value = "anima", dist = Dist.CLIENT)
public class AnimaNeoForge {
	private final NeoForgePlatformHooks hooks = new NeoForgePlatformHooks();

	public AnimaNeoForge(IEventBus modBus) {
		AnimationEngine.get().init();

		PlatformHooks.set(hooks);

		modBus.addListener((AddPackFindersEvent event) -> hooks.onAddPackFinders(event));
		modBus.addListener((AddClientReloadListenersEvent event) -> hooks.onAddReloadListeners(event));
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> hooks.onClientTick(event));
		NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post event) -> DemoHud.extractRenderState(event.getGuiGraphics()));

		if (FMLEnvironment.getDist() == Dist.CLIENT) {
			// 编辑器按键（默认未指定，需在「按键控制」里自行绑定）；不开 Mod Menu 也能进编辑器
			modBus.addListener((RegisterKeyMappingsEvent event) -> {
				event.register(EditorKeybinds.OPEN_EDITOR);
				event.register(EditorKeybinds.PLAY_PAUSE);
			});
			PlatformHooks.get().addClientTickListener(EditorKeybinds::handle);
			// world-space drawing (e.g. the preview object placed inside the config world);
			// 26.2：世界空间自定义绘制改挂 SubmitCustomGeometryEvent（提供 SubmitNodeCollector）。
			// 它只实现 Event(不是 IModBusEvent),按 NeoForge 文档挂在主事件总线
			// NeoForge.EVENT_BUS 上,注册到 mod bus 会在构造时直接抛异常
			NeoForge.EVENT_BUS.addListener(
				(SubmitCustomGeometryEvent event) -> hooks.onSubmitCustomGeometry(event));
			// keep the world projection matrix up to date for WorldProjection (world→screen helpers)
			PlatformHooks.get().addWorldRenderListener((pose, buffers, camera, partialTick) ->
				WorldProjection.captureProjection(WorldProjection.projectionFrom(
					Minecraft.getInstance().gameRenderer.mainCamera())));
		}
	}
}
