package local;

import org.objectweb.asm.*;

public class ClassTransformer {

    public static byte[] transformWindow(byte[] classBytes) {
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES) {
                @Override
                protected String getCommonSuperClass(String type1, String type2) {
                    ClassLoader cl = ClassTransformer.class.getClassLoader();
                    try {
                        Class<?> c1 = Class.forName(type1.replace('/', '.'), false, cl);
                        Class<?> c2 = Class.forName(type2.replace('/', '.'), false, cl);
                        if (c1.isAssignableFrom(c2)) return type1;
                        if (c2.isAssignableFrom(c1)) return type2;
                        if (c1.isInterface() || c2.isInterface()) return "java/lang/Object";
                        do { c1 = c1.getSuperclass(); } while (!c1.isAssignableFrom(c2));
                        return c1.getName().replace('.', '/');
                    } catch (ClassNotFoundException e) {
                        return "java/lang/Object";
                    }
                }
            };

            ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9, writer) {
                boolean transformed = false;

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                        String signature, String[] exceptions) {
                    MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                    if ("updateDisplay".equals(name) && "()V".equals(descriptor)) {
                        transformed = true;
                        return new MethodVisitor(Opcodes.ASM9, mv) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                mv.visitMethodInsn(Opcodes.INVOKESTATIC,
                                        "local/Bridge", "draw", "()V", false);
                            }
                        };
                    }
                    return mv;
                }

                @Override
                public void visitEnd() {
                    if (!transformed)
                        System.err.println("[localclient] WARNING: updateDisplay()V not found in Window");
                    super.visitEnd();
                }
            };

            reader.accept(visitor, ClassReader.EXPAND_FRAMES);
            byte[] result = writer.toByteArray();
            System.out.println("[localclient] Window transformed: "
                    + classBytes.length + " -> " + result.length + " bytes");
            return result;
        } catch (Exception e) {
            System.err.println("[localclient] ClassTransformer failed: " + e);
            e.printStackTrace();
            return null;
        }
    }
}
