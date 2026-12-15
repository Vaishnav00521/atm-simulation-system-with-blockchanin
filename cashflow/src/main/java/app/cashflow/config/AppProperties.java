package app.cashflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@ConfigurationProperties("app")
public record AppProperties(
        @DefaultValue("http://localhost:5180") String publicUrl,
        @DefaultValue("true") boolean cookieSecure,
        @DefaultValue Otp otp,
        @DefaultValue Rules rules,
        @DefaultValue Sms sms,
        @DefaultValue Limits limits,
        @DefaultValue Features features,
        @DefaultValue Integration integration) {

    /** @param dailyLimit codes a day for everyone together, which caps the SMS bill */
    public record Otp(@DefaultValue("") String pepper, @DefaultValue("false") boolean expose,
                      @DefaultValue("500") int dailyLimit) {}

    /**
     * The SMS provider's HTTP call. An empty url means none is set up.
     *
     * @param body    JSON with {mobile} (91 and ten digits) and {code} to be filled in
     * @param success text the provider's answer must contain; empty accepts any 2xx answer
     */
    /**
     * Switches for features that read the owner's records. Each can be turned off without a release.
     *
     * @param paymentRecord how each buyer has paid, and reminders ordered by it
     * @param forecast      the 12-week estimate of money coming in
     * @param reminderPass  "send today's reminders" one after another
     */
    public record Features(@DefaultValue("true") boolean paymentRecord, @DefaultValue("true") boolean forecast,
                           @DefaultValue("true") boolean reminderPass) {}

    /**
     * The link to the Demo Bank (docs/INTEGRATION.md). Off unless switched on. On but missing an address or a
     * secret it stays idle and says so on /api/v1/health.
     *
     * @param bankServiceUrl              address of the Demo Bank API, used only for /api/v1/service/**
     * @param bankToCashflowSecret        checks what the bank sends (base64, at least 32 bytes)
     * @param bankToCashflowSecretPrevious the old one, while the secret is being changed
     * @param cashflowToBankSecret        signs what this service sends
     */
    public record Integration(@DefaultValue("false") boolean enabled, @DefaultValue("") String bankServiceUrl,
                              @DefaultValue("") String bankToCashflowSecret,
                              @DefaultValue("") String bankToCashflowSecretPrevious,
                              @DefaultValue("") String cashflowToBankSecret) {

        public static final int MIN_SECRET_BYTES = 32;

        public boolean configured() {
            return enabled && validAddress() && usable(bankToCashflowSecret) && usable(cashflowToBankSecret);
        }

        public boolean validAddress() {
            try {
                java.net.URI uri = java.net.URI.create(bankServiceUrl);
                return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        public static boolean usable(String secret) {
            try {
                return secret != null && java.util.Base64.getDecoder().decode(secret.trim()).length >= MIN_SECRET_BYTES;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
    }

    /** Requests a minute, unless the name says a day. See RequestLimits. */
    public record Limits(@DefaultValue("300") int perIp, @DefaultValue("30") int publicPerIp,
                         @DefaultValue("30") int authPerIp, @DefaultValue("240") int perUser,
                         @DefaultValue("10") int importsPerUser, @DefaultValue("100") int importsPerUserPerDay,
                         @DefaultValue("5") int exportsPerUser, @DefaultValue("60") int remindersPerUser,
                         // The bank, from one address, sending many events
                         @DefaultValue("600") int servicePerIp) {}

    public record Sms(@DefaultValue("") String url, @DefaultValue("") String keyHeader,
                      @DefaultValue("") String key, @DefaultValue("") String body,
                      @DefaultValue("") String success) {}

    /** @param confirmed set only once a CA has checked the rules and the rate list */
    public record Rules(@DefaultValue("draft") String version,
                        @DefaultValue("false") boolean confirmed,
                        @DefaultValue List<BankRate> bankRates) {}

    public record BankRate(LocalDate from, BigDecimal rate) {}
}
