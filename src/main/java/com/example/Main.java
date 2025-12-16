package com.example;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Scanner;

// fetches live currency rates and converts an amount.
public class Main {
    // URL of the free rates provider used by the app.
    private static final String BASE_URL = "https://api.frankfurter.app/latest";

    // Reusable HTTP client with a short connect timeout.
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    // Gson instance for simple JSON parsing.
    private static final Gson GSON = new Gson();

    public static void main(String[] args) {
        // Instructions.
        System.out.println("Real-Time Currency Converter (live rates)");
        System.out.println("Enter like: 100 USD to JPY   (or type: quit)\n");

        // Use try-with-resources to ensure Scanner is closed on exit.
        try (Scanner sc = new Scanner(System.in)) {
            while (true) {
                System.out.print("> ");
                String line = sc.nextLine().trim();

                // Accept exit commands.
                if (line.equalsIgnoreCase("quit") || line.equalsIgnoreCase("exit")) break;
                if (line.isBlank()) continue; // ignore empty input

                try {
                    // Parse user input into a Query object.
                    Query q = Query.parse(line);

                    // Do conversion (may throw IOException/InterruptedException).
                    BigDecimal result = convert(q.amount, q.from, q.to);

                    // Print formatted output using a decimal separator.
                    System.out.printf(Locale.US,
                            "%s %s = %s %s%n%n",
                            q.amount.stripTrailingZeros().toPlainString(),
                            q.from,
                            result.stripTrailingZeros().toPlainString(),
                            q.to
                    );
                } catch (IllegalArgumentException e) {
                    // Inform user of bad input and show an example.
                    System.out.println("Input error: " + e.getMessage());
                    System.out.println("Example: 100 USD to JPY\n");
                } catch (IOException | InterruptedException e) {
                    // Network or API issues; let user retry.
                    System.out.println("Network/API error: " + e.getMessage());
                    System.out.println("Try again.\n");
                }
            }
        }

        System.out.println("Bye!");
    }

     //Convert an amount from one currency to another using the external API.
     // Validates inputs, calls the remote service, and returns a rounded BigDecimal.
    static BigDecimal convert(BigDecimal amount, String from, String to) throws IOException, InterruptedException {
        // Make currency codes to 3-letter uppercase codes
        from = normalizeCurrency(from);
        to = normalizeCurrency(to);

        // Basic validation of amount.
        if (amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Amount must be >= 0");
        }
        // If currencies are identical, return the original amount.
        if (from.equals(to)) return amount;

        // Build request URL with query parameters the API expects.
        String url = BASE_URL
                + "?amount=" + amount
                + "&from=" + from
                + "&to=" + to;

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .header("Accept", "application/json")
                .build();

        // Perform the HTTP request and check for non-200 responses.
        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new IOException("HTTP " + resp.statusCode() + " from rates provider");
        }

        // Parse the JSON response into a JsonObject.
        JsonObject obj = GSON.fromJson(resp.body(), JsonObject.class);

        // The API puts computed rates under a top-level "rates" object.
        JsonObject rates = obj.getAsJsonObject("rates");
        if (rates == null || rates.size() == 0) {
            throw new IllegalArgumentException("Unknown currency code(s) or provider returned no rates.");
        }

        // Get the specific rate for the requested target currency.
        JsonElement val = rates.get(to);
        if (val == null || val.isJsonNull()) {
            throw new IllegalArgumentException("Unknown currency code: " + to);
        }

        BigDecimal converted = val.getAsBigDecimal();

        // Round to 4 decimals for display
        return converted.setScale(4, RoundingMode.HALF_UP);
    }

     // Ensures a correct uppercase 3-letter code is returned.
    static String normalizeCurrency(String s) {
        if (s == null) throw new IllegalArgumentException("Missing currency code.");
        s = s.trim().toUpperCase(Locale.ROOT);
        if (!s.matches("^[A-Z]{3}$")) {
            throw new IllegalArgumentException("Currency codes must be 3 letters (e.g., USD). Got: " + s);
        }
        return s;
    }

    /**
     * Small value object representing a parsed query: amount, source, and target currency.
     */
    static class Query {
        final BigDecimal amount;
        final String from;
        final String to;

        Query(BigDecimal amount, String from, String to) {
            this.amount = amount;
            this.from = from;
            this.to = to;
        }

        /**
         * Parse a user input line into a Query. Accepts a few common styles:
         *  - "100 USD to JPY"
         *  - "100 USD JPY"
         *  - "100 USD->JPY"
         */
        static Query parse(String line) {
            // Normalize arrow notation and collapse whitespace.
            String cleaned = line.replace("->", " to ").replaceAll("\\s+", " ").trim();
            String[] parts = cleaned.split(" ");

            if (parts.length < 3) {
                throw new IllegalArgumentException("Not enough parts. Use: <amount> <FROM> to <TO>");
            }

            BigDecimal amount;
            try {
                amount = new BigDecimal(parts[0]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid amount: " + parts[0]);
            }

            String from = parts[1];

            // Support both explicit "to" keyword and simple 3-part input.
            String to;
            if (parts.length >= 4 && parts[2].equalsIgnoreCase("to")) {
                to = parts[3];
            } else {
                to = parts[2];
            }

            return new Query(amount, from, to);
        }
    }
}
