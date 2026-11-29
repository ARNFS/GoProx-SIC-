package com.example.goprox;

/**
 * Provides one consistent display format for service prices.
 */
public final class ServicePriceFormatter {

    private ServicePriceFormatter() {
        // Utility class.
    }

    public static String format(String price, String priceType) {
        String safePrice = price == null ? "" : price.trim();
        String safePriceType = priceType == null ? "" : priceType.trim();

        if (safePrice.isEmpty()) {
            return safePriceType;
        }

        if (safePriceType.isEmpty()) {
            return safePrice;
        }

        return safePrice + " " + safePriceType;
    }
}