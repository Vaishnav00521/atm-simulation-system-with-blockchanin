package app.cashflow.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class ApiErrorsTest {

    /** The database quotes the clashing values in its second line; they can be a phone number. */
    @Test
    void aClashIsLoggedWithoutTheValuesThatClashed(CapturedOutput output) {
        new ApiErrors().conflict(new DataIntegrityViolationException("insert failed", new RuntimeException(
                "ERROR: duplicate key value violates unique constraint \"users_phone_key\"\n"
                        + "  Detail: Key (phone)=(+919876543210) already exists.")));

        assertThat(output).contains("users_phone_key").doesNotContain("9876543210");
    }
}
