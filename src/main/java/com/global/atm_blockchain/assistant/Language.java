package com.global.atm_blockchain.assistant;

import java.util.Arrays;
import java.util.Locale;

/** The languages of the application; the same list as atm-global-frontend/src/languages.js. */
public enum Language {
    EN("English"), ES("Spanish"), ZH("Chinese"), HI("Hindi"), MR("Marathi"), GU("Gujarati");

    private final String englishName;

    Language(String englishName) {
        this.englishName = englishName;
    }

    public String englishName() {
        return englishName;
    }

    public Locale locale() {
        return Locale.forLanguageTag(name().toLowerCase(Locale.ROOT));
    }

    /** Anything unknown is English. */
    public static Language of(String code) {
        return Arrays.stream(values())
                .filter(language -> language.name().equalsIgnoreCase(code))
                .findFirst()
                .orElse(EN);
    }
}
