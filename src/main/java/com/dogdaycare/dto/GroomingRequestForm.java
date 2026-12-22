package com.dogdaycare.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

@Getter
@Setter
public class GroomingRequestForm extends GroomingEstimateRequest {

    // --------------------------------------------------
    // Customer information
    // --------------------------------------------------

    @NotBlank(message = "Client name is required.")
    @Size(max = 255, message = "Client name is too long.")
    private String clientName;

    @NotBlank(message = "Email is required.")
    @Email(message = "Please enter a valid email address.")
    @Size(max = 255, message = "Email address is too long.")
    private String clientEmail;

    @NotBlank(message = "Phone number is required.")
    @Size(max = 30, message = "Phone number is too long.")
    private String clientPhone;

    // --------------------------------------------------
    // Dog information
    // --------------------------------------------------

    @NotBlank(message = "Dog name is required.")
    @Size(max = 255, message = "Dog name is too long.")
    private String dogName;

    private boolean muzzleRequired = false;

    @Size(
            max = 250,
            message = "Your notes cannot exceed 250 characters."
    )
    private String customerNote;

    // --------------------------------------------------
    // Vaccine record
    // --------------------------------------------------

    private MultipartFile vaccineRecord;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate vaccineExpirationDate;

    // --------------------------------------------------
    // Additional validation
    // --------------------------------------------------

    @AssertTrue(
            message = "Phone number must contain exactly 10 digits."
    )
    public boolean isPhoneDigitCountValid() {

        if (clientPhone == null || clientPhone.isBlank()) {
            return true;
        }

        // Match the existing evaluation phone validation.
        if (!clientPhone.matches("^[0-9().\\s-]+$")) {
            return false;
        }

        String digits = clientPhone.replaceAll("\\D", "");

        return digits.length() == 10;
    }

    @AssertTrue(
            message = "Please provide an expiration date for the uploaded vaccine record."
    )
    public boolean isVaccineExpirationProvided() {

        if (vaccineRecord == null || vaccineRecord.isEmpty()) {
            return true;
        }

        return vaccineExpirationDate != null;
    }
}