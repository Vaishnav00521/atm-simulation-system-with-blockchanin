package com.global.atm_blockchain.ledger;

import com.global.atm_blockchain.security.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/** Checks the chain now and then, and records where it ends outside the database. */
@Component
public class LedgerJobs {

    private static final Logger log = LoggerFactory.getLogger(LedgerJobs.class);

    private final LedgerVerifier verifier;
    private final CheckpointStore checkpoints;
    private final AuditLogService audit;

    public LedgerJobs(LedgerVerifier verifier, CheckpointStore checkpoints, AuditLogService audit) {
        this.verifier = verifier;
        this.checkpoints = checkpoints;
        this.audit = audit;
    }

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "${app.ledger.verify-interval:PT15M}")
    public LedgerVerifier.Report verifyAndCheckpoint() {
        LedgerVerifier.Report report = verifier.verify();
        if (!report.intact()) {
            // A damaged chain is never checkpointed: the last good record stays the last one
            log.error("LEDGER VERIFICATION FAILED: {}", String.join("; ", report.problems()));
            audit.logFailure("(system)", "LEDGER_VERIFY_FAILED", report.problems().getFirst(), "system");
            return report;
        }
        List<Checkpoint> kept = checkpoints.read();
        if (report.entries() > 0 && (kept.isEmpty() || kept.getLast().seq() < report.entries())) {
            checkpoints.append(new Checkpoint(report.entries(), report.headHash(), Instant.now()));
        }
        log.info("Ledger verified: {} entries", report.entries());
        return report;
    }
}
