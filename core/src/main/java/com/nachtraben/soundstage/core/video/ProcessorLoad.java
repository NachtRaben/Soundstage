package com.nachtraben.soundstage.core.video;

import com.sun.management.OperatingSystemMXBean;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.Locale;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import java.util.function.LongUnaryOperator;

// A hint at how much of the processors the server's own work uses. The conversions' own pace decides what is done.
public final class ProcessorLoad {

    public static final double BUSY = 0.80;

    static final double FULL_WITH_ROUNDING = 1.05;

    public record Reading(double used) {
        public static final Reading NONE = new Reading(Double.NaN);

        public boolean measured() {
            return !Double.isNaN(used);
        }

        public boolean busy() {
            return measured() && used >= BUSY;
        }

        public String describe() {
            return measured()
                    ? String.format(Locale.ROOT, "the server's work used %.0f%% of the processors", 100 * used)
                    : "nothing measures the processors here";
        }
    }

    private final DoubleSupplier load;

    ProcessorLoad(DoubleSupplier load) {
        this.load = load;
    }

    // A dedicated server's own process and the decoder process it started, which makes every copy, as Java measures
    // them: other work on the same machine is not the server's.
    public static ProcessorLoad ofThisProcess(LongSupplier decoderPid) {
        return withChild(ProcessorLoad::processLoad, decoderPid, ProcessorLoad::cpuNanos, System::nanoTime,
                Runtime.getRuntime().availableProcessors());
    }

    static ProcessorLoad withChild(DoubleSupplier own, LongSupplier childPid, LongUnaryOperator childCpuNanos,
                                   LongSupplier clock, int processors) {
        ChildProcessShare child = new ChildProcessShare(processors);
        return new ProcessorLoad(() -> {
            long pid = childPid.getAsLong();
            double share = child.since(pid, pid > 0 ? childCpuNanos.applyAsLong(pid) : -1, clock.getAsLong());
            double used = own.getAsDouble();
            return used >= 0 && used <= FULL_WITH_ROUNDING ? Math.min(1, used + share) : used;
        });
    }

    // A game hosting its own world shares one process with its rendering, so only the programs the server starts
    // count: the processors' time they have used, in processors.
    public static ProcessorLoad ofTheServerInsideAGame(DoubleSupplier programProcessors) {
        return ofTheServerInsideAGame(programProcessors, Runtime.getRuntime().availableProcessors());
    }

    static ProcessorLoad ofTheServerInsideAGame(DoubleSupplier programProcessors, int processors) {
        int count = Math.max(1, processors);
        return new ProcessorLoad(() -> {
            double used = programProcessors.getAsDouble();
            return used >= 0 ? used / count : -1;
        });
    }

    public Reading read() {
        double used = load.getAsDouble();
        return used >= 0 && used <= FULL_WITH_ROUNDING ? new Reading(Math.min(1, used)) : Reading.NONE;
    }

    private static long cpuNanos(long pid) {
        try {
            return ProcessHandle.of(pid).flatMap(h -> h.info().totalCpuDuration()).map(Duration::toNanos).orElse(-1L);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private static double processLoad() {
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof OperatingSystemMXBean os) {
                return os.getProcessCpuLoad();
            }
        } catch (RuntimeException | LinkageError e) {
            return -1;
        }
        return -1;
    }
}
