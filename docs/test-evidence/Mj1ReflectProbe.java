import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * MJ-1 离线验证：在**生产映射**的类上试我们写进 jar 的那些反射名字。
 * <p>
 * 用法（t21）：
 * <pre>
 *   javac -d out Mj1ReflectProbe.java
 *   java -cp out;<SRG 或 intermediary 的 minecraft jar> Mj1ReflectProbe
 * </pre>
 * 判据：三个名字（creative 数组 / setRotation / Camera.position）在对应映射下必须命中。
 * 只做 Class.forName(initialize=false) + getDeclaredField/getDeclaredMethod，不触发静态初始化。
 */
public final class Mj1ReflectProbe {

    private static int pass;
    private static int fail;

    public static void main(String[] args) {
        System.out.println("=== MJ-1 反射名验证（当前 classpath = " + System.getProperty("java.class.path") + "）");

        Class<?> tab = load("net.minecraft.world.item.CreativeModeTab");
        if (tab != null) {
            // 三种映射名里，命中的那个就是本 classpath 的真实名字
            probeField(tab, "创造标签数组", "TABS", "f_40748_", "field_7921");
        }

        Class<?> cam = load("net.minecraft.client.Camera");
        if (cam != null) {
            probeMethod(cam, "Camera.setRotation(FF)", "setRotation", "m_90572_", "method_19325");
            probeField(cam, "Camera.position", "position", "f_90552_", "field_18712");
        }

        System.out.println("=== 结果：命中 " + pass + " 项 / 未命中 " + fail + " 项");
        if (fail > 0) {
            System.out.println("=> FAIL");
            System.exit(1);
        }
        System.out.println("=> PASS");
    }

    private static Class<?> load(String name) {
        try {
            return Class.forName(name, false, Mj1ReflectProbe.class.getClassLoader());
        } catch (Throwable t) {
            System.out.println("  [skip] 本 classpath 没有 " + name + "（" + t.getClass().getSimpleName() + "）");
            return null;
        }
    }

    /** 三个候选名里至少命中一个即算通过，并打印命中的是哪个（以及是否 final）。 */
    private static void probeField(Class<?> owner, String what, String... names) {
        for (String n : names) {
            try {
                Field f = owner.getDeclaredField(n);
                boolean isFinal = java.lang.reflect.Modifier.isFinal(f.getModifiers());
                System.out.println("  [ok]   " + what + " -> " + n
                        + "  (final=" + isFinal + ", type=" + f.getType().getSimpleName() + ")");
                pass++;
                return;
            } catch (NoSuchFieldException ignored) {
                // 试下一个
            }
        }
        System.out.println("  [MISS] " + what + " -> 三个名字都没命中: " + String.join(" / ", names));
        fail++;
    }

    private static void probeMethod(Class<?> owner, String what, String... names) {
        for (String n : names) {
            try {
                Method m = owner.getDeclaredMethod(n, float.class, float.class);
                System.out.println("  [ok]   " + what + " -> " + n + "  (" + m + ")");
                pass++;
                return;
            } catch (NoSuchMethodException ignored) {
                // 试下一个
            }
        }
        System.out.println("  [MISS] " + what + " -> 三个名字都没命中: " + String.join(" / ", names));
        fail++;
    }
}
