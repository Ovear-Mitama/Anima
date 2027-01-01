package anima.client.world;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;

/**
 * 世界里的 <b>3D 图片</b>（billboard，面向相机，有透视、随距离缩放）。
 * 与 {@link WorldText3D} 使用同一套坐标：原点在图片中心，{@code widthPx × heightPx}
 * 是图片的像素尺寸，{@code worldScale} 表示 1 像素等于多少个方块（参考
 * {@link WorldText3D#DEFAULT_SCALE}）。
 */
public final class WorldImage3D {
	private WorldImage3D() {
	}

	public static boolean draw(MultiBufferSource buffers, Camera camera, ResourceLocation texture,
			double x, double y, double z, float widthPx, float heightPx, float worldScale,
			int color, float alphaMul, float rotationRad) {
		if (buffers == null || camera == null || texture == null || widthPx <= 0f || heightPx <= 0f
				|| worldScale <= 0f) {
			return false;
		}
		float alpha = Math.max(0f, Math.min(1f, alphaMul)) * (((color >>> 24) & 0xFF) / 255f);
		if (alpha <= 0.003f) {
			return false;
		}
		Vec3 cam = camera.getPosition();
		// 与 WorldText3D 相同的相机朝向 billboard 矩阵；y 取负 → 图片像素的 y 轴向下
		Matrix4f base = new Matrix4f()
			.translate((float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z))
			.rotate(camera.rotation())
			.scale(worldScale, -worldScale, worldScale);
		if (rotationRad != 0f) {
			base.rotateZ(rotationRad);
		}
		float hw = widthPx / 2f;
		float hh = heightPx / 2f;
		int a = Math.round(alpha * 255f);
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(texture));
		// 正反两个绕序都提交 → 无论该渲染类型是否开启背面剔除，从两边都能看见。
		quad(vc, base, hw, hh, r, g, b, a, false);
		quad(vc, base, hw, hh, r, g, b, a, true);
		return true;
	}

	private static void quad(VertexConsumer vc, Matrix4f m, float hw, float hh,
			int r, int g, int b, int a, boolean reversed) {
		if (!reversed) {
			vertex(vc, m, -hw, -hh, 0f, 0f, r, g, b, a);
			vertex(vc, m, -hw, hh, 0f, 1f, r, g, b, a);
			vertex(vc, m, hw, hh, 1f, 1f, r, g, b, a);
			vertex(vc, m, hw, -hh, 1f, 0f, r, g, b, a);
		} else {
			vertex(vc, m, -hw, -hh, 0f, 0f, r, g, b, a);
			vertex(vc, m, hw, -hh, 1f, 0f, r, g, b, a);
			vertex(vc, m, hw, hh, 1f, 1f, r, g, b, a);
			vertex(vc, m, -hw, hh, 0f, 1f, r, g, b, a);
		}
	}

	private static void vertex(VertexConsumer vc, Matrix4f m, float x, float y, float u, float v,
			int r, int g, int b, int a) {
		vc.addVertex(m, x, y, 0f)
			.setColor(r, g, b, a)
			.setUv(u, v)
			.setOverlay(OverlayTexture.NO_OVERLAY)
			.setLight(LightTexture.FULL_BRIGHT)
			.setNormal(0f, 0f, 1f);
	}
}
