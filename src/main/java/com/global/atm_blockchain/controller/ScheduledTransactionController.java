package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.dto.ScheduleRequest;
import com.global.atm_blockchain.dto.ScheduleResponse;
import com.global.atm_blockchain.service.ScheduledTransactionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/schedules")
public class ScheduledTransactionController {

    private final ScheduledTransactionService scheduledTransactionService;

    public ScheduledTransactionController(ScheduledTransactionService scheduledTransactionService) {
        this.scheduledTransactionService = scheduledTransactionService;
    }

    @GetMapping
    public List<ScheduleResponse> getSchedules(Principal principal) {
        return scheduledTransactionService.getUserSchedules(principal.getName()).stream()
                .map(ScheduleResponse::from)
                .toList();
    }

    @PostMapping
    public ScheduleResponse createSchedule(Principal principal, @Valid @RequestBody ScheduleRequest request,
                                           @RequestHeader(value = ApprovalController.HEADER, required = false)
                                           String approval) {
        return ScheduleResponse.from(
                scheduledTransactionService.createSchedule(principal.getName(), request, approval));
    }

    @DeleteMapping("/{id}")
    public Map<String, String> cancelSchedule(Principal principal, @PathVariable Long id) {
        scheduledTransactionService.cancelSchedule(principal.getName(), id);
        return Map.of("message", "Schedule cancelled successfully");
    }
}
