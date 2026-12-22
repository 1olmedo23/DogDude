package com.dogdaycare.model;

import com.dogdaycare.dto.GroomingEstimateRequest;
import com.dogdaycare.dto.GroomingRequestForm;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class GroomingRequestFormValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setup() {
        validatorFactory =
                Validation.buildDefaultValidatorFactory();

        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void cleanup() {
        validatorFactory.close();
    }

    // --------------------------------------------------
    // TEST 1: Valid pricing estimate
    // --------------------------------------------------

    @Test
    void acceptsValidGroomingEstimate() {

        GroomingEstimateRequest request =
                new GroomingEstimateRequest();

        request.setWeightRange(
                GroomingWeightRange.LBS_75_100
        );

        request.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        request.setAddOns(List.of(
                GroomingAddOn.HAIRCUT,
                GroomingAddOn.NAIL_TRIM_AND_GRIND
        ));

        assertThat(validator.validate(request))
                .isEmpty();
    }

    // --------------------------------------------------
    // TEST 2: Required pricing inputs
    // --------------------------------------------------

    @Test
    void rejectsMissingWeightRangeAndCoatType() {

        GroomingEstimateRequest request =
                new GroomingEstimateRequest();

        Set<String> violations =
                violationFields(request);

        assertThat(violations)
                .containsExactlyInAnyOrder(
                        "weightRange",
                        "coatType"
                );
    }

    // --------------------------------------------------
    // TEST 3: Invalid add-on values
    // --------------------------------------------------

    @Test
    void rejectsNullAddOnSelections() {

        GroomingEstimateRequest request =
                new GroomingEstimateRequest();

        request.setWeightRange(
                GroomingWeightRange.LBS_75_100
        );

        request.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        request.setAddOns(null);

        assertThat(violationFields(request))
                .contains("addOns");

        request.setAddOns(Arrays.asList(
                GroomingAddOn.HAIRCUT,
                null
        ));

        assertThat(validator.validate(request))
                .isNotEmpty();
    }

    // --------------------------------------------------
    // TEST 4: Request without vaccine upload
    // --------------------------------------------------

    @Test
    void acceptsValidFormWithoutVaccineUpload() {

        GroomingRequestForm form = validForm();

        assertThat(validator.validate(form))
                .isEmpty();
    }

    // --------------------------------------------------
    // TEST 5: Invalid customer information
    // --------------------------------------------------

    @Test
    void rejectsInvalidCustomerInformationAndNotes() {

        GroomingRequestForm form = validForm();

        form.setClientName(" ");
        form.setClientEmail("invalid-email");
        form.setClientPhone("206555123");
        form.setDogName("");
        form.setCustomerNote("a".repeat(251));

        assertThat(violationFields(form))
                .containsExactlyInAnyOrder(
                        "clientName",
                        "clientEmail",
                        "phoneDigitCountValid",
                        "dogName",
                        "customerNote"
                );
    }

    // --------------------------------------------------
    // TEST 6: Vaccine upload requires expiration date
    // --------------------------------------------------

    @Test
    void requiresExpirationDateWhenVaccineIsUploaded() {

        GroomingRequestForm form = validForm();

        MockMultipartFile vaccineFile =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.pdf",
                        "application/pdf",
                        "test document".getBytes(
                                java.nio.charset.StandardCharsets.UTF_8
                        )
                );

        form.setVaccineRecord(vaccineFile);

        assertThat(violationFields(form))
                .contains("vaccineExpirationProvided");

        form.setVaccineExpirationDate(
                LocalDate.of(2027, 12, 20)
        );

        assertThat(validator.validate(form))
                .isEmpty();
    }

    // --------------------------------------------------
    // Helpers
    // --------------------------------------------------

    private GroomingRequestForm validForm() {

        GroomingRequestForm form =
                new GroomingRequestForm();

        form.setClientName("Jane Smith");
        form.setClientEmail("jane@test.local");
        form.setClientPhone("(206) 555-1234");
        form.setDogName("Buddy");

        form.setWeightRange(
                GroomingWeightRange.LBS_75_100
        );

        form.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        form.setAddOns(List.of(
                GroomingAddOn.HAIRCUT
        ));

        form.setMuzzleRequired(false);
        form.setCustomerNote("Please call before scheduling.");

        return form;
    }

    private <T> Set<String> violationFields(T object) {

        return validator.validate(object)
                .stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }
}