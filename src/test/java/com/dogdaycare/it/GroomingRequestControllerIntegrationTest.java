package com.dogdaycare.it;

import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingCoatType;
import com.dogdaycare.model.GroomingWeightRange;
import com.dogdaycare.service.GroomingPricingService;
import com.dogdaycare.service.GroomingRequestService;
import com.dogdaycare.service.GroomingRequestService.SubmissionResult;
import com.dogdaycare.service.GroomingDocumentService.InvalidDocumentException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import com.dogdaycare.service.GroomingCustomerIdentificationService;
import com.dogdaycare.service.GroomingCustomerIdentificationService.CustomerMatch;
import com.dogdaycare.service.GroomingCustomerIdentificationService.MatchType;
import com.dogdaycare.service.GroomingVaccineEligibilityService;

import java.io.IOException;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.*;

import static org.springframework.test.web.servlet.request
        .MockMvcRequestBuilders.*;

import static org.springframework.test.web.servlet.result
        .MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GroomingRequestControllerIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private GroomingPricingService pricingService;

    @MockBean
    private GroomingRequestService requestService;

    @MockBean
    private GroomingCustomerIdentificationService
            identificationService;

    @MockBean
    private GroomingVaccineEligibilityService
            vaccineEligibilityService;

    private static final String VALID_ESTIMATE = """
            {
                "weightRange": "LBS_75_100",
                "coatType": "FLUFFY_LONG",
                "addOns": [
                    "HAIRCUT",
                    "NAIL_TRIM_AND_GRIND"
                ]
            }
            """;

    private static final String VALID_VACCINE_CHECK = """
        {
            "clientName": "Test Customer",
            "clientEmail": "customer@test.local",
            "clientPhone": "(206) 555-1234",
            "dogName": "Buddy",
            "weightRange": "LBS_75_100",
            "coatType": "FLUFFY_LONG",
            "addOns": []
        }
        """;

    @BeforeEach
    void setup() throws IOException {

        var estimate =
                pricingService.calculateEstimate(
                        GroomingWeightRange.LBS_75_100,
                        GroomingCoatType.FLUFFY_LONG,
                        List.of(
                                GroomingAddOn.HAIRCUT,
                                GroomingAddOn.NAIL_TRIM_AND_GRIND
                        )
                );

        SubmissionResult result =
                new SubmissionResult(
                        100L,
                        estimate
                );

        when(
                requestService.submitPublicRequest(
                        any(GroomingRequestForm.class)
                )
        ).thenReturn(result);

        when(
                requestService.submitAuthenticatedRequest(
                        anyString(),
                        any(GroomingRequestForm.class)
                )
        ).thenReturn(result);
    }

    // ==========================================
    // Estimate endpoint
    // ==========================================

    @Test
    void anonymousUserCanCalculateEstimate()
            throws Exception {

        mvc.perform(
                        post("/grooming/estimate")
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(VALID_ESTIMATE)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(
                        jsonPath("$.items[0].serviceCode")
                                .value("BASE_GROOMING")
                )
                .andExpect(
                        jsonPath("$.total.minimum")
                                .value(165)
                )
                .andExpect(
                        jsonPath("$.total.maximum")
                                .value(260)
                );

        verifyNoInteractions(requestService);
    }

    @Test
    void estimateRejectsConflictingNailServices()
            throws Exception {

        String request = """
                {
                    "weightRange": "LBS_75_100",
                    "coatType": "FLUFFY_LONG",
                    "addOns": [
                        "NAIL_TRIM",
                        "NAIL_GRIND"
                    ]
                }
                """;

        mvc.perform(
                        post("/grooming/estimate")
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(request)
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());

        verifyNoInteractions(requestService);
    }

    @Test
    void estimateRejectsInvalidJson()
            throws Exception {

        mvc.perform(
                        post("/grooming/estimate")
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("{invalid json")
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());

        verifyNoInteractions(requestService);
    }

    @Test
    void estimateRequiresCsrfToken()
            throws Exception {

        mvc.perform(
                        post("/grooming/estimate")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(VALID_ESTIMATE)
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(requestService);
    }

    // ==========================================
    // Submission endpoint
    // ==========================================

    @Test
    void anonymousUserCanSubmitGroomingRequest()
            throws Exception {

        MockMultipartFile vaccineRecord =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.pdf",
                        "application/pdf",
                        "%PDF-1.7 test".getBytes()
                );

        mvc.perform(
                        validMultipart()
                                .file(vaccineRecord)
                                .param(
                                        "vaccineExpirationDate",
                                        "2099-12-31"
                                )
                                .with(csrf().asHeader())
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").exists())
                .andExpect(
                        jsonPath("$.estimate.total.minimum")
                                .value(165)
                )
                .andExpect(
                        jsonPath("$.estimate.total.maximum")
                                .value(260)
                )
                .andExpect(
                        jsonPath("$.requestId").doesNotExist()
                )
                .andExpect(
                        jsonPath("$.customerId").doesNotExist()
                );

        verify(requestService).submitPublicRequest(
                argThat(form ->
                        form.getVaccineRecord() != null
                                && !form.getVaccineRecord().isEmpty()
                                && "vaccine.pdf".equals(
                                form.getVaccineRecord()
                                        .getOriginalFilename()
                        )
                )
        );

        verify(requestService, never())
                .submitAuthenticatedRequest(
                        anyString(),
                        any()
                );
    }

    @Test
    void authenticatedCustomerUsesSessionIdentity()
            throws Exception {

        mvc.perform(
                        validMultipart()
                                .with(
                                        user("customer@test.local")
                                                .roles("CUSTOMER")
                                )
                                .with(csrf().asHeader())
                )
                .andExpect(status().isCreated());

        verify(requestService)
                .submitAuthenticatedRequest(
                        eq("customer@test.local"),
                        any(GroomingRequestForm.class)
                );

        verify(requestService, never())
                .submitPublicRequest(any());
    }

    @Test
    void staffAccountUsesPublicSubmissionWorkflow()
            throws Exception {

        mvc.perform(
                        validMultipart()
                                .with(
                                        user("admin@test.local")
                                                .roles("ADMIN")
                                )
                                .with(csrf().asHeader())
                )
                .andExpect(status().isCreated());

        verify(requestService)
                .submitPublicRequest(
                        any(GroomingRequestForm.class)
                );

        verify(requestService, never())
                .submitAuthenticatedRequest(
                        anyString(),
                        any()
                );
    }

    @Test
    void submissionRequiresCsrfToken()
            throws Exception {

        mvc.perform(validMultipart())
                .andExpect(status().isForbidden());

        verifyNoInteractions(requestService);
    }

    @Test
    void submissionRejectsNotesOver250Characters()
            throws Exception {

        mvc.perform(
                        validMultipart()
                                .param(
                                        "customerNote",
                                        "A".repeat(251)
                                )
                                .with(csrf().asHeader())
                )
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.fieldErrors.customerNote")
                                .exists()
                );

        verifyNoInteractions(requestService);
    }

    @Test
    void submissionRejectsUnsupportedFields()
            throws Exception {

        mvc.perform(
                        validMultipart()
                                .param("status", "SCHEDULED")
                                .param("minimumPrice", "1.00")
                                .with(csrf().asHeader())
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());

        verifyNoInteractions(requestService);
    }

    @Test
    void submissionHandlesServiceValidationFailure()
            throws Exception {

        when(
                requestService.submitPublicRequest(any())
        ).thenThrow(
                new IllegalArgumentException(
                        "Internal customer eligibility information"
                )
        );

        mvc.perform(
                        validMultipart()
                                .with(csrf().asHeader())
                )
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message").value(
                                "Please check your grooming request information. "
                                        + "If a current vaccine record is required, "
                                        + "please upload the record and include "
                                        + "its expiration date."
                        )
                );
    }

    @Test
    void submissionDoesNotExposeStorageFailureDetails()
            throws Exception {

        when(
                requestService.submitPublicRequest(any())
        ).thenThrow(
                new IOException(
                        "Internal server file path"
                )
        );

        mvc.perform(
                        validMultipart()
                                .with(csrf().asHeader())
                )
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message").value(
                                "We could not process your request. "
                                        + "Please try again."
                        )
                )
                .andExpect(jsonPath("$.filePath").doesNotExist());
    }

    // ==========================================
