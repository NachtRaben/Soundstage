package com.nachtraben.soundstage.core.video;

// The share of the processors another process used between two looks, from the total processor time it reports.
final class ChildProcessShare {

    private final int processors;
    private long pid = -1;
    private long cpuNanos;
    private long atNanos;

    ChildProcessShare(int processors) {
        this.processors = Math.max(1, processors);
    }

    // A new process, or a total that went back, starts a fresh interval: its whole past is not this second's work.
    synchronized double since(long pid, long totalCpuNanos, long nowNanos) {
        if (pid <= 0 || totalCpuNanos < 0) {
            this.pid = -1;
            return 0;
        }
        boolean fresh = pid != this.pid || totalCpuNanos < cpuNanos || nowNanos <= atNanos;
        double share = fresh ? 0 : (totalCpuNanos - cpuNanos) / ((double) (nowNanos - atNanos) * processors);
        this.pid = pid;
        cpuNanos = totalCpuNanos;
        atNanos = nowNanos;
        return Math.min(1, share);
    }
}
