package app.cashflow.bank;

import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What the Demo Bank tells us, and what we can say back about it. An event is kept once, by its id,
 * and never changed. Nothing here logs an amount.
 */
@Service
public class BankEvents {

    private static final Logger log = LoggerFactory.getLogger(BankEvents.class);

    public record Data(String kind, JsonNode amount, String currency, JsonNode balanceAfter) {

        /** Read as it was sent: a JSON number is not accepted where the contract says a string. */
        String amountText() {
            return text(amount);
        }

        String balanceAfterText() {
            return text(balanceAfter);
        }

        private static String text(JsonNode node) {
            return node != null && node.isTextual() ? node.asText() : null;
        }
    }

    public record Event(UUID eventId, UUID linkId, String type, Instant occurredAt, Long sequence, Data data) {}

    public record Receipt(UUID eventId, boolean duplicate) {}

    private static final Set<String> MONEY_IN = Set.of("DEPOSIT", "TRANSFER_IN");
    private static final Set<String> KINDS = Set.of("DEPOSIT", "WITHDRAWAL", "TRANSFER_OUT", "TRANSFER_IN");
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,17}\\.[0-9]{2}");
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    /** Enough for a year of days, and no more than one request should be asked to add up. */
    private static final int MAX_DAYS = 366;

    private static final Set<String> EVENT_FIELDS = Set.of("eventId", "linkId", "type", "occurredAt", "sequence", "data");
    private static final Set<String> DATA_FIELDS = Set.of("kind", "amount", "currency", "balanceAfter");

    private final Db db;
    private final BankLinks links;
    private final ObjectMapper json;

    public BankEvents(Db db, BankLinks links, ObjectMapper json) {
        this.db = db;
        this.links = links;
        this.json = json;
    }

    /**
     * Reads an event, and refuses one with a field it was not agreed to carry. A name or a note arriving
     * here would be a mistake on the bank's side, and it is better that it fails loudly than that it is
     * quietly dropped or quietly kept. (Spring turns off Jackson's own check, so it is made here.)
     */
    public Event read(JsonNode body) {
        if (body == null || !body.isObject() || !body.path("data").isObject()) {
            throw ApiException.badRequest("The body is not an event");
        }
        body.fieldNames().forEachRemaining(name -> {
            if (!EVENT_FIELDS.contains(name)) {
                throw ApiException.badRequest("Unexpected field: " + name);
            }
        });
        body.path("data").fieldNames().forEachRemaining(name -> {
            if (!DATA_FIELDS.contains(name)) {
                throw ApiException.badRequest("Unexpected field: data." + name);
            }
        });
        try {
            return json.treeToValue(body, Event.class);
        } catch (Exception malformed) {
            throw ApiException.badRequest("The body is not an event");
        }
    }

    /** @return the receipt, and whether it was already held */
    public Receipt receive(Event event, String traceId) {
        check(event);
        BankLinks.Active link = links.active(event.linkId()).orElseThrow(() -> ApiException.notFound("Link"));
        // Something the person did not agree to share is not kept, however it arrived
        if (event.data().balanceAfterText() != null && !link.scopes().contains("BALANCE")) {
            throw unprocessable("balanceAfter was not agreed to");
        }
        try {
            db.sql("""
                            insert into bank_events (event_id, link_id, sequence, kind, amount, currency, balance_after,
                                                     occurred_at, received_at, trace_id)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(event.eventId(), event.linkId(), event.sequence(), event.data().kind(),
                            new BigDecimal(event.data().amountText()), event.data().currency(),
                            event.data().balanceAfterText() == null ? null : new BigDecimal(event.data().balanceAfterText()),
                            OffsetDateTime.ofInstant(event.occurredAt(), ZoneOffset.UTC), db.now(), traceId)
                    .update();
        } catch (DuplicateKeyException seenBefore) {
            log.info("Event already held: eventId={} linkId={}", event.eventId(), event.linkId());
            return new Receipt(event.eventId(), true);
        }
        log.info("Event stored: eventId={} linkId={} kind={}", event.eventId(), event.linkId(), event.data().kind());
        return new Receipt(event.eventId(), false);
    }

    private static void check(Event event) {
        if (event == null || event.eventId() == null || event.linkId() == null || event.occurredAt() == null
                || event.sequence() == null || event.sequence() < 1 || event.data() == null) {
            throw unprocessable("eventId, linkId, occurredAt, sequence and data are required");
        }
        if (!"transaction.completed".equals(event.type())) {
            throw unprocessable("type: is not one this service knows");
        }
        Data data = event.data();
        if (data.kind() == null || !KINDS.contains(data.kind())) {
            throw unprocessable("kind: is not one this service knows");
        }
        if (data.amountText() == null || !AMOUNT.matcher(data.amountText()).matches()
                || new BigDecimal(data.amountText()).signum() <= 0) {
            throw unprocessable("amount: must be a decimal string with two places, above zero");
        }
        if (data.currency() == null || !CURRENCY.matcher(data.currency()).matches()) {
            throw unprocessable("currency: must be three capital letters");
        }
        if (data.balanceAfter() != null && !data.balanceAfter().isNull()
                && (data.balanceAfterText() == null || !AMOUNT.matcher(data.balanceAfterText()).matches())) {
            throw unprocessable("balanceAfter: must be a decimal string with two places");
        }
    }

    private static ApiException unprocessable(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }

    // ---- What the bank may ask --------------------------------------------------------------

    public record DaySummary(LocalDate date, int count, String moneyIn, String moneyOut, long lastSequence) {}

    /** One calendar day in India, as the bank counts its own. */
    public DaySummary day(UUID linkId, LocalDate date) {
        links.known(linkId);
        List<Row> rows = rows(linkId, date, date);
        BigDecimal in = BigDecimal.ZERO;
        BigDecimal out = BigDecimal.ZERO;
        long last = 0;
        for (Row row : rows) {
            if (MONEY_IN.contains(row.kind())) {
                in = in.add(row.amount());
            } else {
                out = out.add(row.amount());
            }
            last = Math.max(last, row.sequence());
        }
        return new DaySummary(date, rows.size(), money(in), money(out), last);
    }

    public record Point(LocalDate start, String moneyIn, String moneyOut, String net) {}

    public record Totals(String moneyIn, String moneyOut, String net) {}

    public record Series(String currency, String bucket, List<Point> points, Totals totals) {}

    /** Money in and out over time, one point per bucket, oldest first, empty buckets included. */
    public Series series(UUID linkId, LocalDate from, LocalDate to, String bucket) {
        links.known(linkId);
        String size = bucket == null || bucket.isBlank() ? "DAY" : bucket.toUpperCase(Locale.ROOT);
        if (!Set.of("DAY", "WEEK", "MONTH").contains(size)) {
            throw ApiException.badRequest("bucket: must be DAY, WEEK or MONTH");
        }
        LocalDate last = to == null ? db.today() : to;
        LocalDate first = from == null ? last.minusDays(29) : from;
        if (first.isAfter(last) || ChronoUnit.DAYS.between(first, last) > MAX_DAYS) {
            throw ApiException.badRequest("from and to: must be in order and no more than a year apart");
        }
        Map<LocalDate, BigDecimal[]> buckets = new LinkedHashMap<>();
        for (LocalDate start = startOf(first, size); !start.isAfter(last); start = next(start, size)) {
            buckets.put(start, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        }
        for (Row row : rows(linkId, first, last)) {
            BigDecimal[] sums = buckets.get(startOf(row.day(), size));
            int side = MONEY_IN.contains(row.kind()) ? 0 : 1;
            sums[side] = sums[side].add(row.amount());
        }
        List<Point> points = new ArrayList<>();
        BigDecimal totalIn = BigDecimal.ZERO;
        BigDecimal totalOut = BigDecimal.ZERO;
        for (Map.Entry<LocalDate, BigDecimal[]> entry : buckets.entrySet()) {
            BigDecimal in = entry.getValue()[0];
            BigDecimal out = entry.getValue()[1];
            points.add(new Point(entry.getKey(), money(in), money(out), money(in.subtract(out))));
            totalIn = totalIn.add(in);
            totalOut = totalOut.add(out);
        }
        String currency = db.sql("select currency from bank_events where link_id = ? order by id desc limit 1")
                .params(linkId).query(String.class).optional().orElse("INR");
        return new Series(currency, size, points,
                new Totals(money(totalIn), money(totalOut), money(totalIn.subtract(totalOut))));
    }

    private record Row(String kind, BigDecimal amount, long sequence, LocalDate day) {}

    /** Events whose Indian calendar day lies in the range, both ends included. */
    private List<Row> rows(UUID linkId, LocalDate from, LocalDate to) {
        OffsetDateTime start = from.atStartOfDay(Db.INDIA).toOffsetDateTime();
        OffsetDateTime end = to.plusDays(1).atStartOfDay(Db.INDIA).toOffsetDateTime();
        return db.sql("""
                        select kind, amount, sequence, occurred_at from bank_events
                        where link_id = ? and occurred_at >= ? and occurred_at < ?""")
                .params(linkId, start, end)
                .query((rs, n) -> new Row(rs.getString("kind"), rs.getBigDecimal("amount"), rs.getLong("sequence"),
                        rs.getObject("occurred_at", OffsetDateTime.class).atZoneSameInstant(Db.INDIA).toLocalDate()))
                .list();
    }

    private static LocalDate startOf(LocalDate day, String bucket) {
        return switch (bucket) {
            case "WEEK" -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case "MONTH" -> day.withDayOfMonth(1);
            default -> day;
        };
    }

    private static LocalDate next(LocalDate start, String bucket) {
        return switch (bucket) {
            case "WEEK" -> start.plusWeeks(1);
            case "MONTH" -> start.plusMonths(1);
            default -> start.plusDays(1);
        };
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
