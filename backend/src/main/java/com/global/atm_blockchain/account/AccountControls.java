package com.global.atm_blockchain.account;

import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.config.properties.LedgerProperties;
import com.global.atm_blockchain.notice.Notices;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * What a person decides about their own account: stopping money from leaving, and limits below
 * the bank's. Every change here makes the account safer at once; undoing one (unfreezing,
 * raising a limit) needs an approval, and a raise also waits, so a stolen session cannot do
 * either and spend straight away.
 */
@Service
public class AccountControls {

    /** Money cannot leave while the account is frozen. */
    public static final String FROZEN = "PAYMENTS_FROZEN";

    /** How long a raised limit waits before it counts. */
    public static final Duration RAISE_DELAY = Duration.ofHours(24);

    /** What is stored. A null limit means the person has not set one. */
    public record Controls(Instant frozenAt, BigDecimal ownDaily, BigDecimal ownWeekly,
                           BigDecimal pendingDaily, BigDecimal pendingWeekly, Instant raiseAt) {

        static final Controls NONE = new Controls(null, null, null, null, null, null);

        public boolean frozen() {
            return frozenAt != null;
        }

        /** The person's own limit once any raise that is due has taken effect. */
        public BigDecimal dailyNow(Instant now) {
            return due(now) && pendingDaily != null ? pendingDaily : ownDaily;
        }

        public BigDecimal weeklyNow(Instant now) {
            return due(now) && pendingWeekly != null ? pendingWeekly : ownWeekly;
        }

        private boolean due(Instant now) {
            return raiseAt != null && !raiseAt.isAfter(now);
        }
    }

    /** A request to change the limits. A null period stays as it is. */
    public record LimitRequest(BigDecimal daily, BigDecimal weekly) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate inTransaction;
    private final Approvals approvals;
    private final AuditLogService audit;
    private final Notices notices;
    private final Money money;
    private final LedgerProperties bank;

    public AccountControls(DataSource dataSource, PlatformTransactionManager transactionManager,
                           Approvals approvals, AuditLogService audit, Notices notices, Money money,
                           LedgerProperties bank) {
        this.notices = notices;
        this.jdbc = new JdbcTemplate(dataSource);
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.approvals = approvals;
        this.audit = audit;
        this.money = money;
        this.bank = bank;
    }

    public Controls of(long userId) {
        List<Controls> rows = jdbc.query("""
                        select frozen_at, own_daily_limit, own_weekly_limit, pending_daily_limit,
                               pending_weekly_limit, limit_raise_at
                        from account_controls where user_id = ?""",
                (row, n) -> new Controls(instant(row.getTimestamp("frozen_at")),
                        row.getBigDecimal("own_daily_limit"), row.getBigDecimal("own_weekly_limit"),
                        row.getBigDecimal("pending_daily_limit"), row.getBigDecimal("pending_weekly_limit"),
                        instant(row.getTimestamp("limit_raise_at"))),
                userId);
        return rows.isEmpty() ? Controls.NONE : rows.get(0);
    }

    /** Call while holding the account lock, or a payment can slip past a freeze made a moment before. */
    public void requireNotFrozen(long userId) {
        if (of(userId).frozen()) {
            throw new ApiException(HttpStatus.LOCKED,
                    "Payments are frozen on this account. Unfreeze them in Settings to send money.", FROZEN);
        }
    }

    /** One tap, no approval: it can only make the account safer. Doing it twice changes nothing. */
    public void freeze(User user) {
        inTransaction.executeWithoutResult(status -> {
            lockAccount(user);
            if (of(user.getId()).frozen()) {
                return;
            }
            jdbc.update("""
                            insert into account_controls (user_id, frozen_at) values (?, now())
                            on conflict (user_id) do update set frozen_at = now(), updated_at = now()""",
                    user.getId());
            audit.logSuccess(user.getUsername(), "PAYMENTS_FROZEN", "Payments frozen by the account holder",
                    "system");
        });
    }

    /** Needs the approval of a security change; a frozen account is how a stolen login is stopped. */
    public void unfreeze(User user, String approvalId) {
        inTransaction.executeWithoutResult(status -> {
            lockAccount(user);
            if (!of(user.getId()).frozen()) {
                return;
            }
            // Spent in the same transaction, so a failure below does not use it up
            approvals.consume(user, Approvals.Terms.SECURITY_CHANGE, approvalId, null);
            jdbc.update("update account_controls set frozen_at = null, updated_at = now() where user_id = ?",
                    user.getId());
            audit.logSuccess(user.getUsername(), "PAYMENTS_UNFROZEN", "Payments unfrozen after an approval",
                    "system");
        });
    }

