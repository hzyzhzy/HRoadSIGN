import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 把 WorldVehicleRenderer.draw() 里那一句
 *     network.vehicles(time, center, r1, r2, callback)      // INVOKEINTERFACE
 * 改写成
 *     LupaiStopFilter.vehicles(network, time, center, r1, r2, callback)   // INVOKESTATIC
 *
 * 两者参数顺序一致，栈上多出来的 receiver 正好当静态方法的第一个参数，所以不需要任何
 * 栈操作、不需要局部变量、也不需要额外指令。
 *
 * 用字节码改写而不是 Mixin，是因为 TrafficNetwork / TrafficNetwork$Vehicles 都是包私有的：
 * 想拿到它们必须同包，而 Mixin 又把配置文件里 package 声明的整个包视作自己的地盘，
 * 同包就会撞上 "IllegalClassLoadError: ... is in a defined mixin package"。
 */
public final class PatchTraffic {

    private static final String TARGET_OWNER = "heishan/traffic/TrafficNetwork";
    private static final String TARGET_NAME = "vehicles";
    private static final String HOOK_OWNER = "heishan/traffic/LupaiStopFilter";
    private static final String HOOK_NAME = "vehicles";
    private static final String RECEIVER = "Lheishan/traffic/TrafficNetwork;";

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("用法: PatchTraffic <WorldVehicleRenderer.class>");
            System.exit(2);
        }
        Path path = Paths.get(args[0]);
        byte[] source = Files.readAllBytes(path);
        ClassReader reader = new ClassReader(source);
        ClassWriter writer = new ClassWriter(reader, 0);

        final int[] patches = {0};

        ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                                             String signature, String[] exceptions) {
                MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String methodName,
                                                String methodDescriptor, boolean isInterface) {
                        if ((opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE)
                                && TARGET_OWNER.equals(owner)
                                && TARGET_NAME.equals(methodName)) {
                            String hookDescriptor = "(" + RECEIVER + methodDescriptor.substring(1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK_OWNER, HOOK_NAME,
                                    hookDescriptor, false);
                            patches[0]++;
                        } else {
                            super.visitMethodInsn(opcode, owner, methodName, methodDescriptor, isInterface);
                        }
                    }
                };
            }
        };

        reader.accept(visitor, 0);
        if (patches[0] == 0) {
            System.err.println("没有找到 TrafficNetwork.vehicles 调用点，未修改");
            System.exit(3);
        }
        Files.write(path, writer.toByteArray());
        System.out.println("已改写 " + patches[0] + " 处调用点 -> " + HOOK_OWNER + "." + HOOK_NAME);
    }

    private PatchTraffic() {
    }
}
