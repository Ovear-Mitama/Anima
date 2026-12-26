package anima.platform;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;

/** Fabric implementation of {@link PlatformHooks}. */
public class FabricPlatformHooks extends PlatformHooks {
	private final java.util.List<WorldRenderHook> worldHooks = new java.util.concurrent.CopyOnWriteArrayList<>();
	private boolean worldEventRegistered;

	@Override
	public void addClientTickListener(Runnable runnable) {
		ClientTickEvents.END_CLIENT_TICK.register(client -> runnable.run());
	}

	@Override
	public void addWorldRenderListener(WorldRenderHook hook) {
		worldHooks.add(hook);
		if (!worldEventRegistered) {
			worldEventRegistered = true;
			// 26.4.1：AFTER_TRANSLUCENT_FEATURES 的上下文不再提供缓冲；
			// COLLECT_SUBMITS 的 LevelSubmitContext 提供 submitNodeCollector + poseStack
			LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
				Camera camera = context.gameRenderer().mainCamera();
				// 传游戏帧插值（tick 间 0..1）：否则回调里 getPosition(pt) 拿的是每 tick 的
				// 未插值位置，跟踪实体跳跃字会一卡一卡（20tps 步进）。
				float partialTick = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
				for (WorldRenderHook h : worldHooks) {
					h.render(context.poseStack(), context.submitNodeCollector(), camera, partialTick);
				}
			});
		}
	}

	@Override
	public void registerClientReloadListener(Identifier id, PreparableReloadListener listener) {
		ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new IdentifiableResourceReloadListener() {
			@Override
			public Identifier getFabricId() {
				return id;
			}

			// 26.1：reload 改为 (SharedState, Executor, PreparationBarrier, Executor) 四参形式
			@Override
			public CompletableFuture<Void> reload(SharedState state, Executor prepareExecutor,
					PreparationBarrier barrier, Executor applyExecutor) {
				return listener.reload(state, prepareExecutor, barrier, applyExecutor);
			}
		});
	}
}
