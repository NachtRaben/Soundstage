package com.nachtraben.soundstage.util;

import net.minecraft.server.MinecraftServer;

import java.util.concurrent.Executor;

// Work handed to the server thread. A stopped server's execute runs a task on the caller's own thread, where it would
// read the world and start sound after the mod has torn down, so a task from another thread is dropped instead.
public final class ServerTasks {

    private ServerTasks() {}

    public static void post(MinecraftServer server, Runnable task) {
        if (server.isSameThread() || !server.isStopped()) server.execute(task);
    }

    public static Executor of(MinecraftServer server) {
        return task -> post(server, task);
    }
}
