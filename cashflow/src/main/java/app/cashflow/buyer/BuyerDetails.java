package app.cashflow.buyer;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** What is typed in, or read from a spreadsheet, about a buyer. */
public record BuyerDetails(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 20) String phone,
        @Email @Size(max = 150) String email,
        @Pattern(regexp = "|\\d{2}[A-Z0-9]{13}", message = "is not a 15-character GSTIN") String gstin,
        @Pattern(regexp = "en|hi") String language,
        boolean writtenAgreement,
        @Min(0) @Max(365) Integer paymentDays,
        boolean noReminders) {}
