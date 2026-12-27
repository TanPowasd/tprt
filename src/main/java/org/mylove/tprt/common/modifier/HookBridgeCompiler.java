package org.mylove.tprt.common.modifier;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import slimeknights.tconstruct.library.module.ModuleHook;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Generates a hidden bridge only on a constructor-cache miss. The caller supplies its original lookup. */
final class HookBridgeCompiler {
    private HookBridgeCompiler() {}

    private static final AtomicInteger BRIDGE_SEQ = new AtomicInteger(0);

    static MethodHandle compile(
            MethodHandles.Lookup lookup,
            Class<?> modifierClass,
            Class<?> hookInterface,
            ModuleHook<?> hook,
            Map<Method, Method> bindings,
            boolean hasTypedFallback
    ) {
        if (!java.lang.reflect.Modifier.isPublic(hookInterface.getModifiers())) {
            throw new IllegalStateException("Hook interface is not public: " + hookInterface.getName());
        }
        try {
            String ownerPkg = modifierClass.getPackageName();
            String pkgSlash = ownerPkg.isEmpty() ? "" : ownerPkg.replace('.', '/') + "/";
            String simpleMod = modifierClass.getSimpleName().replaceAll("[^A-Za-z0-9_$]", "_");
            String simpleHook = hookInterface.getSimpleName().replaceAll("[^A-Za-z0-9_$]", "_");
            String bridgeInternal = pkgSlash + "TprtAsmBridge$" + simpleMod + "$" + simpleHook + "$" + BRIDGE_SEQ.incrementAndGet();

            String modInternal = Type.getInternalName(modifierClass);
            String modDesc = Type.getDescriptor(modifierClass);
            String ifaceInternal = Type.getInternalName(hookInterface);
            String ifaceDesc = Type.getDescriptor(hookInterface);

            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                    bridgeInternal, null, "java/lang/Object", new String[]{ ifaceInternal });

            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "delegate", modDesc, null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "fallback", ifaceDesc, null, null).visitEnd();

            String ctorDesc = "(" + modDesc + ifaceDesc + ")V";
            MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", ctorDesc, null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, bridgeInternal, "delegate", modDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, bridgeInternal, "fallback", ifaceDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            for (Method ifaceMethod : TprtAllInOneModifier.collectAllVirtualInterfaceMethods(hookInterface)) {
                String mName = ifaceMethod.getName();
                String mDesc = Type.getMethodDescriptor(ifaceMethod);
                Class<?>[] params = ifaceMethod.getParameterTypes();
                Type retType = Type.getType(ifaceMethod.getReturnType());

                MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, mName, mDesc, null, null);
                mv.visitCode();

                Method impl = bindings.get(ifaceMethod);
                if (impl != null) {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitFieldInsn(Opcodes.GETFIELD, bridgeInternal, "delegate", modDesc);
                    emitLoadArgs(mv, params);
                    Class<?> decl = impl.getDeclaringClass();
                    String implDesc = Type.getMethodDescriptor(impl);
                    if (decl.isInterface()) {
                        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, Type.getInternalName(decl), impl.getName(), implDesc, true);
                    } else {
                        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, modInternal, impl.getName(), implDesc, false);
                    }
                    mv.visitInsn(retType.getOpcode(Opcodes.IRETURN));
                } else if (ifaceMethod.isDefault()) {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    emitLoadArgs(mv, params);
                    mv.visitMethodInsn(Opcodes.INVOKESPECIAL, Type.getInternalName(ifaceMethod.getDeclaringClass()), mName, mDesc, true);
                    mv.visitInsn(retType.getOpcode(Opcodes.IRETURN));
                } else if (hasTypedFallback) {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitFieldInsn(Opcodes.GETFIELD, bridgeInternal, "fallback", ifaceDesc);
                    emitLoadArgs(mv, params);
                    mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, ifaceInternal, mName, mDesc, true);
                    mv.visitInsn(retType.getOpcode(Opcodes.IRETURN));
                } else {
                    mv.visitTypeInsn(Opcodes.NEW, "java/lang/UnsupportedOperationException");
                    mv.visitInsn(Opcodes.DUP);
                    mv.visitLdcInsn("Modifier " + modifierClass.getName() + " bound to " + hook.getId()
                            + " does not implement required method " + mName);
                    mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/UnsupportedOperationException",
                            "<init>", "(Ljava/lang/String;)V", false);
                    mv.visitInsn(Opcodes.ATHROW);
                }
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }

            MethodVisitor toStr = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
            toStr.visitCode();
            toStr.visitLdcInsn("TprtAsmHookBridge[" + modifierClass.getSimpleName() + "->" + hookInterface.getSimpleName() + "]");
            toStr.visitInsn(Opcodes.ARETURN);
            toStr.visitMaxs(0, 0);
            toStr.visitEnd();

            cw.visitEnd();
            byte[] bytecode = cw.toByteArray();

            MethodHandles.Lookup privateLookup = MethodHandles.privateLookupIn(modifierClass, lookup);
            MethodHandles.Lookup hiddenLookup = privateLookup.defineHiddenClass(bytecode, true);
            Class<?> bridgeClass = hiddenLookup.lookupClass();
            MethodHandle rawCtor = hiddenLookup.findConstructor(bridgeClass, MethodType.methodType(void.class, modifierClass, hookInterface));
            return rawCtor.asType(MethodType.methodType(Object.class, TprtAllInOneModifier.class, Object.class));
        } catch (Throwable t) {
            throw new IllegalStateException("ASM hidden bridge compilation failed", t);
        }
    }

    private static void emitLoadArgs(MethodVisitor mv, Class<?>[] params) {
        int slot = 1;
        for (Class<?> p : params) {
            Type pt = Type.getType(p);
            mv.visitVarInsn(pt.getOpcode(Opcodes.ILOAD), slot);
            slot += pt.getSize();
        }
    }
}
