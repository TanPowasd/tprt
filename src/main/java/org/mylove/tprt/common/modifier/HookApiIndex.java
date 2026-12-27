package org.mylove.tprt.common.modifier;

import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import slimeknights.tconstruct.library.module.ModuleHook;

import java.io.File;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Bytecode-only classpath index mapping hook interfaces and method descriptors back to the
 * classes that register their {@link ModuleHook} fields — without loading or initializing those classes.
 */
final class HookApiIndex {
    private HookApiIndex() {}

    private static final String MODULE_HOOK_DESCRIPTOR = "Lslimeknights/tconstruct/library/module/ModuleHook;";
    private static final Set<String> INDEXED_PACKAGES = ConcurrentHashMap.newKeySet();
    private static final Map<String, Set<String>> INTERFACE_TO_HOLDERS = new ConcurrentHashMap<>();
    private static final Map<String, Set<String>> METHOD_KEY_TO_HOLDERS = new ConcurrentHashMap<>();
    private static final Map<String, InterfaceBytecodeMeta> INTERFACE_META_CACHE = new ConcurrentHashMap<>();

    static void ensurePackageIndexed(String packagePath, ClassLoader cl) {
        if (!INDEXED_PACKAGES.add(packagePath)) {
            return;
        }
        Set<String> classEntries = discoverClassEntries(packagePath, cl);
        for (String entry : classEntries) {
            inspectHolderBytecode(entry, cl);
        }
    }

    static void collectHoldersForInterface(String interfaceInternalName, Set<String> out) {
        Set<String> holders = INTERFACE_TO_HOLDERS.get(interfaceInternalName);
        if (holders != null) {
            out.addAll(holders);
        }
    }

    static void collectHoldersForMethod(String methodName, String paramDesc, Set<String> out) {
        Set<String> holders = METHOD_KEY_TO_HOLDERS.get(methodKey(methodName, paramDesc));
        if (holders != null) {
            out.addAll(holders);
        }
    }

    private static String methodKey(String name, String paramDesc) {
        return name + "#" + paramDesc;
    }

    private static void inspectHolderBytecode(String classEntryName, ClassLoader cl) {
        try (InputStream in = cl.getResourceAsStream(classEntryName)) {
            if (in == null) {
                return;
            }
            ClassReader reader = new ClassReader(in);
            String holderInternalName = reader.getClassName();
            Set<String> referencedHookInterfaces = new LinkedHashSet<>();

            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                    if ((access & Opcodes.ACC_STATIC) != 0
                            && MODULE_HOOK_DESCRIPTOR.equals(descriptor)
                            && signature != null) {
                        String hookIfaceInternal = extractFirstTypeArgInternalName(signature);
                        if (hookIfaceInternal != null) {
                            referencedHookInterfaces.add(hookIfaceInternal);
                        }
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

            if (referencedHookInterfaces.isEmpty()) {
                return;
            }

            String holderBinaryName = holderInternalName.replace('/', '.');
            for (String hookIfaceInternal : referencedHookInterfaces) {
                INTERFACE_TO_HOLDERS
                        .computeIfAbsent(hookIfaceInternal, k -> ConcurrentHashMap.newKeySet())
                        .add(holderBinaryName);

                InterfaceBytecodeMeta meta = readInterfaceMeta(hookIfaceInternal, cl);
                if (meta == null || !meta.isInterface) {
                    continue;
                }
                for (String ownMethodKey : resolveOwnMethodKeys(meta, cl)) {
                    METHOD_KEY_TO_HOLDERS
                            .computeIfAbsent(ownMethodKey, k -> ConcurrentHashMap.newKeySet())
                            .add(holderBinaryName);
                }
            }
        } catch (Throwable ignored) {
            // Skip unreadable or broken optional class entries safely.
        }
    }

    private static Set<String> resolveOwnMethodKeys(InterfaceBytecodeMeta meta, ClassLoader cl) {
        Set<String> inherited = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>(meta.superInterfaces);
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            String parentInternal = queue.poll();
            if (!visited.add(parentInternal)) {
                continue;
            }
            InterfaceBytecodeMeta parentMeta = readInterfaceMeta(parentInternal, cl);
            if (parentMeta != null) {
                inherited.addAll(parentMeta.virtualMethodKeys);
                queue.addAll(parentMeta.superInterfaces);
            }
        }

        Set<String> own = new LinkedHashSet<>();
        for (String mKey : meta.virtualMethodKeys) {
            if (!inherited.contains(mKey)) {
                own.add(mKey);
            }
        }
        // Fallback for marker extensions introducing no new method signatures.
        if (own.isEmpty() && meta.virtualMethodKeys.isEmpty()) {
            own.addAll(inherited);
        }
        return own;
    }

