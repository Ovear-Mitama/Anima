package anima.client.world;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

import anima.engine.RenderModifier;

/**
 * 真正的 3D 世界文本：在<b>世界渲染阶段</b>用世界坐标直接绘制（有透视、随距离缩放、会被方块
 * 遮挡），而不是把世界坐标投影到 2D HUD 上再画字。
 * <p>
 * 默认姿态与名字牌一致（{@code translate → cameraOrientation → scale(s, -s, s)}），所以文字
 * 始终正对相机但确实坐在世界里；每 1 GUI 像素 = {@code worldScale} 个方块。
 * <p>
 * 逐字动画（打字/下落/飘入…）通过传入 {@link Glyph} 数组实现：每个字有自己的位移 / 缩放 /
 * 绕字形中心旋转 / 透明度，和时间线编辑器里的表现一致。
 *
 * <pre>{@code
 * // 在世界渲染回调里（平台入口已把 buffers / camera 交给你）
 * WorldText3D.draw(buffers, camera, "1234", x, y, z, 0xFFFFFFFF, WorldText3D.DEFAULT_SCALE, modifier);
 * }</pre>
 */
public final class WorldText3D {
	private WorldText3D() {
	}

	/** 默认像素→方块比例：1 GUI 像素 = 0.025 方块（9px 高的字约 0.22 方块，与名字牌相当）。 */
	public static final float DEFAULT_SCALE = 0.025f;

	/** 一个小小的高度偏移，让文字以锚点为中心（字形框高 9px）。 */
	private static final float GLYPH_HALF = 4.5f;

	/** 单个字形的变换（GUI 像素位移 / 额外缩放 / 绕字形中心旋转 / 透明度）。 */
	public static final class Glyph {
		public float dx;
		public float dy;
		public float scale = 1f;
		public float rot; // 弧度
		public float alpha = 1f;
	}

	/** 一段文本的逐字度量：拆分好的逐字序列、每个字的宽度与总宽。 */
	private static Matrix4f viewMatrix(Camera camera, double x, double y, double z) {
		Vec3 cam = camera.getPosition();
		Vector3f pos = new Vector3f((float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z));
		Quaternionf viewRot = new Quaternionf().rotateY((float) Math.PI)
			.mul(new Quaternionf(camera.rotation()).conjugate());
		pos.rotate(viewRot);
		return new Matrix4f().translation(pos.x, pos.y, pos.z);
	}

	private record TextMetrics(FormattedCharSequence[] chars, float[] widths, float total) {
	}

	private record MetricKey(String text, Style style) {
	}

