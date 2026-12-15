package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.AccountControls;
import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.account.UserRepository;
import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.fraud.FraudAlerts;
import com.global.atm_blockchain.ledger.LedgerRow;
import com.global.atm_blockchain.ledger.LedgerSetup;
import com.global.atm_blockchain.ledger.LedgerWriter;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The only code that changes balances. A movement is one database transaction that claims
 * the idempotency key, locks the accounts, checks limits and funds, spends the user's
 * approval, and writes the transaction, the balances, the audit event and both ledger entries
 * together.
 */
@Service
public class PaymentService {

    private static final int AUDIT_DETAIL_LENGTH = 255;

    private record Balance(long accountId, long userId, BigDecimal balance) {}

    private record Claim(String requestHash, Long transactionId) {}

    private final UserRepository users;
    private final TransactionRepository transactions;
    private final LedgerWriter ledger;
    private final VelocityPolicy velocity;
    private final AccountControls controls;
    private final Approvals approvals;
    private final FraudAlerts fraud;
    private final Money money;
    private final AuditLogService audit;
    private final ApplicationEventPublisher events;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate inTransaction;
    private final boolean demoDeposits;

    public PaymentService(UserRepository users, TransactionRepository transactions, LedgerWriter ledger,
                          VelocityPolicy velocity, AccountControls controls, Approvals approvals, FraudAlerts fraud, Money money,
                          AuditLogService audit,
                          ApplicationEventPublisher events, AppProperties properties, DataSource dataSource,
                          PlatformTransactionManager transactionManager) {
        this.users = users;
        this.transactions = transactions;
        this.ledger = ledger;
        this.velocity = velocity;
        this.controls = controls;
        this.approvals = approvals;
        this.fraud = fraud;
        this.money = money;
        this.audit = audit;
        this.events = events;
        this.jdbc = new JdbcTemplate(dataSource);
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.demoDeposits = properties.features().demoDeposits();
    }

    /** A deposit, withdrawal or transfer. */
    public PaymentResult execute(PaymentCommand command) {
        if (command.type() == PaymentType.OPENING) {
            throw new IllegalArgumentException("An opening balance cannot be requested");
        }
        try {
            // No money arrives with a deposit, so outside a demonstration it would be created from nothing
            if (command.type() == PaymentType.DEPOSIT && !demoDeposits) {
                throw new ApiException(HttpStatus.FORBIDDEN, "Deposits are switched off on this server.");
            }
            BigDecimal amount = money.requireValidAmount(command.amount());
            return inTransaction.execute(status -> move(command, amount));
        } catch (ApiException | VelocityLimitExceededException refused) {
            // Outside the rolled-back transaction, so the refusal stays on record
            // Being asked to approve is a step of paying, not a failed payment
            if (!(refused instanceof ApiException api && Approvals.REQUIRED.equals(api.getCode()))) {
                audit.logFailure(command.username(), command.type() + "_FAILED",
                        shorten(describe(command) + " | " + refused.getMessage()), command.clientIp());
            }
            throw refused;
        }
    }

    /** Opens the user's account, recording any starting balance in the ledger. */
    public void openAccount(User user, BigDecimal openingBalance) {
        inTransaction.executeWithoutResult(status -> {
            Long accountId = jdbc.queryForObject(
                    "insert into accounts (user_id, currency, balance) values (?, ?, 0) returning id",
                    Long.class, user.getId(), money.currency());
            if (openingBalance.signum() > 0) {
                BigDecimal opening = money.requireValidAmount(openingBalance);
                Transaction tx = save(PaymentType.OPENING, opening, null, user);
                setBalance(accountId, opening);
                ledger.post(tx, List.of(
                        new LedgerWriter.Side(systemAccount(LedgerSetup.OPENING), opening.negate(), null),
                        new LedgerWriter.Side(accountId, opening, opening)));
            }
        });
    }

