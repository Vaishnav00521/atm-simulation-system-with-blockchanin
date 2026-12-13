package com.global.atm_blockchain.assistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandParserTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "withdraw 40 usd               | withdraw | 40    | USD |",
            "Deposit $12.50                | deposit  | 12.50 | USD |",
            "please withdraw 1 ether.      | withdraw | 1     | ETH |",
            "send 0.1 eth to asha          | transfer | 0.1   | ETH | asha",
            "Transfer 5 dollars to @Ravi_K | transfer | 5     | USD | Ravi_K",
            "pay 20 USD to a.b-c please    | transfer | 20    | USD | a.b-c",
            "transfer 5 usd                | transfer | 5     | USD |",
    })
    void understandsPlainCommands(String message, String action, String amount, String currency, String target) {
        assertEquals(new LlmClient.Suggestion(action, amount, currency, target),
                CommandParser.parse(message).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "send 5", "send 50 usdc", "how do I withdraw 40 usd?", "do not withdraw 40 usd",
            "withdraw -40 usd", "withdraw 40 usd and send 2 eth to bo", "send money to asha",
            "I want to withdraw 40 usd tomorrow"})
    void leavesEverythingElseAlone(String message) {
        assertTrue(CommandParser.parse(message).isEmpty());
    }

    @Test
    void languagesFallBackToEnglish() {
        assertEquals(Language.GU, Language.of("gu"));
        assertEquals(Language.EN, Language.of("fr"));
        assertEquals(Language.EN, Language.of(null));
    }
}
