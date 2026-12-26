package anima.platform;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * Callback invoked once per frame during the world render pass, so client code can draw things
 * in world space (the pose stack already contains the camera transform). Platform entrypoints
 * wire this to their own world-render event.
 * <p>
 * 26.2：{@code MultiBufferSource} 被移除，世界空间绘制改为向 {@link SubmitNodeCollector}
 * 提交渲染节点（文本 / 模型 / 自定义几何），由原版按阶段统一渲染。
 */
@FunctionalInterface
public interface WorldRenderHook {
	void render(PoseStack pose, SubmitNodeCollector collector, Camera camera, float partialTick);
}