    /**
     * Lowering a limit applies at once. Raising one, up to the bank's, needs an approval and applies
     * after {@link #RAISE_DELAY}. A raise asked for while another waits restarts the wait.
     */
    public Controls setLimits(User user, LimitRequest request, String approvalId) {
        if (request == null || (request.daily() == null && request.weekly() == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "daily or weekly: one of them is required");
        }
        BigDecimal daily = request.daily() == null ? null : money.requireValidAmount(request.daily());
        BigDecimal weekly = request.weekly() == null ? null : money.requireValidAmount(request.weekly());
        if (daily != null && daily.compareTo(bank.dailyLimit()) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "daily: cannot be above the bank's limit of " + bank.dailyLimit().toPlainString());
        }
        if (weekly != null && weekly.compareTo(bank.weeklyLimit()) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "weekly: cannot be above the bank's limit of " + bank.weeklyLimit().toPlainString());
        }
        inTransaction.executeWithoutResult(status -> {
            lockAccount(user);
            Instant now = Instant.now();
            Controls before = of(user.getId());
            BigDecimal currentDaily = orBank(before.dailyNow(now), bank.dailyLimit());
            BigDecimal currentWeekly = orBank(before.weeklyNow(now), bank.weeklyLimit());
            boolean raisesDaily = daily != null && daily.compareTo(currentDaily) > 0;
            boolean raisesWeekly = weekly != null && weekly.compareTo(currentWeekly) > 0;
            if (raisesDaily || raisesWeekly) {
                approvals.consume(user, Approvals.Terms.SECURITY_CHANGE, approvalId, null);
            }
            // What is due is settled first, so the new values start from what counts today
            BigDecimal nextDaily = before.dailyNow(now);
            BigDecimal nextWeekly = before.weeklyNow(now);
            BigDecimal pendingDaily = before.raiseAt() != null && !before.raiseAt().isAfter(now)
                    ? null : before.pendingDaily();
            BigDecimal pendingWeekly = before.raiseAt() != null && !before.raiseAt().isAfter(now)
                    ? null : before.pendingWeekly();
            if (daily != null) {
                if (raisesDaily) {
                    pendingDaily = daily;
                } else {
                    nextDaily = daily;
                    pendingDaily = null;
                }
            }
            if (weekly != null) {
                if (raisesWeekly) {
                    pendingWeekly = weekly;
                } else {
                    nextWeekly = weekly;
                    pendingWeekly = null;
                }
            }
            boolean waiting = pendingDaily != null || pendingWeekly != null;
            // A new raise starts the wait; a lowering leaves a raise already waiting to run its course
            Instant raiseAt = !waiting ? null
                    : raisesDaily || raisesWeekly || before.raiseAt() == null ? now.plus(RAISE_DELAY)
                    : before.raiseAt();
            jdbc.update("""
                            insert into account_controls (user_id, own_daily_limit, own_weekly_limit,
                                pending_daily_limit, pending_weekly_limit, limit_raise_at)
                            values (?, ?::numeric, ?::numeric, ?::numeric, ?::numeric, ?::timestamptz)
                            on conflict (user_id) do update set
                                own_daily_limit = excluded.own_daily_limit,
                                own_weekly_limit = excluded.own_weekly_limit,
                                pending_daily_limit = excluded.pending_daily_limit,
                                pending_weekly_limit = excluded.pending_weekly_limit,
                                limit_raise_at = excluded.limit_raise_at,
                                updated_at = now()""",
                    user.getId(), nextDaily, nextWeekly, pendingDaily, pendingWeekly,
                    raiseAt == null ? null : java.sql.Timestamp.from(raiseAt));
            audit.logSuccess(user.getUsername(), "LIMITS_CHANGED",
                    "daily " + describe(nextDaily) + (pendingDaily == null ? "" : " (raise to "
                            + pendingDaily.toPlainString() + " waiting)")
                            + ", weekly " + describe(nextWeekly) + (pendingWeekly == null ? "" : " (raise to "
                            + pendingWeekly.toPlainString() + " waiting)"),
                    "system");
            // The person is told, so that a raise they did not make is seen within the day it waits
            if (raisesDaily || raisesWeekly) {
                notices.add(user.getId(), Notices.Kind.LIMIT_CHANGED,
                        "A raise of your own limit was approved and starts after "
                                + java.time.format.DateTimeFormatter.ISO_INSTANT.format(
                                        raiseAt.truncatedTo(java.time.temporal.ChronoUnit.MINUTES))
                                + ". Lower it again in Settings if this was not you.", null);
            }
        });
        return of(user.getId());
    }

    /** The limit that applies: the lower of the bank's and the person's own. */
    public BigDecimal effectiveDaily(Controls controls, Instant now) {
        return lower(bank.dailyLimit(), controls.dailyNow(now));
    }

    public BigDecimal effectiveWeekly(Controls controls, Instant now) {
        return lower(bank.weeklyLimit(), controls.weeklyNow(now));
    }

    public Optional<Instant> raiseAt(Controls controls) {
        boolean waiting = controls.pendingDaily() != null || controls.pendingWeekly() != null;
        return waiting ? Optional.ofNullable(controls.raiseAt()) : Optional.empty();
    }

    /* The same lock a payment takes, so a freeze or a limit cannot land in the middle of one. */
    private void lockAccount(User user) {
        List<Long> locked = jdbc.queryForList("select id from accounts where user_id = ? for update",
                Long.class, user.getId());
        if (locked.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "No account.");
        }
    }

    private static BigDecimal orBank(BigDecimal own, BigDecimal bankLimit) {
        return own == null ? bankLimit : own.min(bankLimit);
    }

    private static BigDecimal lower(BigDecimal bankLimit, BigDecimal own) {
        return Money.format(own == null ? bankLimit : own.min(bankLimit));
    }

    private static String describe(BigDecimal limit) {
        return limit == null ? "the bank's" : limit.toPlainString();
    }

    private static Instant instant(java.sql.Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
