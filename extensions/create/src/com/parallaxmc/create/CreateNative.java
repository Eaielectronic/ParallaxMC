package com.parallaxmc.create;

import com.parallaxmc.engine.physics.NativeLib;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import org.bukkit.plugin.java.JavaPlugin;

public final class CreateNative {
    public static final int ABI = 1;
    private final MethodHandle abi;
    private final MethodHandle create;
    private final MethodHandle free;
    private final MethodHandle step;
    private final MethodHandle out;

    private CreateNative(Path file) {
        Linker linker = Linker.nativeLinker();
        SymbolLookup lib = SymbolLookup.libraryLookup(file, Arena.global());
        abi = linker.downcallHandle(lib.find("pmc_create_abi").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT));
        create = linker.downcallHandle(lib.find("pmc_create_new").orElseThrow(), FunctionDescriptor.of(ValueLayout.ADDRESS));
        free = linker.downcallHandle(lib.find("pmc_create_free").orElseThrow(), FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
        step = linker.downcallHandle(lib.find("pmc_create_step").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG), Linker.Option.critical(true));
        out = linker.downcallHandle(lib.find("pmc_create_out").orElseThrow(), FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS), Linker.Option.critical(false));
    }

    public static CreateNative load(JavaPlugin owner, Path dir) throws Exception {
        CreateNative n = new CreateNative(NativeLib.extract(owner, dir, "pmc_create"));
        int v;
        try {
            v = (int) n.abi.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
        if (v != ABI) {
            throw new IllegalStateException("ABI pmc_create " + v + " != " + ABI);
        }
        return n;
    }

    public MemorySegment create() {
        try {
            return (MemorySegment) create.invokeExact();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public void free(MemorySegment s) {
        try {
            free.invokeExact(s);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public long step(MemorySegment s, MemorySegment cmd, long len) {
        try {
            return (long) step.invokeExact(s, cmd, len);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    public MemorySegment out(MemorySegment s, long len) {
        try {
            return ((MemorySegment) out.invokeExact(s)).reinterpret(len);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
