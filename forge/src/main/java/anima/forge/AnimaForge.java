package anima.forge;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;

import anima.engine.AnimationEngine;

@Mod("anima")
public class AnimaForge {
	public AnimaForge() {
		AnimationEngine.get().init();
		DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> AnimaForgeClient::new);
	}
}
