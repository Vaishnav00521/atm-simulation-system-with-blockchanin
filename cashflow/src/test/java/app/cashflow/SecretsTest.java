package app.cashflow;

import app.cashflow.auth.Secrets;
import app.cashflow.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretsTest {

    private static final AppProperties.Sms NO_SMS = new AppProperties.Sms("", "", "", "", "");

    private static Secrets secrets(String publicUrl, String pepper, boolean expose, String profile) {
        return secrets(publicUrl, pepper, expose, profile, NO_SMS);
    }

    private static Secrets secrets(String publicUrl, String pepper, boolean expose, String profile,
                                   AppProperties.Sms sms) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        var otp = new AppProperties.Otp(pepper, expose, 500);
        return new Secrets(new AppProperties(publicUrl, true, otp, null, sms, null, null, null), environment);
    }

    @Test
    void aPublicServerNeedsAWorkingSmsSetting() {
        String pepper = "p".repeat(40);
        String body = "{\"to\":\"{mobile}\",\"otp\":\"{code}\"}";
        assertThatThrownBy(() -> secrets("https://pay.example.in", pepper, false, "prod"))
                .hasMessageContaining("Nobody could sign in");
        assertThatThrownBy(() -> secrets("https://pay.example.in", pepper, false, "prod",
                new AppProperties.Sms("http://sms.example.in/send", "authkey", "k", body, "")))
                .hasMessageContaining("https");
        assertThatThrownBy(() -> secrets("https://pay.example.in", pepper, false, "prod",
                new AppProperties.Sms("https://sms.example.in/send", "authkey", "k", "{}", "")))
                .hasMessageContaining("{code}");
        assertThatCode(() -> secrets("https://pay.example.in", pepper, false, "prod",
                new AppProperties.Sms("https://sms.example.in/send", "authkey", "k", body, "")))
                .doesNotThrowAnyException();
    }

    @Test
    void signInCodesAreShownOnlyWhenTheAppIsOnThisComputer() {
        assertThatCode(() -> secrets("http://localhost:5180", "", true, "local")).doesNotThrowAnyException();
        assertThatThrownBy(() -> secrets("https://pay.example.in", "", true, "local"))
                .hasMessageContaining("expose");
        assertThatThrownBy(() -> secrets("https://localhost.example.in", "", true, "local"))
                .hasMessageContaining("expose");
    }

    @Test
    void productionNeedsALongPepper() {
        assertThatThrownBy(() -> secrets("https://pay.example.in", "short", false, "prod"))
                .hasMessageContaining("OTP_PEPPER");
    }
}
