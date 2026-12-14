package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.*;
import com.global.atm_blockchain.chain.ChainTransfer;
import com.global.atm_blockchain.chain.ChainTransferRepository;
import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.ChainProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.exception.VelocityLimitExceededException;
import com.global.atm_blockchain.model.Transaction;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.TransactionRepository;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditLogService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The only code that changes balances. A movement locks the account, checks limits and
 * funds, and writes the transaction, the ledger entry and the audit event together.
 */
@Service
public class PaymentService {

    private static final int AUDIT_DETAIL_LENGTH = 255;

    private final UserRepository users;
    private final AccountRepository accounts;
    private final LedgerEntryRepository ledger;
    private final TransactionRepository transactions;
    private final VelocityPolicy velocity;
    private final AuditLogService audit;
    private final ChainTransferRepository chainTransfers;
    private final ChainProperties chain;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate inTransaction;
    private final boolean demoDeposits;

    public PaymentService(UserRepository users, AccountRepository accounts, LedgerEntryRepository ledger,
                          TransactionRepository transactions, VelocityPolicy velocity, AuditLogService audit,
                          ChainTransferRepository chainTransfers, ChainProperties chain,
                          ApplicationEventPublisher events, AppProperties properties,
                          PlatformTransactionManager transactionManager) {
        this.users = users;
        this.accounts = accounts;
        this.ledger = ledger;
        this.transactions = transactions;
        this.velocity = velocity;
        this.audit = audit;
        this.chainTransfers = chainTransfers;
        this.chain = chain;
        this.events = events;
        this.demoDeposits = properties.features().demoDeposits();
        this.inTransaction = new TransactionTemplate(transactionManager);
        // Each query must see what the previous holder of the account lock committed.
        // MySQL's default (repeatable read) can keep an older snapshot.
        this.inTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** A deposit, withdrawal or transfer within the ledger. */
    public PaymentResult execute(PaymentCommand command) {
        if (command.type() != PaymentType.DEPOSIT && command.type() != PaymentType.WITHDRAW
                && command.type() != PaymentType.TRANSFER) {
            throw new IllegalArgumentException(command.type() + " cannot be requested");
        }
        return perform(command);
    }

    /**
     * Debits ether and queues it to be sent on-chain, both or neither. The command's
     * recipient is the wallet address; the transaction stays PENDING until the chain
     * settles it.
     */
    public PaymentResult withdrawOnchain(PaymentCommand command) {
        if (command.type() != PaymentType.CHAIN_WITHDRAW || command.currency() != CurrencyCode.ETH) {
            throw new IllegalArgumentException("Only ether is sent on-chain");
        }
        if (!chain.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "On-chain withdrawals are currently disabled.");
        }
        return perform(command);
    }

    /** The queued payment was made. */
    public void settleOnchain(Long transactionId, String txHash) {
        inTransaction.executeWithoutResult(status -> pending(transactionId).ifPresent(tx -> {
            tx.setStatus("SUCCESS");
            tx.setTxHash(txHash);
            events.publishEvent(new LedgerChanged(tx.getUser().getUsername(), tx.getType(), tx.getStatus()));
            audit.logSuccess(tx.getUser().getUsername(), "CHAIN_WITHDRAW_CONFIRMED",
                    shorten(tx.getReferenceId() + " | " + txHash), "system");
        }));
    }

    /** The queued payment was not and will not be made: the money goes back. */
    public void reverseOnchain(Long transactionId, String txHash, String reason) {
        inTransaction.executeWithoutResult(status -> pending(transactionId).ifPresent(tx -> {
            User user = tx.getUser();
            Account account = lock(user, CurrencyCode.valueOf(tx.getCurrency()));
            tx.setStatus("FAILED");
            tx.setTxHash(txHash);
            record(user, account, PaymentType.REVERSAL, Direction.IN, tx.getAmount(),
                    tx.getReferenceId() + "-REV", tx.getCounterparty(), null);
            audit.logFailure(user.getUsername(), "CHAIN_WITHDRAW_REVERSED",
                    shorten(tx.getReferenceId() + " | " + reason), "system");
        }));
    }

    private Optional<Transaction> pending(Long transactionId) {
        return transactions.findById(transactionId).filter(tx -> "PENDING".equals(tx.getStatus()));
    }

    private PaymentResult perform(PaymentCommand command) {
        try {
            // No money arrives with a deposit, so outside a demonstration it would be created from nothing
            if (command.type() == PaymentType.DEPOSIT && !demoDeposits) {
                throw new ApiException(HttpStatus.FORBIDDEN, "Deposits are switched off on this server.");
            }
            command.currency().requireValidAmount(command.amount());
            return inTransaction.execute(status -> move(command));
        } catch (ApiException | VelocityLimitExceededException refused) {
            // Outside the rolled-back transaction, so the refusal stays on record
            audit.logFailure(command.username(), command.type() + "_FAILED",
                    shorten(describe(command) + " | " + refused.getMessage()), command.clientIp());
            throw refused;
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This Idempotency-Key is already being used by another request.");
        }
    }

