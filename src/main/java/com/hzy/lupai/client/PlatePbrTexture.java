package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Copper plate albedo texture whose PBR maps are generated on first Oculus binding.
 * The loader is registered only for this exact class and looked up without linking Oculus at compile time.
 */
public final class PlatePbrTexture extends DynamicTexture {
    private static final Object REGISTRATION_LOCK = new Object();
    private static final AtomicBoolean FIRST_LOAD_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean FIRST_FAILURE_LOGGED = new AtomicBoolean();
    private static volatile boolean registrationAttempted;
    private static volatile Method acceptNormal;
    private static volatile Method acceptSpecular;

    private final long seed;

    public PlatePbrTexture(NativeImage base, long seed) {
        super(registerBeforeFirstUse(base));
        this.seed = seed;
    }

    private static NativeImage registerBeforeFirstUse(NativeImage base) {
        ensureRegistered();
        return base;
    }

    private static void ensureRegistered() {
        if (registrationAttempted) return;
        synchronized (REGISTRATION_LOCK) {
            if (registrationAttempted) return;
            registrationAttempted = true;
            try {
                Class<?> registryClass;
                try {
                    registryClass = Class.forName(
                            "net.irisshaders.iris.texture.pbr.loader.PBRTextureLoaderRegistry");
                } catch (ClassNotFoundException noOculus) {
                    return;
                }
                Class<?> loaderClass = Class.forName(
                        "net.irisshaders.iris.texture.pbr.loader.PBRTextureLoader");
                Class<?> consumerClass = Class.forName(
                        "net.irisshaders.iris.texture.pbr.loader.PBRTextureLoader$PBRTextureConsumer");
                Method normalMethod = consumerClass.getMethod("acceptNormalTexture", AbstractTexture.class);
                Method specularMethod = consumerClass.getMethod("acceptSpecularTexture", AbstractTexture.class);
                acceptNormal = normalMethod;
                acceptSpecular = specularMethod;

                InvocationHandler handler = (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        if ("toString".equals(method.getName())) return "PlatePbrTexturePBRLoader";
                        if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                        if ("equals".equals(method.getName())) return proxy == (args == null ? null : args[0]);
                        return null;
                    }
                    if ("load".equals(method.getName()) && args != null && args.length == 3
                            && args[0] instanceof PlatePbrTexture && args[2] != null) {
                        load((PlatePbrTexture) args[0], args[2]);
                    }
                    return null;
                };
                Object loader = Proxy.newProxyInstance(
                        loaderClass.getClassLoader(), new Class<?>[]{loaderClass}, handler);
                Object registry = registryClass.getField("INSTANCE").get(null);
                registryClass.getMethod("register", Class.class, loaderClass)
                        .invoke(registry, PlatePbrTexture.class, loader);
            } catch (Throwable t) {
                acceptNormal = null;
                acceptSpecular = null;
                Lupai.LOG.warn("[lupai] PlatePbrTexture PBR loader registration failed", t);
            }
        }
    }

    private static void load(PlatePbrTexture base, Object consumer) {
        NativeImage basePixels = base.getPixels();
        if (basePixels == null) {
            warnFailureOnce(base.seed, 0, 0, "base texture has no pixels", null);
            return;
        }
        int width = basePixels.getWidth();
        int height = basePixels.getHeight();

        NativeImage[] maps;
        try {
            maps = PlateFinish.maps(base.seed, width, height);
        } catch (Throwable t) {
            warnFailureOnce(base.seed, width, height, "PlateFinish.maps threw", t);
            return;
        }
        if (maps == null || maps.length != 2 || maps[0] == null || maps[1] == null) {
            if (maps != null) {
                for (NativeImage map : maps) {
                    if (map != null) closeQuietly(map);
                }
            }
            warnFailureOnce(base.seed, width, height,
                    "PlateFinish.maps did not return {normal, specular}", null);
            return;
        }

        NativeImage pendingNormal = maps[0];
        NativeImage pendingSpecular = maps[1];
        DynamicTexture normalTexture = null;
        DynamicTexture specularTexture = null;
        boolean normalCreated = false;
        boolean specularCreated = false;
        try {
            normalTexture = new DynamicTexture(pendingNormal);
            normalCreated = true;
            pendingNormal = null;
            specularTexture = new DynamicTexture(pendingSpecular);
            specularCreated = true;
            pendingSpecular = null;
        } catch (Throwable t) {
            if (normalCreated) closeQuietly(normalTexture);
            if (specularCreated) closeQuietly(specularTexture);
            if (pendingNormal != null) closeQuietly(pendingNormal);
            if (pendingSpecular != null) closeQuietly(pendingSpecular);
            warnFailureOnce(base.seed, width, height, "could not upload PBR maps", t);
            return;
        }

        Method acceptNormalMethod = acceptNormal;
        Method acceptSpecularMethod = acceptSpecular;
        if (acceptNormalMethod == null || acceptSpecularMethod == null) {
            closeOwned(normalTexture, specularTexture);
            warnFailureOnce(base.seed, width, height, "PBR consumer methods unavailable", null);
            return;
        }
        try {
            acceptNormalMethod.invoke(consumer, normalTexture);
            acceptSpecularMethod.invoke(consumer, specularTexture);
        } catch (Throwable t) {
            closeOwned(normalTexture, specularTexture);
            warnFailureOnce(base.seed, width, height, "PBR consumer rejected texture", t);
            // Let Oculus discard its partially filled consumer instead of caching a closed texture.
            throw new RuntimeException("PlatePbrTexture PBR handoff failed", t);
        }

        if (FIRST_LOAD_LOGGED.compareAndSet(false, true)) {
            Lupai.LOG.info("[lupai] PlatePbrTexture PBR loaded: normalId={} specId={} size={}x{} seed={}",
                    normalTexture.getId(), specularTexture.getId(), width, height, base.seed);
        }
    }

    private static void closeOwned(DynamicTexture normalTexture, DynamicTexture specularTexture) {
        if (normalTexture != null) closeQuietly(normalTexture);
        if (specularTexture != null) closeQuietly(specularTexture);
    }

    private static void closeQuietly(NativeImage image) {
        try {
            image.close();
        } catch (Throwable ignored) {
        }
    }

    private static void closeQuietly(DynamicTexture texture) {
        try {
            texture.close();
        } catch (Throwable ignored) {
        }
    }

    private static void warnFailureOnce(long seed, int width, int height, String reason, Throwable error) {
        if (!FIRST_FAILURE_LOGGED.compareAndSet(false, true)) return;
        Lupai.LOG.warn("[lupai] PlatePbrTexture PBR load failed: seed={} size={}x{} reason={} error={}",
                seed, width, height, reason, error == null ? "-" : error.toString());
    }
}
