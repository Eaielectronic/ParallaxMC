package com.parallaxmc.engine.physics;

import com.parallaxmc.engine.Lang;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class NativeLib {
    public static final int ABI = 1;

    private final MethodHandle abi;
    private final MethodHandle worldNew;
    private final MethodHandle worldFree;
    private final MethodHandle step;
    private final MethodHandle out;
    public final Path file;

    private NativeLib(Path file) {
        this.file = file;
        Linker linker = Linker.nativeLinker();
        SymbolLookup lib = SymbolLookup.libraryLookup(file, Arena.global());
        abi = linker.downcallHandle(lib.find("rp_abi").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT), Linker.Option.critical(false));
        worldNew = linker.downcallHandle(lib.find("rp_world_new").orElseThrow(), FunctionDescriptor.of(ValueLayout.ADDRESS));
        worldFree = linker.downcallHandle(lib.find("rp_world_free").orElseThrow(), FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
        step = linker.downcallHandle(lib.find("rp_step").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
        out = linker.downcallHandle(lib.find("rp_out").orElseThrow(), FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS), Linker.Option.critical(false));
    }

    public static NativeLib load(JavaPlugin plugin, Plugin source) throws Exception {
        NativeLib lib = new NativeLib(extract(source, plugin.getDataFolder().toPath().resolve("natives"), "rphys"));
        int v = lib.abi();
        if (v != ABI) {
            throw new IllegalStateException("native ABI " + v + ", expected " + ABI);
        }
        return lib;
    }

    public static String platform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String o = os.contains("win") ? "windows" : os.contains("mac") || os.contains("darwin") ? "macos" : "linux";
        String a = arch.equals("amd64") || arch.equals("x86_64") ? "x86_64" : arch.equals("aarch64") || arch.equals("arm64") ? "aarch64" : arch;
        return o + "-" + a;
    }

    public static String fileName(String crate) {
        String p = platform();
        return p.startsWith("windows") ? crate + ".dll" : p.startsWith("macos") ? "lib" + crate + ".dylib" : "lib" + crate + ".so";
    }

    public static Path extract(Plugin plugin, Path dir, String crate) throws Exception {
        String file0 = fileName(crate);
        String res = "natives/" + platform() + "/" + file0;
        byte[] data;
        try (InputStream in = plugin.getResource(res)) {
            if (in == null) {
                throw new IllegalStateException(Lang.raw("engine.nativelib.bibliotheque_native_absente_jar") + res);
            }
            data = in.readAllBytes();
        }
        int dot = file0.lastIndexOf('.');
        String stem = file0.substring(0, dot);
        String ext = file0.substring(dot);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)).substring(0, 12);
        Files.createDirectories(dir);
        Path file = dir.resolve(stem + "-" + hash + ext);
        if (!Files.exists(file) || Files.size(file) != data.length) {
            Path tmp = dir.resolve(stem + "-" + hash + ".tmp");
            Files.write(tmp, data);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, stem + "-*" + ext)) {
            for (Path p : ds) {
                if (!p.equals(file)) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return file;
    }

    public int abi() {
        try {
            return (int) abi.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public MemorySegment worldNew() {
        try {
            return (MemorySegment) worldNew.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void worldFree(MemorySegment w) {
        try {
            worldFree.invokeExact(w);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public long step(MemorySegment w, MemorySegment cmd, long len) {
        try {
            return (long) step.invokeExact(w, cmd, len);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public MemorySegment out(MemorySegment w, long len) {
        try {
            MemorySegment p = (MemorySegment) out.invokeExact(w);
            return p.reinterpret(len);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