    /** Creates one account per currency, recording any starting balance in the ledger. */
    public void openAccounts(User user, Map<CurrencyCode, BigDecimal> openingBalances) {
        inTransaction.executeWithoutResult(status -> {
            for (CurrencyCode currency : CurrencyCode.values()) {
                Account account = accounts.save(new Account(user.getId(), currency));
                BigDecimal opening = openingBalances.getOrDefault(currency, BigDecimal.ZERO);
                if (opening.signum() > 0) {
                    record(user, account, PaymentType.OPENING, Direction.IN, opening,
                            newReference(), null, null);
                }
            }
        });
    }

    private PaymentResult move(PaymentCommand command) {
        User user = users.findByUsername(command.username())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        User recipient = command.type() == PaymentType.TRANSFER ? recipientOf(command, user) : null;

        Account source;
        Account target = null;
        if (recipient == null) {
            source = lock(user, command.currency());
        } else if (user.getId() < recipient.getId()) {
            // Always lock in the same order, so opposite transfers cannot deadlock
            source = lock(user, command.currency());
            target = lock(recipient, command.currency());
        } else {
            target = lock(recipient, command.currency());
            source = lock(user, command.currency());
        }

        // Looked up under the lock: a concurrent request with this key has committed or not started
        Optional<Transaction> earlier =
                transactions.findByUser_IdAndIdempotencyKey(user.getId(), command.idempotencyKey());
        if (earlier.isPresent()) {
            return replay(earlier.get(), command, recipient);
        }

        Direction direction = command.type() == PaymentType.DEPOSIT ? Direction.IN : Direction.OUT;
        if (direction == Direction.OUT) {
            velocity.check(user.getId(), command.currency(), command.amount());
            if (source.getBalance().compareTo(command.amount()) < 0) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Insufficient " + command.currency() + " balance.");
            }
        }

        String reference = newReference();
        Transaction own = record(user, source, command.type(), direction, command.amount(), reference,
                counterparty(command, recipient), command.idempotencyKey());
        if (command.type() == PaymentType.CHAIN_WITHDRAW) {
            own.setStatus("PENDING");
            chainTransfers.save(new ChainTransfer(own, command.recipient(), chain.chainId(),
                    chain.contractAddress().strip()));
        }
        if (target != null) {
            record(recipient, target, PaymentType.TRANSFER, Direction.IN, command.amount(), reference + "-IN",
                    user.getUsername(), null);
        }
        audit.logSuccess(user.getUsername(), command.type().name(),
                shorten(describe(command) + " | " + reference), command.clientIp());

        return new PaymentResult(TransactionView.of(own, source.getBalance()), false);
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

    /* The other side as stored: a username, a wallet address, or nothing. */
    private static String counterparty(PaymentCommand command, User recipient) {
        if (command.type() == PaymentType.CHAIN_WITHDRAW) {
            return command.recipient();
        }
        return recipient == null ? null : recipient.getUsername();
    }

    private Account lock(User user, CurrencyCode currency) {
        return accounts.lock(user.getId(), currency)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "No " + currency + " account."));
    }

    private PaymentResult replay(Transaction earlier, PaymentCommand command, User recipient) {
        boolean sameRequest = earlier.getType().equals(command.type().name())
                && earlier.getCurrency().equals(command.currency().name())
                && earlier.getAmount().compareTo(command.amount()) == 0
                && Objects.equals(earlier.getCounterparty(), counterparty(command, recipient));
        if (!sameRequest) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "This Idempotency-Key was already used for a different request.");
        }
        BigDecimal balanceAfter = ledger.findByTransactionId(earlier.getId())
                .map(LedgerEntry::getBalanceAfter)
                .orElse(null);
        return new PaymentResult(TransactionView.of(earlier, balanceAfter), true);
    }

    private Transaction record(User owner, Account account, PaymentType type, Direction direction,
                               BigDecimal amount, String reference, String counterparty, String idempotencyKey) {
        BigDecimal signed = direction == Direction.IN ? amount : amount.negate();
        account.apply(signed);

        Transaction tx = new Transaction();
        tx.setUser(owner);
        tx.setType(type.name());
        tx.setDirection(direction.name());
        tx.setCurrency(account.getCurrency().name());
        tx.setAmount(amount);
        tx.setFee(BigDecimal.ZERO);
        tx.setStatus("SUCCESS");
        tx.setReferenceId(reference);
        tx.setCounterparty(counterparty);
        tx.setIdempotencyKey(idempotencyKey);
        tx = transactions.save(tx);

        ledger.save(new LedgerEntry(account.getId(), tx.getId(), signed, account.getBalance()));
        // Delivered after the commit; an on-chain withdrawal is still pending then
        events.publishEvent(new LedgerChanged(owner.getUsername(), type.name(),
                type == PaymentType.CHAIN_WITHDRAW ? "PENDING" : tx.getStatus()));
        return tx;
    }

    private static String newReference() {
        return "TXN-" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
    }

    private static String describe(PaymentCommand command) {
        String amount = command.amount() == null ? "?" : command.amount().toPlainString();
        String to = command.recipient() == null ? "" : " to " + command.recipient();
        return amount + " " + command.currency() + to;
    }

    private static String shorten(String detail) {
        return detail.length() <= AUDIT_DETAIL_LENGTH ? detail : detail.substring(0, AUDIT_DETAIL_LENGTH);
    }
}
