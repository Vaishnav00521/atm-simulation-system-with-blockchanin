package com.global.atm_blockchain.assistant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanguageTest {

    @Test
    void languagesFallBackToEnglish() {
        assertEquals(Language.GU, Language.of("gu"));
        assertEquals(Language.EN, Language.of("fr"));
        assertEquals(Language.EN, Language.of(null));
    }
}
