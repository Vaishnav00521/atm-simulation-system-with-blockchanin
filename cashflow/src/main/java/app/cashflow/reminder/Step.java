package app.cashflow.reminder;

import java.time.LocalDate;
import java.util.Optional;

/** When reminders fall: days relative to the due date. */
enum Step {
    EARLY(-14), DUE_SOON(-3), DUE_TODAY(0), OVERDUE_7(7), OVERDUE_15(15), OVERDUE_30(30);

    private final int offset;

    Step(int offset) {
        this.offset = offset;
    }

    /** The latest step reached; an earlier one that was missed is not sent afterwards. */
    static Optional<Step> at(LocalDate dueDate, LocalDate today) {
        Step reached = null;
        for (Step step : values()) {
            if (step != EARLY && !today.isBefore(dueDate.plusDays(step.offset))) {
                reached = step;
            }
        }
        return Optional.ofNullable(reached);
    }
}
