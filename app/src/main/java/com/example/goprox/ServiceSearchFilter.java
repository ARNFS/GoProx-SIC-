
package com.example.goprox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Applies search queries against the full source list
 * so that clearing or changing a query can broaden results again.
 */
final class ServiceSearchFilter {

    private ServiceSearchFilter() {
        // Utility class.
    }

    static List<Service> filter(List<Service> source, String query) {
        List<Service> results = new ArrayList<>();

        if (source == null || source.isEmpty()) {
            return results;
        }

        String normalizedQuery = normalize(query);

        for (Service service : source) {
            if (service == null) {
                continue;
            }

            if (normalizedQuery.isEmpty()
                    || contains(service.getName(), normalizedQuery)
                    || contains(service.getProfession(), normalizedQuery)) {
                results.add(service);
            }
        }

        return results;
    }

    private static boolean contains(String value, String query) {
        return value != null
                && value.toLowerCase(Locale.ROOT).contains(query);
    }

    private static String normalize(String value) {
        return value == null
                ? ""
                : value.trim().toLowerCase(Locale.ROOT);
    }
}
