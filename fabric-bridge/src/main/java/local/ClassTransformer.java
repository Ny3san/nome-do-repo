package local;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

public final class ClassTransformer {
    private ClassTransformer() {}

    public static byte[] transformWindow(byte[] classBytes) {
        if (classBytes == null || classBytes.length < 8) {
            throw new IllegalArgumentException("Empty or invalid Window class bytes");
        }
        try {
            try {
                byte[] result = transform(classBytes, ClassWriter.COMPUTE_FRAMES);
                RuntimeLog.log("WINDOW_TRANSFORM", 0,
                        "flags=COMPUTE_FRAMES " + classBytes.length + "->" + result.length);
                return result;
            } catch (Throwable first) {
                RuntimeLog.log("WINDOW_TRANSFORM", 2, "COMPUTE_FRAMES failed=" + first);
                try {
                    byte[] result = transform(classBytes, ClassWriter.COMPUTE_MAXS);
                    RuntimeLog.log("WINDOW_TRANSFORM", 0,
                            "flags=COMPUTE_MAXS " + classBytes.length + "->" + result.length);
                    return result;
                } catch (Throwable second) {
                    RuntimeLog.log("WINDOW_TRANSFORM", 3, "COMPUTE_MAXS failed=" + second);
                    try {
                        byte[] result = transform(classBytes, 0);
                        RuntimeLog.log("WINDOW_TRANSFORM", 0,
                                "flags=0 " + classBytes.length + "->" + result.length);
                        return result;
                    } catch (Throwable third) {
                        third.addSuppressed(second);
                        third.addSuppressed(first);
                        RuntimeLog.log("WINDOW_TRANSFORM", 1, "flags=0 failed=" + third);
                        throw new IllegalStateException("Window transform failed: " + third, third);
                    }
                }
            }
        } catch (Throwable error) {
            if (!(error instanceof IllegalStateException)) {
                RuntimeLog.log("WINDOW_TRANSFORM", 1, "failed=" + error);
            }
            throw error;
        }
    }

    private static byte[] transform(byte[] classBytes, int writerFlags) {
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(reader, writerFlags);
        boolean[] injected = {false};

        ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9, writer) {
            private String className = "<unknown>";

            @Override
            public void visit(int version, int access, String name, String signature,
                    String superName, String[] interfaces) {
                className = name;
                super.visit(version, access, name, signature, superName, interfaces);
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (isUpdateDisplay(name, descriptor)) {
                    injected[0] = true;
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
                if (!injected[0]) {
                    throw new IllegalStateException("updateDisplay/method_15998 not found in " + className);
                }
                super.visitEnd();
            }
        };

        reader.accept(visitor, 0);
        byte[] result = writer.toByteArray();
        // Validate that ASM can parse the produced class before handing it to JVMTI.
        new ClassReader(result);
        return result;
    }

    private static boolean isUpdateDisplay(String name, String descriptor) {
        if (!"updateDisplay".equals(name) && !"method_15998".equals(name)) return false;
        return descriptor != null && descriptor.startsWith("(L") && descriptor.endsWith(")V");
    }
}
