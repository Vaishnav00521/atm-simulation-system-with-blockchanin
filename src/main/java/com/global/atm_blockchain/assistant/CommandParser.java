package com.global.atm_blockchain.assistant;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain English payment commands, such as "withdraw 40 usd" or "send 0.1 eth to asha",
 * understood without a language model. Only a whole message of that exact shape counts,
 * so that a question about money is not mistaken for an order.
 */
final class CommandParser {

    private static final Pattern COMMAND = Pattern.compile(
            "(?:please\\s+)?(?<verb>deposit|withdraw|send|transfer|pay)\\s+"
                    + "(?<dollar>\\$)?(?<amount>\\d{1,12}(?:\\.\\d{1,18})?)\\s*"
                    + "(?<currency>usd|dollars?|eth|ether)?"
                    + "(?:\\s+to\\s+@?(?<target>[a-z0-9._-]{3,32}?))?"
                    + "(?:\\s+please)?[.!]?",
            Pattern.CASE_INSENSITIVE);

    private CommandParser() {}

    static Optional<LlmClient.Suggestion> parse(String message) {
        Matcher match = COMMAND.matcher(message.strip());
        if (!match.matches()) {
            return Optional.empty();
        }
        String currency = match.group("currency");
        if (currency == null && match.group("dollar") == null) {
            return Optional.empty(); // "send 5" does not say five of what
        }
        String verb = match.group("verb").toLowerCase(Locale.ROOT);
        String action = verb.equals("deposit") || verb.equals("withdraw") ? verb : "transfer";
        return Optional.of(new LlmClient.Suggestion(action, match.group("amount"),
                currency != null && currency.toLowerCase(Locale.ROOT).startsWith("e") ? "ETH" : "USD",
                match.group("target")));
    }
}
