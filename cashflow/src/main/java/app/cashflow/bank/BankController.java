package app.cashflow.bank;

import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.MDC;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Every endpoint for the link: the business owner's own (with their sign-in), the Demo Bank's
 * (signed, see ServiceAuthFilter) and the health check.
 */
@RestController
public class BankController {

    public record Code(String code) {}

    private final BankLinks links;
    private final BankEvents events;
    private final Db db;
    private final AppProperties.Integration properties;

    public BankController(BankLinks links, BankEvents events, Db db, AppProperties properties) {
        this.links = links;
        this.events = events;
        this.db = db;
        this.properties = properties.integration();
    }

    // ---- The owner ----------------------------------------------------------------------------

    @GetMapping("/api/v1/businesses/{business}/bank-link")
    BankLinks.View view(@AuthenticationPrincipal Long userId, @PathVariable long business) {
        return links.view(userId, business);
    }

    @PostMapping("/api/v1/businesses/{business}/bank-link")
    @ResponseStatus(HttpStatus.CREATED)
    BankLinks.View connect(@AuthenticationPrincipal Long userId, @PathVariable long business,
                           @RequestBody Code body) {
        return links.connect(userId, business, body == null ? null : body.code());
    }

    @DeleteMapping("/api/v1/businesses/{business}/bank-link")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(@AuthenticationPrincipal Long userId, @PathVariable long business) {
        links.disconnect(userId, business);
    }

    // ---- The bank (signed) ----------------------------------------------------------------------

    @PostMapping("/api/v1/service/events")
    ResponseEntity<BankEvents.Receipt> receive(@RequestBody JsonNode body) {
        BankEvents.Receipt receipt = events.receive(events.read(body), MDC.get(TraceFilter.MDC_KEY));
        return ResponseEntity.status(receipt.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED).body(receipt);
    }

    @GetMapping("/api/v1/service/links/{linkId}/summary")
    BankEvents.DaySummary day(@PathVariable UUID linkId,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return events.day(linkId, date);
    }

    @GetMapping("/api/v1/service/links/{linkId}/series")
    BankEvents.Series series(@PathVariable UUID linkId,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                             @RequestParam(required = false) String bucket) {
        return events.series(linkId, from, to, bucket);
    }

    @PostMapping("/api/v1/service/links/{linkId}/disconnect")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnectedByBank(@PathVariable UUID linkId) {
        links.disconnectedByBank(linkId);
    }

    // ---- Anyone ---------------------------------------------------------------------------------

    /** Says almost nothing: whether the database answers and whether the connection is on, off or set up wrongly. */
    @GetMapping("/api/v1/health")
    ResponseEntity<Map<String, String>> health() {
        boolean database;
        try {
            database = Integer.valueOf(1).equals(db.sql("select 1").query(Integer.class).single());
        } catch (RuntimeException down) {
            database = false;
        }
        Map<String, String> body = new LinkedHashMap<>();
        body.put("status", database ? "UP" : "DOWN");
        body.put("database", database ? "UP" : "DOWN");
        body.put("integration", !properties.enabled() ? "OFF" : properties.configured() ? "ON" : "MISCONFIGURED");
        return ResponseEntity.status(database ? 200 : 503).body(body);
    }
}
