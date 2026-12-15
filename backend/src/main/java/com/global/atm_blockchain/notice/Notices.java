package com.global.atm_blockchain.notice;

import com.global.atm_blockchain.config.properties.ControlsProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Things a person should know that are not attacks: a payment coming up, a run that did not
 * happen, a limit that is about to change. They sit beside the fraud alerts and, like them, are
 * written once and can only be marked as read.
 */
@Service
public class Notices {

    public enum Kind { UPCOMING_RUN, RUN_SKIPPED, RUN_FAILED, SCHEDULE_OFF, LIMIT_CHANGED }

    public record Notice(long id, String kind, String detail, Long scheduleId, Instant createdAt, Instant readAt) {}

    /** Delivered to the person's open screens, after the commit if there is one. */
    public record Added(String username) {}

    private static final int DETAIL_LENGTH = 255;

    private static final RowMapper<Notice> NOTICE = (row, n) -> {
        OffsetDateTime read = row.getObject("read_at", OffsetDateTime.class);
        return new Notice(row.getLong("id"), row.getString("kind"), row.getString("detail"),
                row.getObject("schedule_id", Long.class),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                read == null ? null : read.toInstant());
    };

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final boolean on;

    public Notices(DataSource dataSource, ApplicationEventPublisher events, ControlsProperties switches) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.events = events;
        this.on = switches.notices();
    }

    /** Whether new notices are written. Those already written can still be read. */
    public boolean enabled() {
        return on;
    }

    public void add(long userId, Kind kind, String detail, Long scheduleId) {
        if (!on) {
            return;
        }
        String text = detail.length() <= DETAIL_LENGTH ? detail : detail.substring(0, DETAIL_LENGTH);
        String username = jdbc.queryForObject("""
                        with added as (
                            insert into notices (user_id, kind, detail, schedule_id) values (?, ?, ?, ?)
                            returning user_id)
                        select u.username from users u join added a on a.user_id = u.id""",
                String.class, userId, kind.name(), text, scheduleId);
        events.publishEvent(new Added(username));
    }

    public List<Notice> of(String username, int page, int size) {
        return jdbc.query("""
                        select n.id, n.kind, n.detail, n.schedule_id, n.created_at, n.read_at
                        from notices n join users u on u.id = n.user_id
                        where u.username = ? order by n.created_at desc, n.id desc limit ? offset ?""",
                NOTICE, username, size, (long) page * size);
    }

    public long unseen(String username) {
        return jdbc.queryForObject("""
                select count(*) from notices n join users u on u.id = n.user_id
                where u.username = ? and n.read_at is null""", Long.class, username);
    }

    /** False if there is no such notice of this person's: someone else's looks the same as none. */
    public boolean markRead(String username, long id) {
        jdbc.update("""
                update notices set read_at = coalesce(read_at, now())
                where id = ? and user_id = (select id from users where username = ?)""", id, username);
        return jdbc.queryForObject("""
                select count(*) from notices where id = ? and user_id = (select id from users where username = ?)""",
                Integer.class, id, username) == 1;
    }
}
