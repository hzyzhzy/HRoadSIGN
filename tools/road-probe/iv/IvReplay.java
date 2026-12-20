import org.objectweb.asm.*;
import org.objectweb.asm.commons.MethodRemapper;
import org.objectweb.asm.commons.Remapper;

import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.util.*;
import static org.objectweb.asm.Opcodes.*;

/** 在独立 JVM 中把已核对的 4 个 IV 方法绑定到内存世界。不写外部 jar、不装代理、不启动 Forge。 */
final class IvReplay {
    private static final String WRAPPER="mcinterface1201/WrapperWorld";
    private static final Set<String> METHODS=Set.of("convert","convertWithOffset","updateBoundingBoxCollisions","checkForCollisions");
    private static final Map<String,String> TYPES=Map.of(
            "net/minecraft/world/level/Level","IvWorld$Level",
            "net/minecraft/world/level/BlockGetter","IvWorld$Level",
            "net/minecraft/world/level/block/state/BlockState","IvWorld$State",
            "net/minecraft/tags/BlockTags","IvWorld$Tags",
            "net/minecraft/tags/TagKey","java/lang/Object");
    private static final Map<String,String> NAMES=Map.ofEntries(
            Map.entry("f_82288_","minX"),Map.entry("f_82289_","minY"),Map.entry("f_82290_","minZ"),
            Map.entry("f_82291_","maxX"),Map.entry("f_82292_","maxY"),Map.entry("f_82293_","maxZ"),
            Map.entry("f_13035_","LEAVES"),Map.entry("f_82689_","AND"),Map.entry("m_83064_","create"),
            Map.entry("m_274561_","containing"),Map.entry("m_46859_","isEmptyBlock"),Map.entry("m_8055_","getBlockState"),
            Map.entry("m_60812_","getCollisionShape"),Map.entry("m_83216_","move"),Map.entry("m_83281_","isEmpty"),
            Map.entry("m_83157_","joinIsNotEmpty"),Map.entry("m_204336_","is"),Map.entry("m_83299_","toAabbs"),
            Map.entry("m_278721_","liquid"),Map.entry("m_83144_","block"),Map.entry("m_83215_","bounds"),
            Map.entry("m_82338_","move"),Map.entry("m_46749_","isLoaded"),Map.entry("m_82381_","intersects"),Map.entry("m_46961_","destroyBlock"));

    static IvWorld create(boolean fix) throws Exception {
        String target=fix?"IvAdjusted":"IvOriginal";
        ClassWriter out=new ClassWriter(ClassWriter.COMPUTE_MAXS);
        out.visit(V17,ACC_FINAL|ACC_SUPER,target,null,"IvWorld",null);
        MethodVisitor init=out.visitMethod(ACC_PUBLIC,"<init>","()V",null,null);
        init.visitCode();init.visitVarInsn(ALOAD,0);
        init.visitMethodInsn(INVOKESPECIAL,"IvWorld","<init>","()V",false);
        init.visitInsn(RETURN);init.visitMaxs(0,0);init.visitEnd();
        var names=new Remapper(){
            @Override public String map(String name){return WRAPPER.equals(name)?target:TYPES.getOrDefault(name,name);}
            @Override public String mapMethodName(String owner,String name,String desc){return NAMES.getOrDefault(name,name);}
            @Override public String mapFieldName(String owner,String name,String desc){return NAMES.getOrDefault(name,name);}
        };
        Set<String> loaded=new HashSet<>();
        try(InputStream in=IvReplay.class.getResourceAsStream("/"+WRAPPER+".class")){
            new ClassReader(Objects.requireNonNull(in)).accept(new ClassVisitor(ASM9){
                @Override public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] exceptions){
                    if(!METHODS.contains(name))return null;
                    if(!loaded.add(name))throw new IllegalStateException("未核对的重载："+name);
                    MethodVisitor delegate=out.visitMethod(access,name,names.mapMethodDesc(desc),null,null);
                    if(fix && name.equals("updateBoundingBoxCollisions"))delegate=new ContactSite(delegate,true);
                    if(fix && name.equals("checkForCollisions"))delegate=new ContactSite(delegate,false);
                    return new MethodRemapper(delegate,names);
                }
            },ClassReader.SKIP_DEBUG|ClassReader.EXPAND_FRAMES);
        }
        RoadProbe.check(loaded.equals(METHODS),"IV 方法不全");out.visitEnd();
        return (IvWorld)MethodHandles.lookup().defineClass(out.toByteArray()).getDeclaredConstructor().newInstance();
    }

    // 实验副本仅替换两个调用点。按方法返回值识别局部变量，避免依赖槽号；签名不符直接停止。
    private static final class ContactSite extends MethodVisitor {
        private final boolean depth;
        private int query=-1,state=-1,sites=0;
        private String source="";
        ContactSite(MethodVisitor sink,boolean depth){super(ASM9,sink);this.depth=depth;}
        @Override public void visitVarInsn(int opcode,int slot){
            if(opcode==ASTORE){
                if(source.equals("convert"))query=slot;
                if(source.equals("getBlockState"))state=slot;
            }
            source="";
            super.visitVarInsn(opcode,slot);
        }
        @Override public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
            source=name;
            if(depth && owner.equals("net/minecraft/world/phys/shapes/VoxelShape") && name.equals("toAabbs") && desc.equals("()Ljava/util/List;")){
                RoadProbe.check(query>=0 && state>=0,"IV 查询框或状态变量缺失");
                mv.visitVarInsn(ALOAD,query);
                mv.visitVarInsn(ALOAD,state);
                mv.visitMethodInsn(INVOKEVIRTUAL,"IvWorld$State","road","()Z",false);
                mv.visitMethodInsn(INVOKESTATIC,"RoadContacts","boxes","(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/AABB;Z)Ljava/util/List;",false);
                sites++;return;
            }
            if(!depth && owner.equals("java/util/Set") && name.equals("contains") && desc.equals("(Ljava/lang/Object;)Z")){
                mv.visitVarInsn(ALOAD,0);
                mv.visitFieldInsn(GETFIELD,"IvWorld","world","LIvWorld$Level;");
                mv.visitMethodInsn(INVOKESTATIC,"IvWorld","cachedAir","(Ljava/util/Set;Ljava/lang/Object;LIvWorld$Level;)Z",false);
                sites++;return;
            }
            super.visitMethodInsn(opcode,owner,name,desc,itf);
        }
        @Override public void visitEnd(){
            RoadProbe.check(sites==1,"IV 调用点数量错误："+sites);
            super.visitEnd();
        }
    }
}
