package com.global.atm_blockchain.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.account.UserRepository;
import com.global.atm_blockchain.auth.ApprovalController;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.common.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the signed-in person does with their own link. Who they are comes from the token only. */
@RestController
@RequestMapping("/api/v1/integration")
public class IntegrationController {

    public record PauseRequest(Boolean paused) {}

    private final IntegrationLinks links;
    private final IntegrationEvents history;
    private final UserRepository users;
    private final ClientIpResolver addresses;
    private final ObjectMapper json;

    public IntegrationController(IntegrationLinks links, IntegrationEvents history, UserRepository users,
                                 ClientIpResolver addresses, ObjectMapper json) {
        this.links = links;
        this.history = history;
        this.users = users;
        this.addresses = addresses;
        this.json = json;
    }

    @GetMapping("/links")
    public List<IntegrationLinks.Link> list(Principal principal) {
        return links.list(user(principal));
    }

    @PostMapping("/links")
    @ResponseStatus(HttpStatus.CREATED)
    public IntegrationLinks.LinkingCode create(Principal principal,
                                               @RequestBody IntegrationLinks.ConsentRequest consent,
                                               @RequestHeader(value = ApprovalController.HEADER, required = false)
                                               String approval, HttpServletRequest request) {
        return links.create(user(principal), consent, approval, addresses.resolve(request));
    }

    @GetMapping("/links/{linkId}")
    public IntegrationLinks.Link get(Principal principal, @PathVariable UUID linkId) {
        return links.get(user(principal), linkId);
    }

    @PatchMapping("/links/{linkId}")
    public IntegrationLinks.Link pause(Principal principal, @PathVariable UUID linkId,
                                       @RequestBody PauseRequest body, HttpServletRequest request) {
        if (body == null || body.paused() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "paused: is required");
        }
        return links.setPaused(user(principal), linkId, body.paused(), addresses.resolve(request));
    }

    @DeleteMapping("/links/{linkId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect(Principal principal, @PathVariable UUID linkId, HttpServletRequest request) {
        links.disconnect(user(principal), linkId, addresses.resolve(request));
    }

    @GetMapping("/events")
    public IntegrationEvents.EventPage events(Principal principal, @RequestParam(required = false) UUID linkId,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        return history.history(user(principal), linkId, status, page, size);
    }

    @PostMapping("/events/{eventId}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public IntegrationEvents.EventView retry(Principal principal, @PathVariable UUID eventId,
                                             HttpServletRequest request) {
        return history.retry(user(principal), eventId, addresses.resolve(request));
    }

    @GetMapping("/summary")
    public JsonNode summary(Principal principal, @RequestParam UUID linkId,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                            @RequestParam(required = false) String bucket) throws Exception {
        return json.readTree(links.series(user(principal), linkId, from, to, bucket));
    }

    private User user(Principal principal) {
        return users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Please log in."));
    }
}
