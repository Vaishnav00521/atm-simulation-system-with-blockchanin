package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.config.properties.AuthProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.security.AuditLogService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

/**
 * Proof that the person, not just the session, wants this exact thing. An approval is made
 * after checking a passkey or an authenticator code, names what it covers, and can be spent
 * once. Spending it is one UPDATE inside the caller's transaction, so money and approval
 * succeed or fail together.
 */
@Service
public class Approvals {

    /** The caller has a second factor and needs to use it. */
    public static final String REQUIRED = "APPROVAL_REQUIRED";
    /** The caller has neither a passkey nor an authenticator app. */
    public static final String SETUP_REQUIRED = "APPROVAL_SETUP_REQUIRED";
    /** The approval given does not cover this request. */
    public static final String INVALID = "APPROVAL_INVALID";

    public enum Action { WITHDRAW, TRANSFER, SCHEDULE_WITHDRAW, SCHEDULE_TRANSFER, CHANGE_SECURITY }

    public enum Method { PASSKEY, TOTP }

    /** What is being approved. Recipient and cron are null where they do not apply. */
    public record Terms(Action action, BigDecimal amount, String recipient, String cron) {

        /** Adding or removing a second factor. */
        public static final Terms SECURITY_CHANGE = new Terms(Action.CHANGE_SECURITY, null, null, null);

        /** A WITHDRAW or TRANSFER, once or, with a cron expression, again and again. */
        public static Terms payment(Action once, BigDecimal amount, String recipient, String cron) {
            Action action = cron == null ? once
                    : once == Action.TRANSFER ? Action.SCHEDULE_TRANSFER : Action.SCHEDULE_WITHDRAW;
            // Usernames ignore capital letters, so the approval does too
            String to = once == Action.TRANSFER && recipient != null ? recipient.toLowerCase(Locale.ROOT) : null;
            return new Terms(action, amount, to, cron);
        }
    }

    public record Granted(UUID approvalId, long expiresInSeconds) {}

    public record Methods(boolean passkey, boolean totp) {
        public boolean any() {
            return passkey || totp;
        }
    }

    private final JdbcTemplate jdbc;
    private final PasskeyRepository passkeys;
    private final Money money;
    private final AuditLogService audit;
    private final long lifetimeSeconds;

    public Approvals(DataSource dataSource, PasskeyRepository passkeys, Money money, AuditLogService audit,
                     AuthProperties properties) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.passkeys = passkeys;
        this.money = money;
        this.audit = audit;
        this.lifetimeSeconds = properties.approvalTtl().toSeconds();
    }

    /** Reads what a client says it wants approved. */
    public Terms terms(String type, BigDecimal amount, String recipient, String cron) {
        if (Action.CHANGE_SECURITY.name().equals(type)) {
            return Terms.SECURITY_CHANGE;
        }
        if (!Action.WITHDRAW.name().equals(type) && !Action.TRANSFER.name().equals(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "type: must be WITHDRAW, TRANSFER or CHANGE_SECURITY");
        }
        Action action = Action.valueOf(type);
        if (action == Action.TRANSFER && (recipient == null || recipient.isBlank() || recipient.length() > 255)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "recipient: is required");
        }
        if (cron != null && cron.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "cronExpression: is too long");
        }
        return Terms.payment(action, money.requireValidAmount(amount), recipient, cron);
    }

    public Methods methods(User user) {
        return new Methods(passkeys.existsByUser_Id(user.getId()), Boolean.TRUE.equals(user.getTotpEnabled()));
    }

    /** Records an approval. The caller has just checked the passkey or the code. */
    public Granted grant(User user, Terms terms, Method method, String ip) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                        insert into payment_approvals
                            (id, user_id, action, amount, recipient, cron_expression, method, expires_at)
                        values (?, ?, ?, ?::numeric, ?::varchar, ?::varchar, ?, now() + make_interval(secs => ?))""",
                id, user.getId(), terms.action().name(), terms.amount(), terms.recipient(), terms.cron(),
                method.name(), (double) lifetimeSeconds);
        audit.logSuccess(user.getUsername(), "APPROVAL_GRANTED", describe(terms, method), ip);
        return new Granted(id, lifetimeSeconds);
    }

    /**
     * Spends the approval, or refuses. Join the caller's transaction: if what was approved
     * then fails, the approval is not spent.
     *
     * @param transactionId the movement of money it paid for, or null
     */
    public UUID consume(User user, Terms terms, String approvalId, Long transactionId) {
        if (approvalId == null || approvalId.isBlank()) {
            throw missing(user);
        }
        UUID id;
        try {
            id = UUID.fromString(approvalId);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        int spent = jdbc.update("""
                        update payment_approvals set used_at = now(), transaction_id = ?::bigint
                        where id = ? and user_id = ? and action = ?
                          and amount is not distinct from ?::numeric
                          and recipient is not distinct from ?::varchar
                          and cron_expression is not distinct from ?::varchar
                          and used_at is null and expires_at > now()""",
                transactionId, id, user.getId(), terms.action().name(), terms.amount(), terms.recipient(),
                terms.cron());
        if (spent != 1) {
            throw invalid();
        }
        return id;
    }

    /** Approvals nobody used. Used ones are kept: they say who agreed to a payment. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT10M")
    public void deleteUnused() {
        jdbc.update("delete from payment_approvals where used_at is null and expires_at < now() - interval '1 day'");
    }

    private ApiException missing(User user) {
        if (!methods(user).any()) {
            return new ApiException(HttpStatus.FORBIDDEN, "First add a passkey or an authenticator app in Settings. "
                    + "Money cannot leave the account without one.", SETUP_REQUIRED);
        }
        return new ApiException(HttpStatus.FORBIDDEN,
                "Approve this with your passkey or authenticator code.", REQUIRED);
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.FORBIDDEN,
                "The approval does not match, was already used or has expired. Approve again.", INVALID);
    }

    private String describe(Terms terms, Method method) {
        String amount = terms.amount() == null ? "" : " " + terms.amount().toPlainString() + " " + money.currency();
        String to = terms.recipient() == null ? "" : " to " + terms.recipient();
        String detail = terms.action() + amount + to + " | " + method;
        return detail.length() <= 255 ? detail : detail.substring(0, 255);
    }
}
