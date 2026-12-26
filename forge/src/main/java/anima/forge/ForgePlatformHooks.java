package anima.forge;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.settings.IKeyConflictContext;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.AddPackFindersEvent;

import anima.manager.AnimatedTextureManager;
import anima.platform.PlatformHooks;
import anima.platform.WorldRenderHook;

public class ForgePlatformHooks extends PlatformHooks {
	private final List<Runnable> clientTicks = new CopyOnWriteArrayList<>();
	private final List<PreparableReloadListener> reloadListeners = new CopyOnWriteArrayList<>();
	private final List<WorldRenderHook> worldHooks = new CopyOnWriteArrayList<>();

	@Override
	public void addClientTickListener(Runnable runnable) {
		clientTicks.add(runnable);
	}

	@Override
	public void addWorldRenderListener(WorldRenderHook hook) {
		worldHooks.add(hook);
	}

	public void onRenderLevelStage(RenderLevelStageEvent event) {
		if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || worldHooks.isEmpty()) {
			return;
		}
		PoseStack pose = event.getPoseStack();
		MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
		float partialTick = Minecraft.getInstance().getFrameTime();
		for (WorldRenderHook hook : worldHooks) {
			hook.render(pose, buffers, event.getCamera(), partialTick);
		}
		buffers.endBatch();
	}

	@Override
	public void registerClientReloadListener(ResourceLocation id, PreparableReloadListener listener) {
		reloadListeners.add(listener);
	}

	private final java.util.Map<KeyMapping, IKeyConflictContext> savedKeyContexts = new java.util.HashMap<>();

	@Override
	public void allowMovementKeysInGui(boolean allow) {
		Minecraft mc = Minecraft.getInstance();
		KeyMapping[] keys = {
			mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft, mc.options.keyRight,
			mc.options.keyJump, mc.options.keyShift, mc.options.keySprint
		};
		if (allow) {
			savedKeyContexts.clear();
			for (KeyMapping km : keys) {
				savedKeyContexts.put(km, km.getKeyConflictContext());
				km.setKeyConflictContext(KeyConflictContext.UNIVERSAL);
			}
		} else if (!savedKeyContexts.isEmpty()) {
			savedKeyContexts.forEach(KeyMapping::setKeyConflictContext);
			savedKeyContexts.clear();
		}
	}

	public void onClientTick() {
		for (Runnable runnable : clientTicks) {
			runnable.run();
		}
	}

	public void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
		for (PreparableReloadListener listener : reloadListeners) {
			event.registerReloadListener(listener);
		}
	}

	public void onAddPackFinders(AddPackFindersEvent event) {
		if (event.getPackType() != PackType.CLIENT_RESOURCES) {
			return;
		}
		AnimatedTextureManager manager = AnimatedTextureManager.get();
		Pack pack = Pack.readMetaAndCreate(
			"anima:virtual",
			Component.translatable("anima.pack.title"),
			true,
			id -> manager.getVirtualPack(),
			PackType.CLIENT_RESOURCES,
			Pack.Position.TOP,
			PackSource.BUILT_IN);
		event.addRepositorySource(onLoad -> onLoad.accept(pack));
	}
}
