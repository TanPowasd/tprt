package org.mylove.tprt.pool;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Extracts and loads the bundled Rust native library (`tprt_pool`) from the mod JAR
 * under `/natives/<os>-<arch>/`. Returns {@code false} cleanly on unsupported
 * architectures or restricted environments so {@link PoolEngine} can fall back to Java.
 */
public final class NativeLibraryLoader {

    public static final int EXPECTED_ABI_VERSION = 1;
    private static final String BASE_NAME = "tprt_pool";

    private static volatile boolean loadAttempted = false;
    private static volatile boolean loaded = false;
    private static volatile String statusReason = "not initialized";

    private NativeLibraryLoader() {
    }

    public static synchronized boolean ensureLoaded() {
        if (loadAttempted) {
            return loaded;
        }
        loadAttempted = true;

        if (Boolean.getBoolean("tprt.forceJavaPool")) {
            statusReason = "forced pure-Java backend via -Dtprt.forceJavaPool=true";
            loaded = false;
            return false;
        }

        String platformDir = detectPlatformDir();
        if (platformDir == null) {
            statusReason = "unsupported OS/arch: "
                    + System.getProperty("os.name") + " / " + System.getProperty("os.arch");
            loaded = false;
            return false;
        }

        String libFileName = System.mapLibraryName(BASE_NAME);
        String resourcePath = "/natives/" + platformDir + "/" + libFileName;

        try (InputStream stream = NativeLibraryLoader.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                statusReason = "native resource not bundled for " + resourcePath;
                loaded = false;
                return false;
            }

            byte[] bytes = stream.readAllBytes();
            String shortHash = shortSha256(bytes);
            Path cacheDir = Path.of(System.getProperty("java.io.tmpdir"), "tprt_natives", platformDir);
            Files.createDirectories(cacheDir);

            String dotExt = libFileName.contains(".") ? libFileName.substring(libFileName.lastIndexOf('.')) : "";
            String stem = dotExt.isEmpty() ? libFileName : libFileName.substring(0, libFileName.length() - dotExt.length());
            Path extracted = cacheDir.resolve(stem + "-" + shortHash + dotExt);

            if (!Files.exists(extracted) || Files.size(extracted) != bytes.length) {
                Path tmp = Files.createTempFile(cacheDir, stem + "-", dotExt);
                Files.write(tmp, bytes);
                try {
                    Files.move(tmp, extracted, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicUnsupported) {
                    Files.move(tmp, extracted, StandardCopyOption.REPLACE_EXISTING);
                }
            }

            System.load(extracted.toAbsolutePath().toString());
            int abi = NativePoolBridge.nativeGetAbiVersion();
            if (abi != EXPECTED_ABI_VERSION) {
                statusReason = "ABI mismatch: expected " + EXPECTED_ABI_VERSION + ", got " + abi;
                loaded = false;
                return false;
            }

            loaded = true;
            statusReason = "loaded " + resourcePath + " (ABI v" + abi + ")";
            return true;
        } catch (Throwable t) {
            statusReason = "native load failed (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")";
            loaded = false;
            return false;
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static String getStatusReason() {
        return statusReason;
    }

    static String detectPlatformDir() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);

        String normOs;
        if (os.contains("win")) {
            normOs = "windows";
        } else if (os.contains("linux")) {
            normOs = "linux";
        } else if (os.contains("mac") || os.contains("darwin")) {
            normOs = "macos";
        } else {
            return null;
        }

        String normArch;
        if (arch.equals("amd64") || arch.equals("x86_64")) {
            normArch = "x86_64";
        } else if (arch.equals("aarch64") || arch.equals("arm64")) {
            normArch = "aarch64";
        } else {
            return null;
        }

        return normOs + "-" + normArch;
    }

    private static String shortSha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(12);
            for (int i = 0; i < 6; i++) {
                sb.append(String.format("%02x", digest[i] & 0xFF));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(bytes.length);
        }
    }
}