    @Nullable
    private static InterfaceBytecodeMeta readInterfaceMeta(String internalName, ClassLoader cl) {
        InterfaceBytecodeMeta cached = INTERFACE_META_CACHE.get(internalName);
        if (cached != null) {
            return cached;
        }
        try (InputStream in = cl.getResourceAsStream(internalName + ".class")) {
            if (in == null) {
                return null;
            }
            ClassReader reader = new ClassReader(in);
            final boolean[] isIface = new boolean[1];
            final List<String> supers = new ArrayList<>();
            final Set<String> methods = new LinkedHashSet<>();

            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                    isIface[0] = (access & Opcodes.ACC_INTERFACE) != 0;
                    if (interfaces != null) {
                        Collections.addAll(supers, interfaces);
                    }
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_PRIVATE)) == 0) {
                        int endParen = descriptor.indexOf(')');
                        if (endParen >= 0) {
                            methods.add(methodKey(name, descriptor.substring(0, endParen + 1)));
                        }
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

            InterfaceBytecodeMeta created = new InterfaceBytecodeMeta(
                    isIface[0],
                    List.copyOf(supers),
                    Collections.unmodifiableSet(methods)
            );
            INTERFACE_META_CACHE.putIfAbsent(internalName, created);
            return created;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static String extractFirstTypeArgInternalName(String fieldSignature) {
        final String[] captured = new String[1];
        new SignatureReader(fieldSignature).accept(new SignatureVisitor(Opcodes.ASM9) {
            private int argDepth = 0;
            private boolean capturing = false;
            private final StringBuilder current = new StringBuilder();

            @Override
            public SignatureVisitor visitTypeArgument(char wildcard) {
                argDepth++;
                if (argDepth == 1 && captured[0] == null) {
                    capturing = true;
                    current.setLength(0);
                }
                return this;
            }

            @Override
            public void visitClassType(String name) {
                if (capturing && argDepth == 1 && current.isEmpty()) {
                    current.append(name);
                }
            }

            @Override
            public void visitInnerClassType(String name) {
                if (capturing && argDepth == 1 && !current.isEmpty()) {
                    current.append('$').append(name);
                }
            }

            @Override
            public void visitEnd() {
                if (argDepth == 1 && capturing && !current.isEmpty() && captured[0] == null) {
                    captured[0] = current.toString();
                    capturing = false;
                }
                if (argDepth > 0) {
                    argDepth--;
                }
            }
        });
        return captured[0];
    }

    private static Set<String> discoverClassEntries(String packagePath, ClassLoader cl) {
        Set<String> entries = new LinkedHashSet<>();
        try {
            Enumeration<URL> urls = cl.getResources(packagePath);
            while (urls.hasMoreElements()) {
                URL url = urls.nextElement();
                String protocol = url.getProtocol();
                if ("file".equals(protocol)) {
                    File dir = new File(URLDecoder.decode(url.getPath(), StandardCharsets.UTF_8));
                    collectDirectoryClasses(dir, packagePath, entries);
                } else if ("jar".equals(protocol)) {
                    JarURLConnection conn = (JarURLConnection) url.openConnection();
                    try (JarFile jar = conn.getJarFile()) {
                        collectJarClasses(jar, packagePath, entries);
                    }
                } else if ("union".equals(protocol)) {
                    collectUnionUrlClasses(url, packagePath, entries);
                }
            }
        } catch (Throwable ignored) {
            // Best-effort package discovery.
        }
        return entries;
    }

    private static void collectUnionUrlClasses(URL url, String packagePath, Set<String> out) {
        try {
            String path = url.getPath();
            int bangIdx = path.indexOf('!');
            if (bangIdx > 0) {
                path = path.substring(0, bangIdx);
            }
            int hashIdx = path.lastIndexOf('#');
            int pctHashIdx = path.lastIndexOf("%23");
            int cutIdx = Math.max(hashIdx, pctHashIdx);
            if (cutIdx > 0) {
                path = path.substring(0, cutIdx);
            }
            String decoded = URLDecoder.decode(path, StandardCharsets.UTF_8);
            File root = new File(decoded);
            if (root.isFile() && root.getName().endsWith(".jar")) {
                try (JarFile jar = new JarFile(root)) {
                    collectJarClasses(jar, packagePath, out);
                }
            } else if (root.isDirectory()) {
                File pkgDir = new File(root, packagePath);
                collectDirectoryClasses(pkgDir, packagePath, out);
            }
        } catch (Throwable ignored) {
            // Ignore malformed union URL.
        }
    }

    private static void collectJarClasses(JarFile jar, String packagePath, Set<String> out) {
        String prefix = packagePath.endsWith("/") ? packagePath : packagePath + "/";
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            if (name.startsWith(prefix) && name.endsWith(".class")) {
                out.add(name);
            }
        }
    }

    private static void collectDirectoryClasses(File dir, String packagePath, Set<String> out) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                collectDirectoryClasses(file, packagePath + "/" + file.getName(), out);
            } else if (file.getName().endsWith(".class")) {
                out.add(packagePath + "/" + file.getName());
            }
        }
    }

    private record InterfaceBytecodeMeta(
            boolean isInterface,
            List<String> superInterfaces,
            Set<String> virtualMethodKeys
    ) {}
}
