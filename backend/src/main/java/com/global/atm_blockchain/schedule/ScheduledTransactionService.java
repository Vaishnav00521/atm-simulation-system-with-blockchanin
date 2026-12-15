package com.global.atm_blockchain.schedule;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.account.UserRepository;
import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.config.properties.ControlsProperties;
import com.global.atm_blockchain.notice.Notices;
import com.global.atm_blockchain.payment.PaymentCommand;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.payment.VelocityLimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

@Service
public class ScheduledTransactionService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTransactionService.class);

    private static final int MAX_ACTIVE_SCHEDULES = 20;

    /** How long before a run the person is told about it. */
    private static final Duration ANNOUNCE_AHEAD = Duration.ofHours(24);

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ScheduledTransactionRepository schedules;
    private final UserRepository users;
    private final PaymentService payments;
    private final AuditLogService auditLogService;
    private final Money money;
    private final Approvals approvals;
    private final Notices notices;
    private final TransactionTemplate inTransaction;

    public ScheduledTransactionService(ScheduledTransactionRepository schedules, UserRepository users,
                                       PaymentService payments, AuditLogService auditLogService, Money money,
                                       Approvals approvals, Notices notices,
                                       PlatformTransactionManager transactionManager) {
        this.money = money;
        this.notices = notices;
        this.approvals = approvals;
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.schedules = schedules;
        this.users = users;
        this.payments = payments;
        this.auditLogService = auditLogService;
    }

    // Synchronized so that requests arriving together cannot all pass the count. One server, like the other limits.
    public synchronized ScheduledTransaction createSchedule(String username, ScheduleRequest request,
                                                            String approvalId) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        // Each active schedule is work the server does for ever, so there is a ceiling
        if (schedules.findByUser_Username(username).stream().filter(s -> Boolean.TRUE.equals(s.getActive())).count()
                >= MAX_ACTIVE_SCHEDULES) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "You can have at most " + MAX_ACTIVE_SCHEDULES + " active schedules. Cancel one first.");
        }
        money.requireCurrency(request.currency());
        BigDecimal amount = money.requireValidAmount(request.amount());
        LocalDateTime firstRun = nextRun(request.cronExpression(), LocalDateTime.now())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "cronExpression: is not a schedule that will ever run"));

        ScheduledTransaction schedule = new ScheduledTransaction();
        schedule.setUser(user);
        schedule.setType(request.type());
        schedule.setCurrency(money.currency());
        schedule.setAmount(amount);
        schedule.setTargetAddress(PaymentType.valueOf(request.type()) == PaymentType.TRANSFER
                ? checkedRecipient(request.targetAddress(), user)
                : null);
        schedule.setCronExpression(request.cronExpression());
        schedule.setActive(true);
        schedule.setNextExecutionTime(firstRun);
        // Someone who has just made it does not need telling that it is coming
        if (!firstRun.isAfter(LocalDateTime.now().plus(ANNOUNCE_AHEAD))) {
            schedule.setNotifiedFor(firstRun);
        }

        PaymentType type = PaymentType.valueOf(request.type());
        // A standing order takes money out later with nobody there, so it is approved now
        ScheduledTransaction saved = inTransaction.execute(status -> {
            if (type != PaymentType.DEPOSIT) {
                Approvals.Action action = type == PaymentType.TRANSFER
                        ? Approvals.Action.TRANSFER : Approvals.Action.WITHDRAW;
                schedule.setApprovalId(approvals.consume(user, Approvals.Terms.payment(action, amount,
                        schedule.getTargetAddress(), schedule.getCronExpression()), approvalId, null));
            }
            return schedules.save(schedule);
        });
        auditLogService.logSuccess(username, "SCHEDULE_CREATED", "Created schedule for " + request.type()
                + " of " + amount.toPlainString() + " " + money.currency(), "system");
        return saved;
    }

    public List<ScheduledTransaction> getUserSchedules(String username) {
        return schedules.findByUser_Username(username);
    }

    public void cancelSchedule(String username, Long scheduleId) {
        // Someone else's schedule looks the same as a missing one
        ScheduledTransaction schedule = schedules.findByIdAndUser_Username(scheduleId, username)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Schedule not found"));
        schedule.setActive(false);
        schedules.save(schedule);
        auditLogService.logSuccess(username, "SCHEDULE_CANCELLED", "Cancelled schedule ID " + scheduleId, "system");
    }

    /** Skips the next run only; the one after it happens as usual. Safe, so it needs no approval. */
    public void skipNext(String username, Long scheduleId) {
        ControlsProperties.requireOn(notices.enabled());
        ScheduledTransaction schedule = schedules.findByIdAndUser_Username(scheduleId, username)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Schedule not found"));
        if (!Boolean.TRUE.equals(schedule.getActive()) || schedules.markSkipNext(scheduleId) != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "This schedule is not active.");
        }
        auditLogService.logSuccess(username, "SCHEDULE_SKIP_NEXT", "Skip the next run of schedule ID " + scheduleId,
                "system");
    }

    @Scheduled(fixedRate = 60000)
    public void executeDueSchedules() {
        executeDueSchedules(LocalDateTime.now());
    }

    /** Runs everything due at the given time. A missed run happens once, not once per missed slot. */
    public void executeDueSchedules(LocalDateTime now) {
        announceUpcoming(now);
        for (ScheduledTransaction schedule : schedules.findDue(now)) {
            try {
                run(schedule, now);
            } catch (RuntimeException e) {
                // Still due, so it is tried again; the idempotency key stops a double payment
                log.error("Schedule {} failed and will be retried", schedule.getId(), e);
            }
        }
    }

    /** One notice for each run of money leaving, however many times this looks at it. */
    private void announceUpcoming(LocalDateTime now) {
        if (!notices.enabled()) {
            return;
        }
        for (ScheduledTransaction schedule : schedules.findToAnnounce(now, now.plus(ANNOUNCE_AHEAD))) {
            try {
                inTransaction.executeWithoutResult(status -> {
                    if (schedules.claimAnnouncement(schedule.getId()) == 1) {
                        notices.add(schedule.getUser().getId(), Notices.Kind.UPCOMING_RUN,
                                describe(schedule) + " runs at " + WHEN.format(schedule.getNextExecutionTime())
                                        + ". You can skip this time.", schedule.getId());
                    }
                });
            } catch (RuntimeException e) {
                log.error("Could not announce schedule {}", schedule.getId(), e);
            }
        }
    }

    private void run(ScheduledTransaction schedule, LocalDateTime now) {
        PaymentCommand payment;
        LocalDateTime next;
        if (!PaymentType.DEPOSIT.name().equals(schedule.getType()) && schedule.getApprovalId() == null) {
            switchOff(schedule, "was never approved");
            return;
        }
        try {
            next = nextRun(schedule.getCronExpression(), now).orElseThrow(IllegalArgumentException::new);
            payment = new PaymentCommand(schedule.getUser().getUsername(),
                    PaymentType.valueOf(schedule.getType()),
                    schedule.getAmount(),
                    schedule.getTargetAddress(),
                    // '/' cannot appear in a client's key, so the two never collide
                    "schedule/" + schedule.getId() + "/" + schedule.getNextExecutionTime(),
                    "system", null, true);
        } catch (ApiException | IllegalArgumentException | NullPointerException e) {
            switchOff(schedule, "is not valid");
            return;
        }
        LocalDateTime due = schedule.getNextExecutionTime();

        if (schedule.isSkipNext()) {
            schedules.clearSkipNext(schedule.getId());
            // Only the one that moves it on says so
            if (schedules.advance(schedule.getId(), due, next) == 1) {
                notices.add(schedule.getUser().getId(), Notices.Kind.RUN_SKIPPED,
                        describe(schedule) + " due " + WHEN.format(due) + " was skipped, as you asked.",
                        schedule.getId());
            }
            return;
        }

        String refusal = null;
        try {
            payments.execute(payment);
        } catch (ApiException | VelocityLimitExceededException refused) {
            // Already in the audit log. This run is skipped; the next one is attempted as usual
            log.info("Schedule {} was refused: {}", schedule.getId(), refused.getMessage());
            refusal = refused.getMessage();
        }
        boolean moved = schedules.advance(schedule.getId(), due, next) == 1;
        if (refusal != null && moved) {
            notices.add(schedule.getUser().getId(), Notices.Kind.RUN_FAILED,
                    describe(schedule) + " due " + WHEN.format(due) + " was not made: " + refusal, schedule.getId());
        }
    }

    private void switchOff(ScheduledTransaction schedule, String why) {
        if (schedules.deactivate(schedule.getId()) == 1) {
            auditLogService.logFailure(schedule.getUser().getUsername(), "SCHEDULE_FAILED",
                    "Schedule " + schedule.getId() + " " + why + " and was switched off", "system");
            notices.add(schedule.getUser().getId(), Notices.Kind.SCHEDULE_OFF,
                    describe(schedule) + " " + why + " and was switched off.", schedule.getId());
        }
    }

    private static String describe(ScheduledTransaction schedule) {
        String to = schedule.getTargetAddress() == null ? "" : " to " + schedule.getTargetAddress();
        BigDecimal amount = schedule.getAmount() == null ? null : Money.format(schedule.getAmount());
        return schedule.getType() + " of " + (amount == null ? "?" : amount.toPlainString()) + " "
                + schedule.getCurrency() + to;
    }

    private static Optional<LocalDateTime> nextRun(String cron, LocalDateTime after) {
        if (cron == null || !CronExpression.isValidExpression(cron)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "cronExpression: is not a valid schedule");
        }
        return Optional.ofNullable(CronExpression.parse(cron).next(after));
    }

    private String checkedRecipient(String recipientName, User sender) {
        if (recipientName == null || recipientName.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "targetAddress: the recipient's username is required");
        }
        User recipient = users.findByUsername(recipientName)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Recipient not found"));
        if (recipient.getId().equals(sender.getId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "You cannot transfer to yourself.");
        }
        return recipient.getUsername();
    }
}
