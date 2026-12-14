package com.global.atm_blockchain.assistant;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain English payment commands, such as "withdraw 400" or "send ₹100 to asha", understood
 * without a language model. Only a whole message of that exact shape counts, so that a
 * question about money is not mistaken for an order.
 */
final class CommandParser {

    /* What people write before and after an amount, besides the currency's own code. */
    private record Words(String before, String after) {}

    private static final Map<String, Words> WORDS = Map.of(
            "INR", new Words("₹|rs\\.?", "rupees?|rs"),
            "USD", new Words("\\$", "dollars?"),
            "EUR", new Words("€", "euros?"),
            "GBP", new Words("£", "pounds?"));

    private final Pattern command;

    CommandParser(String currency) {
        Words words = WORDS.get(currency);
        String before = words == null ? "" : "(?:(?:" + words.before() + ")\\s*)?";
        String after = Pattern.quote(currency) + (words == null ? "" : "|" + words.after());
        this.command = Pattern.compile(
                "(?:please\\s+)?(?<verb>deposit|withdraw|send|transfer|pay)\\s+"
                        + before
                        + "(?<amount>\\d{1,12}(?:\\.\\d{1,18})?)"
                        + "(?:\\s*(?:" + after + "))?"
                        + "(?:\\s+to\\s+@?(?<target>[a-z0-9._-]{3,32}?))?"
                        + "(?:\\s+please)?[.!]?",
                Pattern.CASE_INSENSITIVE);
    }

    Optional<LlmClient.Suggestion> parse(String message) {
        Matcher match = command.matcher(message.strip());
        if (!match.matches()) {
            return Optional.empty();
        }
        String verb = match.group("verb").toLowerCase(Locale.ROOT);
        String action = verb.equals("deposit") || verb.equals("withdraw") ? verb : "transfer";
        return Optional.of(new LlmClient.Suggestion(action, match.group("amount"), match.group("target")));
    }
}
