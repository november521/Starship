package dev.starship.client;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import net.neoforged.fml.ModList;

/** Iris is optional. Resolve its public API once, then query per view (not per face). */
final class ShadowPass {
    private static final BooleanSupplier CHECK = find("isRenderingShadowPass");
    private static final BooleanSupplier ENABLED = find("isShaderPackInUse");
    private static boolean failed;

    private static BooleanSupplier find(String query) {
        if (!ModList.get().isLoaded("iris") && !ModList.get().isLoaded("oculus")) return () -> false;
        for (String name : new String[]{"net.irisshaders.iris.api.v0.IrisApi", "net.coderbot.iris.api.v0.IrisApi"}) {
            try {
                Class<?> type = Class.forName(name);
                Object api = type.getMethod("getInstance").invoke(null);
                Method shadow = type.getMethod(query);
                return () -> {
                    if (failed) return false;
                    try {
                        return Boolean.TRUE.equals(shadow.invoke(api));
                    } catch (ReflectiveOperationException e) {
                        failed = true;
                        LogUtils.getLogger().warn("Iris shadow pass query failed", e);
                        return false;
                    }
                };
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Older Iris versions used the coderbot namespace.
            }
        }
        LogUtils.getLogger().warn("No supported Iris shadow API found");
        return () -> false;
    }

    static boolean active() { return CHECK.getAsBoolean(); }
    static boolean shaders() { return ENABLED.getAsBoolean(); }

    private ShadowPass() {}
}