	/** 逐字度量缓存：同一段文本每帧都会被绘制多次，缓存后不必重复拆分与测量。 */
	private static final int METRIC_CACHE_SIZE = 512;
	private static final Map<MetricKey, TextMetrics> METRICS = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<MetricKey, TextMetrics> eldest) {
			return size() > METRIC_CACHE_SIZE;
		}
	};

	private static TextMetrics metricsFor(Font font, String text, Style style) {
		MetricKey key = new MetricKey(text, style);
		TextMetrics cached = METRICS.get(key);
		if (cached != null) {
			return cached;
		}
		int len = text.length();
		FormattedCharSequence[] chars = new FormattedCharSequence[len];
		float[] widths = new float[len];
		float total = 0f;
		for (int i = 0; i < len; i++) {
			chars[i] = FormattedCharSequence.forward(String.valueOf(text.charAt(i)), style);
			widths[i] = font.width(chars[i]);
			total += widths[i];
		}
		TextMetrics metrics = new TextMetrics(chars, widths, total);
		METRICS.put(key, metrics);
		return metrics;
	}

	/** 整段文本 + {@link RenderModifier}（位移 / 缩放 / 透明度 / 颜色）的便捷重载。 */
	public static boolean draw(MultiBufferSource buffers, Camera camera, String text,
			double x, double y, double z, int color, float worldScale, RenderModifier m) {
		float offX = m == null ? 0f : m.tx;
		float offY = m == null ? 0f : m.ty;
		float scaleMul = m == null ? 1f : m.sx;
		float alphaMul = m == null ? 1f : m.a;
		int rgb = m == null ? color : ((color >>> 24) << 24) | ((Math.round(clamp(m.r) * ((color >> 16) & 0xFF)) << 16)
			| (Math.round(clamp(m.g) * ((color >> 8) & 0xFF)) << 8) | Math.round(clamp(m.b) * (color & 0xFF)));
		return draw(buffers, camera, text, x, y, z, rgb, worldScale, offX, offY, scaleMul, null, alphaMul);
	}

	/**
	 * 把 {@code text} 画在世界的 {@code (x, y, z)} 处（billboard，面向相机）。
	 *
	 * @param glyphs   可选的逐字变换（null = 整段一起画）
	 * @param offX/offY 整段的像素位移；{@code scaleMul} 额外的整体缩放
	 * @param alphaMul 整体透明度系数（与字形自身的 alpha 相乘）
	 * @return 是否真的画了东西
	 */
	public static boolean draw(MultiBufferSource buffers, Camera camera, String text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul) {
		if (buffers == null || camera == null || text == null || text.isEmpty() || worldScale <= 0f) {
			return false;
		}
		Font font = Minecraft.getInstance().font;
		Vec3 cam = camera.getPosition();
		// 相机空间：世界坐标 - 相机位置，然后对齐相机朝向（与名字牌相同的姿态）
		// 整段缩放（scaleMul）作用在基础矩阵上：字与字的推进间距跟着一起缩放，和原版名字牌的
		// poseStack.scale 一致。若改成"按每个字各自中心"缩放，字会变小但间距不变（看起来像 "8 . 0"）。
		float s = Math.max(0.01f, scaleMul);
		Matrix4f base = viewMatrix(camera, x, y, z)
			.scale(worldScale * s, -worldScale * s, worldScale * s);
		int baseA = (color >>> 24) & 0xFF;
		int rgb = color & 0x00FFFFFF;
		boolean drawn = false;
		float cx = -font.width(text) / 2f; // 以锚点为中心
		Matrix4f[] mats = new Matrix4f[text.length()];
		int[] cols = new int[text.length()];
		float[] ws = new float[text.length()];
		for (int i = 0; i < text.length(); i++) {
			Glyph g = glyphs != null && i < glyphs.length ? glyphs[i] : null;
			String ch = String.valueOf(text.charAt(i));
			float w = font.width(ch);
			ws[i] = w;
			float a = clamp((g == null ? 1f : g.alpha) * alphaMul);
			if (a > 0.02f) {
				float dx = (g == null ? 0f : g.dx) + offX;
				float dy = (g == null ? 0f : g.dy) + offY;
				float sc = (g == null ? 1f : g.scale);
				Matrix4f m = new Matrix4f(base);
				// 先在「像素空间」里移到该字形的中心，再做旋转 / 缩放（顺序：先缩放后旋转）
				m.translate(cx + w / 2f + dx, dy, 0f);
				if (sc != 1f) {
					m.scale(sc, sc, 1f);
				}
				if (g != null && g.rot != 0f) {
					m.rotateZ(g.rot);
				}
				mats[i] = m;
				cols[i] = (Math.round(baseA * a) << 24) | rgb;
			}
			cx += w;
		}

		// 阴影与正文分两批提交：POLYGON_OFFSET 渲染类型同样带 sortOnUpload，同一批内会被按
		// 「到相机距离升序」重排 —— 阴影因 +1,+1 侧向偏移到相机略远，会被排到正文之后画而压在上方。
		// 分批判刷后跨批按提交顺序绘制，阴影必定先画，且不需要任何几何偏置。
		MultiBufferSource.BufferSource batch = buffers instanceof MultiBufferSource.BufferSource b ? b : null;
		boolean vanillaShadow = true;
		if (batch != null) {
			for (int i = 0; i < mats.length; i++) {
				if (mats[i] == null) continue;
				font.drawInBatch(String.valueOf(text.charAt(i)), -ws[i] / 2f + 1f, -GLYPH_HALF + 1f,
					shadowColor(cols[i]), false, mats[i], batch,
					Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
			}
			batch.endBatch();
			vanillaShadow = false;
		}
		for (int i = 0; i < mats.length; i++) {
			if (mats[i] == null) continue;
			font.drawInBatch(String.valueOf(text.charAt(i)), -ws[i] / 2f, -GLYPH_HALF, cols[i], vanillaShadow,
				mats[i], buffers, Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
			drawn = true;
		}
		return drawn;
	}

	/**
	 * {@link Component} 版：逐字用 {@link FormattedCharSequence} 绘制，样式（粗体、颜色等）保留。
	 * 参数含义与 {@link #draw(MultiBufferSource, Camera, String, double, double, double, int, float, float, float, float, Glyph[], float)} 一致。
	 */
	public static boolean draw(MultiBufferSource buffers, Camera camera, Component text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul) {
		return drawComponent(buffers, camera, text, x, y, z, color, worldScale, offX, offY, scaleMul, glyphs, alphaMul,
			Font.DisplayMode.NORMAL);
	}

	/**
	 * {@link #draw(MultiBufferSource, Camera, Component, double, double, double, int, float, float, float, float, Glyph[], float)}
	 * 的「穿透」版：{@code seeThrough = true} 时用 see-through 文字渲染类型（不做深度测试），
	 * 所以不会被方块 / 实体遮挡，永远盖在世界之上（伤害跳字这类不想被生物挡住的东西用它）。
	 */
	public static boolean draw(MultiBufferSource buffers, Camera camera, Component text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul, boolean seeThrough) {
		return drawComponent(buffers, camera, text, x, y, z, color, worldScale, offX, offY, scaleMul, glyphs, alphaMul,
			seeThrough ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL);
	}

	private static boolean drawComponent(MultiBufferSource buffers, Camera camera, Component text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul, Font.DisplayMode mode) {
		if (buffers == null || camera == null || text == null || worldScale <= 0f) {
			return false;
		}
		String raw = text.getString();
		if (raw.isEmpty()) {
			return false;
		}
		Font font = Minecraft.getInstance().font;
		Style style = text.getStyle();
		Vec3 cam = camera.getPosition();
		// 相机空间：世界坐标 - 相机位置，然后对齐相机朝向（与名字牌相同的姿态）
		float s = Math.max(0.01f, scaleMul);
		Matrix4f base = viewMatrix(camera, x, y, z)
			.scale(worldScale * s, -worldScale * s, worldScale * s);
		// 逐字宽度（含样式带来的加粗宽度）先量好，才能把整段居中。
		// 度量按「文本 + 样式」缓存，避免每帧为同一段文字重复拆分与测量。
		TextMetrics metrics = metricsFor(font, raw, style);
		FormattedCharSequence[] chars = metrics.chars();
		float[] widths = metrics.widths();
		float total = metrics.total();
		int baseA = (color >>> 24) & 0xFF;
		int rgb = color & 0x00FFFFFF;
		boolean drawn = false;
		Matrix4f[] mats = new Matrix4f[chars.length];
		int[] cols = new int[chars.length];
		float cx = -total / 2f; // 以锚点为中心
		for (int i = 0; i < chars.length; i++) {
			Glyph g = glyphs != null && i < glyphs.length ? glyphs[i] : null;
			float w = widths[i];
			float a = clamp((g == null ? 1f : g.alpha) * alphaMul);
			if (a > 0.02f) {
				float dx = (g == null ? 0f : g.dx) + offX;
				float dy = (g == null ? 0f : g.dy) + offY;
				float sc = (g == null ? 1f : g.scale);
				Matrix4f m = new Matrix4f(base);
				m.translate(cx + w / 2f + dx, dy, 0f);
				if (sc != 1f) {
					m.scale(sc, sc, 1f);
				}
				if (g != null && g.rot != 0f) {
					m.rotateZ(g.rot);
				}
				mats[i] = m;
				cols[i] = (Math.round(baseA * a) << 24) | rgb;
			}
			cx += w;
		}

		// 先画阴影、后画正文，并且<b>分两批提交</b>。原因：单通道（现代 UI / 字体包）字体用的
		// see-through 渲染类型带 sortOnUpload，会按「到相机距离升序」重排同一批内的片元；
		// 阴影因 +1,+1 的偏移在侧向 → 到相机略远 → 会被排到正文之后画，于是"阴影压到文字上面"。
		// 上传排序只作用于同一批，跨批按提交顺序绘制，所以刷一次缓冲即可保证阴影在正文之下，
		// 且不需要任何几何/深度偏置（不会有阴影偏移或消失的副作用）。
		MultiBufferSource.BufferSource batch = buffers instanceof MultiBufferSource.BufferSource b ? b : null;
		// 只有穿透通道画阴影：常规通道是配套的"遮挡"补画，阴影已由穿透那遍画过
		boolean withShadow = mode == Font.DisplayMode.SEE_THROUGH;
		if (withShadow && batch != null) {
			for (int i = 0; i < mats.length; i++) {
				if (mats[i] == null) continue;
				font.drawInBatch(chars[i], -widths[i] / 2f + 1f, -GLYPH_HALF + 1f, shadowColor(cols[i]), false,
					mats[i], batch, mode, 0, LightTexture.FULL_BRIGHT);
			}
			batch.endBatch();
			withShadow = false; // 已分批画好
		}
		// 正文；拿不到 BufferSource（无法分批判刷）时退回原版内置 dropShadow，尽力而为
		boolean vanillaShadow = withShadow;
		for (int i = 0; i < mats.length; i++) {
			if (mats[i] == null) continue;
			font.drawInBatch(chars[i], -widths[i] / 2f, -GLYPH_HALF, cols[i], vanillaShadow,
				mats[i], buffers, mode, 0, LightTexture.FULL_BRIGHT);
			drawn = true;
		}
		return drawn;
	}

	/** 阴影色：与原版 dropShadow 完全一致（RGB 各取 1/4，alpha 不变）。 */
	private static int shadowColor(int argb) {
		return (argb & 0xFF000000) | ((argb & 0xFCFCFC) >> 2);
	}

	private static float clamp(float v) {
		return Math.max(0f, Math.min(1f, v));
	}
}
