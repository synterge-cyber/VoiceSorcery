package dev.voicesorcery.client.render.vfx;

import java.lang.reflect.Method;
import java.util.Optional;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Optional, reflection-only Iris detection. Iris is never a compile-time or
 * runtime hard dependency; missing classes, missing methods, or reflection
 * failures all resolve to {@code false} so the vanilla custom pipeline stays
 * active.
 */
public final class IrisCompat {
	private static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");
	private static boolean resolved;
	private static Method apiGetInstance;
	private static Method apiIsShaderPackInUse;
	private static Method irisGetCurrentPack;

	private IrisCompat() {
	}

	public static boolean isShaderPackActive() {
		if (!IRIS_LOADED) {
			return false;
		}
		try {
			if (!resolved) {
				resolve();
			}
			if (apiIsShaderPackInUse != null) {
				Object target = null;
				if (apiGetInstance != null) {
					target = apiGetInstance.invoke(null);
				}
				Object result = target == null
						? apiIsShaderPackInUse.invoke(null)
						: apiIsShaderPackInUse.invoke(target);
				if (result instanceof Boolean active) {
					return active;
				}
			}
			if (irisGetCurrentPack != null) {
				Object result = irisGetCurrentPack.invoke(null);
				if (result instanceof Optional<?> pack) {
					return pack.isPresent();
				}
				if (result != null) {
					return true;
				}
			}
		} catch (Throwable ignored) {
			return false;
		}
		return false;
	}

	private static void resolve() {
		resolved = true;
		apiGetInstance = null;
		apiIsShaderPackInUse = null;
		irisGetCurrentPack = null;
		try {
			Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			try {
				apiGetInstance = apiClass.getMethod("getInstance");
			} catch (ReflectiveOperationException ignored) {
				apiGetInstance = null;
			}
			apiIsShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
			return;
		} catch (Throwable ignored) {
			// Fall through to the internal Iris entry point.
		}
		try {
			Class<?> irisClass = Class.forName("net.irisshaders.iris.Iris");
			irisGetCurrentPack = irisClass.getMethod("getCurrentPack");
		} catch (Throwable ignored) {
			// No compatible Iris API found.
		}
	}
}
