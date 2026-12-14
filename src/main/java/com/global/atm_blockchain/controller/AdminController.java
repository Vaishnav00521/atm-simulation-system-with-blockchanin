package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.ledger.LedgerVerifier;
import com.global.atm_blockchain.security.AuditLogService;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

/** For the administrator only; see SecurityConfig. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final LedgerVerifier verifier;
    private final AuditLogService audit;

    public AdminController(LedgerVerifier verifier, AuditLogService audit) {
        this.verifier = verifier;
        this.audit = audit;
    }

    /** Checks the whole hash chain and every balance, now. */
    @GetMapping("/ledger/verify")
    public LedgerVerifier.Report verify(Principal principal) {
        LedgerVerifier.Report report = verifier.verify();
        audit.logSuccess(principal.getName(), "LEDGER_VERIFY",
                report.intact() ? "Intact, " + report.entries() + " entries" : "PROBLEMS FOUND", "system");
        return report;
    }
}
