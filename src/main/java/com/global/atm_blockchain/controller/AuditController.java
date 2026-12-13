package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.repository.AuditEventRepository;
import com.global.atm_blockchain.security.AuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AuditController — Exposes the immutable audit log to the frontend.
 *
 * All events (login, logout, deposit, withdraw, security changes, rate limits)
 * are stored by AuditLogService and surfaced here for the Account Activity page.
 */
@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private static final int MAX_PAGE_SIZE = 100;

    private final AuditEventRepository auditEventRepository;

    public AuditController(AuditEventRepository auditEventRepository) {
        this.auditEventRepository = auditEventRepository;
    }

    /**
     * GET /api/audit/events
     * Returns paginated audit events for the authenticated user.
     * Query params: page (0-indexed), size (default 20, at most 100), action (optional filter)
     */
    @GetMapping("/events")
    public Map<String, Object> getAuditEvents(
            Principal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String action) {

        String username = principal.getName();
        PageRequest pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by("timestamp").descending());

        Page<AuditEvent> eventPage = (action != null && !action.isEmpty())
                ? auditEventRepository.findByUsernameAndActionContainingIgnoreCaseOrderByTimestampDesc(
                        username, action, pageable)
                : auditEventRepository.findByUsernameOrderByTimestampDesc(username, pageable);

        List<Map<String, Object>> events = eventPage.getContent().stream().map(e -> {
            Map<String, Object> ev = new HashMap<>();
            ev.put("id",        e.getId());
            ev.put("action",    e.getAction());
            ev.put("detail",    e.getDetail());
            ev.put("timestamp", e.getTimestamp());
            ev.put("ipAddress", e.getIpAddress());
            ev.put("outcome",   e.getOutcome());
            return ev;
        }).toList();

        Map<String, Object> response = new HashMap<>();
        response.put("events",      events);
        response.put("totalPages",  eventPage.getTotalPages());
        response.put("totalEvents", eventPage.getTotalElements());
        response.put("currentPage", pageable.getPageNumber());
        return response;
    }
}
