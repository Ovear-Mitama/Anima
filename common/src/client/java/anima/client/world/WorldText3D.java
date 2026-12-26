package anima.client.world;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;

import com.mojang.blaze3d.vertex.PoseStack;

import org.joml.Matrix4f;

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
 * <p>
 * 26.2：{@code MultiBufferSource} / {@code Font.drawInBatch} 被移除，改为向
 * {@link SubmitNodeCollector#submitText} 提交文本节点（原版名字牌同款通道）。阴影顺序由
 * 原版文本渲染器内部保证，不再需要旧版「阴影 / 正文分两批判刷」的写法。
 *
 * <pre>{@code
 * // 在世界渲染回调里（平台入口已把 collector / camera 交给你）
 * WorldText3D.draw(collector, camera, "1234", x, y, z, 0xFFFFFFFF, WorldText3D.DEFAULT_SCALE, modifier);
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
	public static boolean draw(SubmitNodeCollector collector, Camera camera, String text,
			double x, double y, double z, int color, float worldScale, RenderModifier m) {
		float offX = m == null ? 0f : m.tx;
		float offY = m == null ? 0f : m.ty;
		float scaleMul = m == null ? 1f : m.sx;
		float alphaMul = m == null ? 1f : m.a;
		int rgb = m == null ? color : ((color >>> 24) << 24) | ((Math.round(clamp(m.r) * ((color >> 16) & 0xFF)) << 16)
			| (Math.round(clamp(m.g) * ((color >> 8) & 0xFF)) << 8) | Math.round(clamp(m.b) * (color & 0xFF)));
		return draw(collector, camera, text, x, y, z, rgb, worldScale, offX, offY, scaleMul, null, alphaMul);
	}

	/**
	 * 把 {@code text} 画在世界的 {@code (x, y, z)} 处（billboard，面向相机）。
	 *
	 * @param glyphs   可选的逐字变换（null = 整段一起画）
	 * @param offX/offY 整段的像素位移；{@code scaleMul} 额外的整体缩放
	 * @param alphaMul 整体透明度系数（与字形自身的 alpha 相乘）
	 * @return 是否真的画了东西
	 */
	public static boolean draw(SubmitNodeCollector collector, Camera camera, String text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul) {
		if (collector == null || camera == null || text == null || text.isEmpty() || worldScale <= 0f) {
			return false;
		}
		Font font = Minecraft.getInstance().font;
		Vec3 cam = camera.position();
		// 相机空间：世界坐标 - 相机位置，然后对齐相机朝向（与名字牌相同的姿态）
		// 整段缩放（scaleMul）作用在基础矩阵上：字与字的推进间距跟着一起缩放，和原版名字牌的
		// poseStack.scale 一致。若改成"按每个字各自中心"缩放，字会变小但间距不变（看起来像 "8 . 0"）。
		float s = Math.max(0.01f, scaleMul);
		Matrix4f base = new Matrix4f()
			.translate((float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z))
			.rotate(camera.rotation())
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

		// 26.2：逐字提交文本节点。阴影由原版文本渲染器在同一节点内先画（名字牌通道），
		// 跨节点按提交顺序渲染，旧版「分两批判刷防阴影压字」的问题不再存在。
		for (int i = 0; i < mats.length; i++) {
			if (mats[i] == null) continue;
			PoseStack pose = new PoseStack();
			pose.last().pose().set(mats[i]);
			collector.submitText(pose, -ws[i] / 2f, -GLYPH_HALF,
				FormattedCharSequence.forward(String.valueOf(text.charAt(i)), Style.EMPTY),
				true, Font.DisplayMode.POLYGON_OFFSET, LightCoordsUtil.FULL_BRIGHT, cols[i], 0, 0);
			drawn = true;
		}
		return drawn;
	}

	/**
	 * {@link Component} 版：逐字用 {@link FormattedCharSequence} 绘制，样式（粗体、颜色等）保留。
	 * 参数含义与 {@link #draw(SubmitNodeCollector, Camera, String, double, double, double, int, float, float, float, float, Glyph[], float)} 一致。
	 */
	public static boolean draw(SubmitNodeCollector collector, Camera camera, Component text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul) {
		return drawComponent(collector, camera, text, x, y, z, color, worldScale, offX, offY, scaleMul, glyphs, alphaMul,
			Font.DisplayMode.NORMAL);
	}

	/**
	 * {@link #draw(SubmitNodeCollector, Camera, Component, double, double, double, int, float, float, float, float, Glyph[], float)}
	 * 的「穿透」版：{@code seeThrough = true} 时用 see-through 文字渲染类型（不做深度测试），
	 * 所以不会被方块 / 实体遮挡，永远盖在世界之上（伤害跳字这类不想被生物挡住的东西用它）。
	 */
	public static boolean draw(SubmitNodeCollector collector, Camera camera, Component text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul, boolean seeThrough) {
		return drawComponent(collector, camera, text, x, y, z, color, worldScale, offX, offY, scaleMul, glyphs, alphaMul,
			seeThrough ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL);
	}

	private static boolean drawComponent(SubmitNodeCollector collector, Camera camera, Component text,
			double x, double y, double z, int color, float worldScale,
			float offX, float offY, float scaleMul, Glyph[] glyphs, float alphaMul, Font.DisplayMode mode) {
		if (collector == null || camera == null || text == null || worldScale <= 0f) {
			return false;
		}
		String raw = text.getString();
		if (raw.isEmpty()) {
			return false;
		}
		Font font = Minecraft.getInstance().font;
		Style style = text.getStyle();
		Vec3 cam = camera.position();
		// 相机空间：世界坐标 - 相机位置，然后对齐相机朝向（与名字牌相同的姿态）
		float s = Math.max(0.01f, scaleMul);
		Matrix4f base = new Matrix4f()
			.translate((float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z))
			.rotate(camera.rotation())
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

		// 只有穿透通道画阴影：常规通道是配套的"遮挡"补画，阴影已由穿透那遍画过。
		// 26.2 阴影顺序由原版文本节点内部保证，dropShadow 直接交给 submitText。
		boolean withShadow = mode == Font.DisplayMode.SEE_THROUGH;
		for (int i = 0; i < mats.length; i++) {
			if (mats[i] == null) continue;
			PoseStack pose = new PoseStack();
			pose.last().pose().set(mats[i]);
			collector.submitText(pose, -widths[i] / 2f, -GLYPH_HALF, chars[i], withShadow,
				mode, LightCoordsUtil.FULL_BRIGHT, cols[i], 0, 0);
			drawn = true;
		}
		return drawn;
	}

	private static float clamp(float v) {
		return Math.max(0f, Math.min(1f, v));
	}
}