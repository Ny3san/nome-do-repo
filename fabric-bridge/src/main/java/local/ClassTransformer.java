package local;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Bytecode hook for Minecraft Java 1.21.11 vanilla.
 *
 * The Window class (com.mojang.blaze3d.platform.Window in named/dev jars and
 * the obfuscated runtime class in production) is located natively by JVMTI and
 * retransformed. This transformer does not rely on Fabric intermediary mappings:
 * it finds the frame-update method by name in named jars, or by ASM fingerprint
 * (the non-static void single-reference-arg method calling
 * com/mojang/blaze3d/systems/RenderSystem.flipFrame) in obfuscated vanilla jars.
 */
public final class ClassTransformer {
    private ClassTransformer() {}

    private static final class Target {
        String name;
        String descriptor;

        boolean valid() {
            return name != null && descriptor != null;
        }
    }

    public static byte[] transformWindow(byte[] classBytes) {
        if (classBytes == null || classBytes.length < 8) {
            throw new IllegalArgumentException("Empty or invalid Window class bytes");
        }
        Target target = findTarget(classBytes);
        if (!target.valid()) {
            throw new IllegalStateException(
                    "Window frame-update method not found (updateDisplay / RenderSystem.flipFrame fingerprint)");
        }
        try {
            try {
                byte[] result = transform(classBytes, target, ClassWriter.COMPUTE_FRAMES);
                RuntimeLog.log("WINDOW_TRANSFORM", 0,
                        "flags=COMPUTE_FRAMES target=" + target.name + target.descriptor
                                + " " + classBytes.length + "->" + result.length);
                return result;
            } catch (Throwable first) {
                RuntimeLog.log("WINDOW_TRANSFORM", 2, "COMPUTE_FRAMES failed=" + first);
                try {
                    byte[] result = transform(classBytes, target, ClassWriter.COMPUTE_MAXS);
                    RuntimeLog.log("WINDOW_TRANSFORM", 0,
                            "flags=COMPUTE_MAXS target=" + target.name + target.descriptor
                                    + " " + classBytes.length + "->" + result.length);
                    return result;
                } catch (Throwable second) {
                    RuntimeLog.log("WINDOW_TRANSFORM", 3, "COMPUTE_MAXS failed=" + second);
                    try {
                        byte[] result = transform(classBytes, target, 0);
                        RuntimeLog.log("WINDOW_TRANSFORM", 0,
                                "flags=0 target=" + target.name + target.descriptor
                                        + " " + classBytes.length + "->" + result.length);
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

    /**
     * First pass: named jars use "updateDisplay"; obfuscated 1.21.11 jars are
     * identified from the method body calling RenderSystem.flipFrame with a
     * single reference parameter and void return.
     */
    private static Target findTarget(byte[] classBytes) {
        Target named = new Target();
        Target fingerprinted = new Target();
        ClassReader reader = new ClassReader(classBytes);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                boolean isPublic = (access & Opcodes.ACC_PUBLIC) != 0;
                boolean oneReferenceArgVoid = descriptor != null
                        && descriptor.startsWith("(L")
                        && descriptor.indexOf(';') == descriptor.length() - 3
                        && descriptor.endsWith(";)V");
                if (!isStatic && isPublic && oneReferenceArgVoid && "updateDisplay".equals(name)
                        && !named.valid()) {
                    named.name = name;
                    named.descriptor = descriptor;
                }
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String methodName,
                            String methodDescriptor, boolean isInterface) {
                        if (!isStatic && isPublic && oneReferenceArgVoid && !fingerprinted.valid()
                                && opcode == Opcodes.INVOKESTATIC
                                && "com/mojang/blaze3d/systems/RenderSystem".equals(owner)
                                && "flipFrame".equals(methodName)) {
                            fingerprinted.name = name;
                            fingerprinted.descriptor = descriptor;
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return named.valid() ? named : fingerprinted;
    }

    private static byte[] transform(byte[] classBytes, Target target, int writerFlags) {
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
                if (target.name.equals(name) && target.descriptor.equals(descriptor)) {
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
                    throw new IllegalStateException("target method " + target.name + target.descriptor
                            + " not found in " + className);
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
}
