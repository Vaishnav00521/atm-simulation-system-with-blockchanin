package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.config.properties.IntegrationProperties;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Production reaches the other service over https; plain http needs its own, named switch. */
class IntegrationStartupCheckTest {

    // Public test-only values
    private static final String SECRET = Base64.getEncoder().encodeToString(new byte[32]);

    private static IntegrationProperties with(String url, boolean enabled, boolean plainHttp) {
        return new IntegrationProperties(enabled, url, SECRET, SECRET, "", 8, "0 0 2 * * *", plainHttp);
    }

    @Test
    void productionRefusesPlainHttp() {
        assertThatThrownBy(() -> new IntegrationStartupCheck(with("http://cashflow:8090", true, false), true).check())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("https");
    }

    @Test
    void productionAcceptsHttps() {
        assertThatCode(() -> new IntegrationStartupCheck(with("https://cashflow.example", true, false), true).check())
                .doesNotThrowAnyException();
    }

    @Test
    void plainHttpOnAPrivateNetworkNeedsTheNamedSwitch() {
        assertThatCode(() -> new IntegrationStartupCheck(with("http://cashflow:8090", true, true), true).check())
                .doesNotThrowAnyException();
    }

    @Test
    void outsideProductionPlainHttpIsFine() {
        assertThatCode(() -> new IntegrationStartupCheck(with("http://localhost:8090", true, false), false).check())
                .doesNotThrowAnyException();
    }

    @Test
    void switchedOffNothingIsChecked() {
        assertThat(with("http://x", false, false).configured()).isFalse();
        assertThatCode(() -> new IntegrationStartupCheck(with("http://x", false, false), true).check())
                .doesNotThrowAnyException();
    }
}
