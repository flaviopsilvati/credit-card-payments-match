package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TerminalProgressIndicatorTests {

    @Test
    void startAndCompleteShouldPrintMessageTicksStatusAndElapsedTimeInPtBr() throws Exception {
        var outBytes = new ByteArrayOutputStream();
        var clock = new AtomicLong(1_000_000_000L);

        try (var indicator = TerminalProgressIndicator.start(
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                "Analisando divergências com o Gemini",
                Duration.ofMillis(15),
                clock::get)) {
            Thread.sleep(60);
            clock.set(3_400_000_000L);
            indicator.complete("pronto");
        }

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.startsWith("Analisando divergências com o Gemini."));
        assertTrue(output.endsWith(" pronto (2,4s)." + System.lineSeparator()));
    }

    @Test
    void completeAndCloseShouldBeIdempotentAndStopPrintingTicks() throws Exception {
        var outBytes = new ByteArrayOutputStream();
        var clock = new AtomicLong(0L);

        var indicator = TerminalProgressIndicator.start(
            new PrintStream(outBytes, true, StandardCharsets.UTF_8),
            "Carregando",
            Duration.ofMillis(15),
            clock::get
        );
        clock.set(500_000_000L);
        indicator.complete("sem sugestões");
        indicator.complete("duplicado");
        indicator.close();

        var afterClose = outBytes.toString(StandardCharsets.UTF_8);
        Thread.sleep(45);

        assertEquals(afterClose, outBytes.toString(StandardCharsets.UTF_8));
        assertTrue(afterClose.endsWith(" sem sugestões (0,5s)." + System.lineSeparator()));
        assertTrue(!afterClose.contains("duplicado"));
        assertTrue(!afterClose.contains("concluído"));
    }

    @Test
    void closeWithoutCompleteShouldPrintDefaultStatus() {
        var outBytes = new ByteArrayOutputStream();
        var clock = new AtomicLong(0L);

        try (var ignored = TerminalProgressIndicator.start(
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                "Processando",
                Duration.ofSeconds(10),
                clock::get)) {
            clock.set(1_000_000_000L);
        }

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertEquals("Processando concluído (1,0s)." + System.lineSeparator(), output);
    }
}
