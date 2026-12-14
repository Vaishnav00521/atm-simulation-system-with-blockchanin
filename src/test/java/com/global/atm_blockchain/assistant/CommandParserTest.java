package com.global.atm_blockchain.assistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandParserTest {

    private final CommandParser parser = new CommandParser("INR");

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "withdraw 400                  | withdraw | 400   |",
            "Deposit ₹12.50                | deposit  | 12.50 |",
            "please withdraw 100 rupees.   | withdraw | 100   |",
            "withdraw Rs. 250              | withdraw | 250   |",
            "send 100 to asha              | transfer | 100   | asha",
            "Transfer 5 INR to @Ravi_K     | transfer | 5     | Ravi_K",
            "pay ₹ 20 to a.b-c please      | transfer | 20    | a.b-c",
            "transfer 5                    | transfer | 5     |",
    })
    void understandsPlainCommands(String message, String action, String amount, String target) {
        assertEquals(new LlmClient.Suggestion(action, amount, target), parser.parse(message).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "withdraw 40 usd", "send 0.1 eth to asha", "how do I withdraw 40?", "do not withdraw 40",
            "withdraw -40", "withdraw 40 and send 2 to bo", "send money to asha",
            "I want to withdraw 40 tomorrow"})
    void leavesEverythingElseAlone(String message) {
        assertTrue(parser.parse(message).isEmpty());
    }

    @Test
    void languagesFallBackToEnglish() {
        assertEquals(Language.GU, Language.of("gu"));
        assertEquals(Language.EN, Language.of("fr"));
        assertEquals(Language.EN, Language.of(null));
    }
}