    private PaymentResult move(PaymentCommand command, BigDecimal amount) {
        User user = users.findByUsername(command.username())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));

        // A second request with this key waits here until the first has committed or given up
        String requestHash = requestHash(command, amount);
        if (jdbc.update("""
                        insert into idempotency_keys (user_id, idempotency_key, request_hash)
                        values (?, ?, ?) on conflict do nothing""",
                user.getId(), command.idempotencyKey(), requestHash) == 0) {
            return replay(user, command.idempotencyKey(), requestHash);
        }

        User recipient = command.type() == PaymentType.TRANSFER ? recipientOf(command, user) : null;
        User payer = command.type() == PaymentType.DEPOSIT ? null : user;
        User payee = command.type() == PaymentType.DEPOSIT ? user : recipient;
        List<Balance> locked = lock(user, recipient);

        if (payer != null) {
            // First, so a frozen account refuses before it says anything about limits or funds
            controls.requireNotFrozen(user.getId());
            velocity.check(user.getId(), amount);
            if (balanceOf(locked, user).balance().compareTo(amount) < 0) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Insufficient " + money.currency() + " balance.");
            }
        }

        Transaction tx = save(command.type(), amount, payer, payee);
        // Money leaving needs the user's approval of exactly this; a refusal undoes everything above
        if (payer != null && !command.standingOrder()) {
            Approvals.Action action = command.type() == PaymentType.TRANSFER
                    ? Approvals.Action.TRANSFER : Approvals.Action.WITHDRAW;
            approvals.consume(user, Approvals.Terms.payment(action, amount,
                            recipient == null ? null : recipient.getUsername(), null),
                    command.approvalId(), tx.getId());
        }
        if (payer != null) {
            fraud.outgoingPayment(payer.getId(), tx);
        }
        List<LedgerWriter.Side> sides = new ArrayList<>(2);
        sides.add(payer == null ? bankSide(amount.negate()) : customerSide(locked, payer, amount.negate()));
        sides.add(payee == null ? bankSide(amount) : customerSide(locked, payee, amount));
        BigDecimal balanceAfter = sides.get(payer == null ? 1 : 0).balanceAfter();

        jdbc.update("update idempotency_keys set transaction_id = ? where user_id = ? and idempotency_key = ?",
                tx.getId(), user.getId(), command.idempotencyKey());
        audit.logSuccess(user.getUsername(), command.type().name(),
                shorten(describe(command) + " | " + tx.getReferenceId()), command.clientIp());
        // Delivered after the commit
        events.publishEvent(new LedgerChanged(user.getUsername(), tx.getType(), tx.getStatus()));
        if (recipient != null) {
            events.publishEvent(new LedgerChanged(recipient.getUsername(), tx.getType(), tx.getStatus()));
        }
        // Listeners run before the commit, in this transaction: what they write stands or falls with the payment
        events.publishEvent(new PaymentCompleted(tx.getId(), command.type(), amount, tx.getCurrency(), tx.getCreatedAt(),
                payer == null ? null : payer.getId(), payer == null ? null : payer.getUsername(),
                payer == null ? null : sides.get(0).balanceAfter(),
                payee == null ? null : payee.getId(), payee == null ? null : payee.getUsername(),
                payee == null ? null : sides.get(1).balanceAfter()));
        // Last, because it holds a lock that every other payment needs
        ledger.post(tx, sides);

        return new PaymentResult(TransactionView.of(tx, user.getId(), balanceAfter), false);
    }

    private User recipientOf(PaymentCommand command, User sender) {
        if (command.recipient() == null || command.recipient().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "recipient: is required");
        }
        User recipient = users.findByUsername(command.recipient())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Recipient not found"));
        if (recipient.getId().equals(sender.getId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "You cannot transfer to yourself.");
        }
        return recipient;
    }

    /* SELECT ... FOR UPDATE, always in account order, so opposite transfers cannot deadlock. */
    private List<Balance> lock(User user, User other) {
        long otherId = other == null ? user.getId() : other.getId();
        List<Balance> locked = jdbc.query(
                "select id, user_id, balance from accounts where user_id in (?, ?) order by id for update",
                (row, n) -> new Balance(row.getLong("id"), row.getLong("user_id"), row.getBigDecimal("balance")),
                user.getId(), otherId);
        if (locked.size() != (other == null ? 1 : 2)) {
            throw new ApiException(HttpStatus.CONFLICT, "No account.");
        }
        return locked;
    }

    private static Balance balanceOf(List<Balance> locked, User user) {
        return locked.stream().filter(balance -> balance.userId() == user.getId()).findFirst().orElseThrow();
    }

    private LedgerWriter.Side customerSide(List<Balance> locked, User user, BigDecimal signedAmount) {
        Balance account = balanceOf(locked, user);
        BigDecimal next = account.balance().add(signedAmount);
        setBalance(account.accountId(), next);
        return new LedgerWriter.Side(account.accountId(), signedAmount, next);
    }

    private LedgerWriter.Side bankSide(BigDecimal signedAmount) {
        return new LedgerWriter.Side(systemAccount(LedgerSetup.CASH), signedAmount, null);
    }

    private long systemAccount(String code) {
        return jdbc.queryForObject("select id from accounts where code = ? and currency = ?",
                Long.class, code, money.currency());
    }

    /* The database refuses a negative balance too; this is not the only guard. */
    private void setBalance(long accountId, BigDecimal balance) {
        jdbc.update("update accounts set balance = ? where id = ?", balance, accountId);
    }

    private Transaction save(PaymentType type, BigDecimal amount, User payer, User payee) {
        String reference = "TXN-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        // Microseconds are what the database keeps; the hash must be made of what will be read back
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return transactions.saveAndFlush(
                new Transaction(reference, type.name(), money.currency(), amount, payer, payee, now));
    }

    private PaymentResult replay(User user, String key, String requestHash) {
        Claim claim = jdbc.queryForObject("""
                        select request_hash, transaction_id from idempotency_keys
                        where user_id = ? and idempotency_key = ?""",
                (row, n) -> new Claim(row.getString("request_hash"), row.getObject("transaction_id", Long.class)),
                user.getId(), key);
        if (!claim.requestHash().equals(requestHash)) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This Idempotency-Key was already used for a different request.");
        }
        Transaction earlier = transactions.findByIdFor(claim.transactionId(), user.getId()).orElseThrow();
        BigDecimal balanceAfter = jdbc.queryForObject("""
                        select l.balance_after from ledger_entries l join accounts a on a.id = l.account_id
                        where l.transaction_id = ? and a.user_id = ?""",
                BigDecimal.class, earlier.getId(), user.getId());
        return new PaymentResult(TransactionView.of(earlier, user.getId(), balanceAfter), true);
    }

    /* What was asked for, in one fixed form: 40 and 40.00 are the same request. */
    private static String requestHash(PaymentCommand command, BigDecimal amount) {
        String recipient = command.type() == PaymentType.TRANSFER && command.recipient() != null
                ? command.recipient().toLowerCase(Locale.ROOT)
                : "";
        return LedgerRow.sha256(command.type() + "\n" + amount.toPlainString() + "\n" + recipient);
    }

    private String describe(PaymentCommand command) {
        String amount = command.amount() == null ? "?" : command.amount().toPlainString();
        String to = command.recipient() == null ? "" : " to " + command.recipient();
        return amount + " " + money.currency() + to;
    }

    private static String shorten(String detail) {
        return detail.length() <= AUDIT_DETAIL_LENGTH ? detail : detail.substring(0, AUDIT_DETAIL_LENGTH);
    }
}
