package it.onlynelchilling.ultrasell.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

public final class PriceFormatter {

    private static final String DEFAULT_PATTERN = "#,##0.00";
    private static final String WHOLE_PATTERN = "#,##0";
    private static final int SMART_CACHE_SIZE = 4096;

    private final ThreadLocal<DecimalFormat> decimalFormat;
    private final ThreadLocal<DecimalFormat> wholeFormat;
    private final Cache<Double, String> smartCache = Caffeine.newBuilder().maximumSize(SMART_CACHE_SIZE).build();

    private PriceFormatter(Locale locale, String pattern) {
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(locale);
        this.decimalFormat = ThreadLocal.withInitial(() -> new DecimalFormat(pattern, symbols));
        this.wholeFormat = ThreadLocal.withInitial(() -> new DecimalFormat(WHOLE_PATTERN, symbols));
    }

    public static PriceFormatter create(String languageTag, String pattern) {
        try {
            if (languageTag == null || pattern == null) throw new IllegalArgumentException("missing price format");
            Locale locale = Locale.forLanguageTag(languageTag);
            new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(locale));
            return new PriceFormatter(locale, pattern);
        } catch (IllegalArgumentException e) {
            return new PriceFormatter(Locale.US, DEFAULT_PATTERN);
        }
    }

    public String format(double value) {
        return decimalFormat.get().format(value);
    }

    public String formatSmart(double value) {
        return smartCache.get(value, key -> key == (long) (double) key
                ? wholeFormat.get().format((long) (double) key)
                : decimalFormat.get().format(key));
    }
}
