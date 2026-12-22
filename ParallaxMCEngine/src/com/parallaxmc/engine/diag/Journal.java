package com.parallaxmc.engine.diag;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Supplier;

final class Journal {
    private static final Supplier<String> END = () -> "";
    private static final long PATIENCE = 2000;
    private final BlockingQueue<Supplier<String>> queue = new LinkedBlockingQueue<>();
    private final BufferedWriter out;
    private final Thread thread;
    private volatile boolean broken;

    Journal(File file) throws IOException {
        file.getParentFile().mkdirs();
        out = Files.newBufferedWriter(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        thread = new Thread(this::run, "ParallaxMC " + file.getName());
        thread.setDaemon(true);
        thread.start();
    }

    boolean broken() {
        return broken;
    }

    void add(Supplier<String> line) {
        if (!broken) {
            queue.add(line);
        }
    }

    void close() {
        queue.add(END);
        try {
            thread.join(PATIENCE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void run() {
        try (out) {
            while (true) {
                Supplier<String> line = queue.poll();
                if (line == null) {
                    out.flush();
                    line = queue.take();
                }
                if (line == END) {
                    return;
                }
                out.write(line.get());
                out.write('\n');
            }
        } catch (IOException | InterruptedException e) {
            broken = true;
            queue.clear();
        }
    }
}
