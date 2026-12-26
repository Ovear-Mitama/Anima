package anima.client.gui;

import java.nio.FloatBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.sdl.SDLMouse;
import org.lwjgl.sdl.SDL_Rect;
import org.lwjgl.sdl.SDLVideo;

import net.minecraft.client.Minecraft;

/**
 * 值拖拽时的「鼠标环绕」（模仿 Unity）：把数值往同一方向拖到操作系统屏幕边缘后，光标会被瞬移到
 * 对面边缘，于是可以继续朝同一方向拖，不必松手再往回拖一次。
 * <p>
 * 边界取的是<b>系统屏幕</b>的显示器工作区（已排除任务栏），不是 Minecraft 窗口 —— 所以即使游戏
 * 是窗口模式运行，也能一直拖到整个屏幕的最左 / 最右。
 * <p>
 * 26.3：原版从 GLFW 迁移到 SDL3，这里改用 LWJGL 的 SDL 绑定
 * （SDL_GetGlobalMouseState / SDL_GetDisplayUsableBounds / SDL_WarpMouseInWindow）。
 */
final class DragCursor {
	private DragCursor() {
	}

	/**
	 * 若光标已经贴住系统屏幕的左 / 右边缘，就把它环绕到对面边缘。
	 * <p>
	 * 只处理水平方向：数值拖拽只用到横向位移，纵向环绕只会让光标位置变得难以预料。
	 *
	 * @return 调用方需要叠加到「拖拽起点 X」上的 GUI 像素修正量（没有环绕时返回 0）。
	 *         加上它之后 {@code 光标X - 拖拽起点X} 保持不变，因此数值不会因为瞬移而跳变。
	 */
	static double wrapAtScreenEdge() {
		Minecraft mc = Minecraft.getInstance();
		long win = mc.getWindow().handle();
		if (win == 0L) {
			return 0;
		}
		int display = SDLVideo.SDL_GetPrimaryDisplay();
		if (display == 0) {
			return 0;
		}
		SDL_Rect work = SDL_Rect.calloc();
		FloatBuffer cx = BufferUtils.createFloatBuffer(1);
		FloatBuffer cy = BufferUtils.createFloatBuffer(1);
		try {
			if (!SDLVideo.SDL_GetDisplayUsableBounds(display, work) || work.w() <= 4) {
				return 0;
			}
			// SDL_GetGlobalMouseState 直接给屏幕坐标，不必再换算窗口位置
			SDLMouse.SDL_GetGlobalMouseState(cx, cy);
			double screenX = cx.get(0);
			double screenY = cy.get(0);
			double left = work.x() + 1;
			double right = work.x() + work.w() - 2;
			double nx;
			if (screenX <= left) {
				nx = right;
			} else if (screenX >= right) {
				nx = left;
			} else {
				return 0;
			}
			// SDL_WarpMouseInWindow 要的是窗口内坐标：减去窗口在屏幕上的位置
			double winX = mc.getWindow().getX();
			double winY = mc.getWindow().getY();
			SDLMouse.SDL_WarpMouseInWindow(win, (float) (nx - winX), (float) (screenY - winY));
			// 屏幕坐标 → GUI 坐标的换算，与原版 MouseHandler 一致
			double factor = mc.getWindow().getGuiScaledWidth()
				/ (double) Math.max(1, mc.getWindow().getScreenWidth());
			return (nx - screenX) * factor;
		} finally {
			work.free();
		}
	}
}