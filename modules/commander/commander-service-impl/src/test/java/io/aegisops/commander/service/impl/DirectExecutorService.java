package io.aegisops.commander.service.impl;

import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

/** Runs every task in the caller's thread: the saga finishes before the test's next line. */
final class DirectExecutorService extends AbstractExecutorService {

    private volatile boolean shutdown;

    @Override public void execute(Runnable task) { task.run(); }
    @Override public void shutdown() { shutdown = true; }
    @Override public List<Runnable> shutdownNow() { shutdown = true; return List.of(); }
    @Override public boolean isShutdown() { return shutdown; }
    @Override public boolean isTerminated() { return shutdown; }
    @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
}