// Vaccine requirement endpoint
// ==========================================

    @Test
    void newGroomingCustomerRequiresVaccineUpload()
            throws Exception {

        CustomerMatch match =
                new CustomerMatch(
                        MatchType.NEW_GROOMING,
                        null,
                        null
                );

        when(
                identificationService
                        .identifyPublicCustomer(any())
        ).thenReturn(match);

        when(
                vaccineEligibilityService
                        .requiresNewUpload(match)
        ).thenReturn(true);

        mvc.perform(
                        post("/grooming/vaccine-requirement")
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(VALID_VACCINE_CHECK)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.uploadRequired")
                                .value(true)
                )
                .andExpect(
                        jsonPath("$.customerId")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.matchType")
                                .doesNotExist()
                );

        verifyNoInteractions(requestService);
    }

    @Test
    void returningCustomerWithCurrentRecordCanSkipUpload()
            throws Exception {

        CustomerMatch match =
                new CustomerMatch(
                        MatchType.RETURNING_GROOMING_CANDIDATE,
                        null,
                        100L
                );

        when(
                identificationService
                        .identifyPublicCustomer(any())
        ).thenReturn(match);

        when(
                vaccineEligibilityService
                        .requiresNewUpload(match)
        ).thenReturn(false);

        mvc.perform(
                        post("/grooming/vaccine-requirement")
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(VALID_VACCINE_CHECK)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.uploadRequired")
                                .value(false)
                );

        verifyNoInteractions(requestService);
    }

    @Test
    void authenticatedCustomerVaccineCheckUsesSessionIdentity()
            throws Exception {

        CustomerMatch match =
                new CustomerMatch(
                        MatchType.AUTHENTICATED_DAYCARE,
                        10L,
                        null
                );

        when(
                identificationService
                        .identifyAuthenticatedCustomer(
                                eq("customer@test.local"),
                                any()
                        )
        ).thenReturn(match);

        when(
                vaccineEligibilityService
                        .requiresNewUpload(match)
        ).thenReturn(false);

        mvc.perform(
                        post("/grooming/vaccine-requirement")
                                .with(
                                        user("customer@test.local")
                                                .roles("CUSTOMER")
                                )
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(VALID_VACCINE_CHECK)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.uploadRequired")
                                .value(false)
                );

        verify(identificationService)
                .identifyAuthenticatedCustomer(
                        eq("customer@test.local"),
                        any()
                );

        verifyNoInteractions(requestService);
    }

    @Test
    void vaccineRequirementCheckRequiresCsrfToken()
            throws Exception {

        mvc.perform(
                        post("/grooming/vaccine-requirement")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(VALID_VACCINE_CHECK)
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(
                identificationService,
                vaccineEligibilityService,
                requestService
        );
    }

    @Test
    void vaccineRequirementCheckRejectsMissingInformation()
            throws Exception {

        mvc.perform(
                        post("/grooming/vaccine-requirement")
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("{}")
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(
                identificationService,
                vaccineEligibilityService,
                requestService
        );
    }

    // ==========================================
    // Valid multipart request helper
    // ==========================================

    private MockMultipartHttpServletRequestBuilder
    validMultipart() {

        MockMultipartHttpServletRequestBuilder builder =
                multipart("/grooming/requests");

        builder.param("clientName", "Test Customer");
        builder.param("clientEmail", "customer@test.local");
        builder.param("clientPhone", "(206) 555-1234");
        builder.param("dogName", "Buddy");
        builder.param("weightRange", "LBS_75_100");
        builder.param("coatType", "FLUFFY_LONG");

        builder.param(
                "addOns",
                "HAIRCUT",
                "NAIL_TRIM_AND_GRIND"
        );

        builder.param("muzzleRequired", "false");

        return builder;
    }

    @Test
    void submissionReturnsSpecificMessageForInvalidDocument()
            throws Exception {

        when(
                requestService.submitPublicRequest(any())
        ).thenThrow(
                new InvalidDocumentException(
                        "The uploaded document does not match "
                                + "its expected file format."
                )
        );

        mvc.perform(
                        validMultipart()
                                .with(csrf().asHeader())
                )
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message").value(
                                "The file you uploaded could not be accepted. "
                                        + "Please return to the vaccine record step "
                                        + "and upload a valid PDF, JPEG, PNG, "
                                        + "HEIC or HEIF file."
                        )
                );
    }
}