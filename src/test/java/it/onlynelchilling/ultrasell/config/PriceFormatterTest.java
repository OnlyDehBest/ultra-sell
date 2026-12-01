package it.onlynelchilling.ultrasell.config;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PriceFormatterTest {

    @Test
    void formatsWithPatternAndLocale() {
        PriceFormatter formatter = PriceFormatter.create("en-US", "#,##0.00");

        assertEquals("1,234.50", formatter.format(1234.5));
        assertEquals("0.00", formatter.format(0));
    }

    @Test
    void honoursTheLocaleSeparators() {
        PriceFormatter formatter = PriceFormatter.create("it-IT", "#,##0.00");

        assertEquals("1.234,50", formatter.format(1234.5));
    }

    @Test
    void smartFormatDropsDecimalsOnlyForWholeNumbers() {
        PriceFormatter formatter = PriceFormatter.create("en-US", "#,##0.00");

        assertEquals("1,200", formatter.formatSmart(1200.0));
        assertEquals("1,200.50", formatter.formatSmart(1200.5));
        assertEquals("1,200", formatter.formatSmart(1200.0));
    }

    @Test
    void invalidPatternFallsBackToTheDefaultFormat() {
        PriceFormatter formatter = PriceFormatter.create("en-US", "#,##0.0.0");

        assertEquals("1,234.50", formatter.format(1234.5));
    }

    @Test
    void missingConfigurationFallsBackToTheDefaultFormat() {
        PriceFormatter formatter = PriceFormatter.create(null, null);

        assertEquals("1,234.50", formatter.format(1234.5));
    }

    @Test
    void concurrentFormattingProducesCorrectOutput() throws Exception {
        PriceFormatter formatter = PriceFormatter.create("en-US", "#,##0.00");
        ExecutorService executor = Executors.newFixedThreadPool(8);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int worker = 0; worker < 8; worker++) {
            final int offset = worker;
            Callable<Boolean> task = () -> {
                for (int i = 0; i < 20_000; i++) {
                    int whole = offset * 100_000 + i;
                    String expected = String.format(java.util.Locale.US, "%,d.25", whole);
                    if (!expected.equals(formatter.format(whole + 0.25))) return false;
                }
                return true;
            };
            results.add(executor.submit(task));
        }
        try {
            for (Future<Boolean> result : results) assertEquals(Boolean.TRUE, result.get());
        } finally {
            executor.shutdownNow();
        }
    }
}
