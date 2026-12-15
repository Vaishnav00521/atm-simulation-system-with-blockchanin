package com.global.atm_blockchain.schedule;

import com.global.atm_blockchain.auth.ApprovalController;
import com.global.atm_blockchain.config.properties.ControlsProperties;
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
    private final RepeatSuggestions suggestions;
    private final ControlsProperties switches;

    public ScheduledTransactionController(ScheduledTransactionService scheduledTransactionService,
                                          RepeatSuggestions suggestions, ControlsProperties switches) {
        this.scheduledTransactionService = scheduledTransactionService;
        this.suggestions = suggestions;
        this.switches = switches;
    }

    /**
     * Transfers made to the same person, for a similar amount, on a similar day, three months
     * running. Only an offer: making the schedule still needs the person's approval.
     */
    @GetMapping("/suggestions")
    public List<RepeatFinder.Suggestion> suggestions(Principal principal) {
        ControlsProperties.requireOn(switches.insights());
        return suggestions.of(principal.getName());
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

    /** Skips the next run only. It needs no approval: it can only keep money where it is. */
    @PostMapping("/{id}/skip-next")
    public Map<String, Boolean> skipNext(Principal principal, @PathVariable Long id) {
        scheduledTransactionService.skipNext(principal.getName(), id);
        return Map.of("skipNext", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> cancelSchedule(Principal principal, @PathVariable Long id) {
        scheduledTransactionService.cancelSchedule(principal.getName(), id);
        return Map.of("message", "Schedule cancelled successfully");
    }
}
