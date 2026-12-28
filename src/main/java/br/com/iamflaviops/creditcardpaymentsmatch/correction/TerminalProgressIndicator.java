package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import java.io.PrintStream;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

public final class TerminalProgressIndicator implements AutoCloseable {

    private static final Duration DEFAULT_TICK_INTERVAL = Duration.ofMillis(500);
    private static final Locale PT_BR = new Locale("pt", "BR");

    private final PrintStream output;
    private final LongSupplier nanoClock;
    private final long startNanos;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean finished = new AtomicBoolean(false);

    private TerminalProgressIndicator(
            PrintStream output,
            String message,
            Duration tickInterval,
            LongSupplier nanoClock) {
        this.output = output;
        this.nanoClock = nanoClock;
        this.startNanos = nanoClock.getAsLong();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            var thread = new Thread(runnable, "gemini-progress");
            thread.setDaemon(true);
            return thread;
        });

        synchronized (output) {
            output.print(message);
            output.flush();
        }

        long intervalMs = Math.max(10L, tickInterval.toMillis());
        scheduler.scheduleAtFixedRate(this::printTick, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
    }

    public static TerminalProgressIndicator start(PrintStream output, String message) {
        return start(output, message, DEFAULT_TICK_INTERVAL, System::nanoTime);
    }

    static TerminalProgressIndicator start(
            PrintStream output,
            String message,
            Duration tickInterval,
            LongSupplier nanoClock) {
        return new TerminalProgressIndicator(output, message, tickInterval, nanoClock);
    }

    public void complete(String status) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }

        scheduler.shutdownNow();
        try {
            scheduler.awaitTermination(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        double elapsedSeconds = Math.max(0.0, (nanoClock.getAsLong() - startNanos) / 1_000_000_000.0);
        synchronized (output) {
            output.printf(PT_BR, " %s (%.1fs).%n", status, elapsedSeconds);
            output.flush();
        }
    }

    @Override
    public void close() {
        complete("concluído");
    }

    private void printTick() {
        if (finished.get()) {
            return;
        }
        synchronized (output) {
            if (!finished.get()) {
                output.print('.');
                output.flush();
            }
        }
    }
}
