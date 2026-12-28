package com.dogdaycare.it;

import com.dogdaycare.model.*;
import com.dogdaycare.repository.GroomingClientRepository;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.repository.GroomingServiceItemRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.dogdaycare.service.GroomingDashboardService.RequestView;

import java.util.List;

import static org.hamcrest.Matchers.containsString;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.*;

import static org.springframework.test.web.servlet.request
        .MockMvcRequestBuilders.*;

import static org.springframework.test.web.servlet.result
        .MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GroomerEstimateIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private GroomingServiceItemRepository serviceItemRepository;

    private GroomingRequest request;

    private static final String ORIGINAL_SERVICES = """
            {
                "addOns": [
                    "HAIRCUT",
                    "NAIL_TRIM_AND_GRIND"
                ]
            }
            """;

    private static final String BASE_ONLY = """
            {
                "addOns": []
            }
            """;

    // ==========================================
    // Test request and original estimate
    // ==========================================

    @BeforeEach
    void setup() {

        GroomingClient client = new GroomingClient();

        client.setFullName("Estimate Test Customer");
        client.setEmail("groomer-estimate@example.test");
        client.setPhone("2065551234");

        client = clientRepository.save(client);

        request = new GroomingRequest();

        request.setGroomingClient(client);
        request.setClientName(client.getFullName());
        request.setClientEmail(client.getEmail());
        request.setClientPhone(client.getPhone());

        request.setDogName("Buddy");
        request.setWeightRange(
                GroomingWeightRange.LBS_75_100
        );
        request.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        request.setStatus(
                GroomingRequestStatus.PENDING
        );

        request = requestRepository.saveAndFlush(request);

        saveEstimatedItem(
                "BASE_GROOMING",
                "Base Grooming",
                95,
                95
        );

        saveEstimatedItem(
                "HAIRCUT",
                "Haircut",
                45,
                140
        );

        saveEstimatedItem(
                "NAIL_TRIM_AND_GRIND",
                "Nail Trim + Grind",
                25,
                25
        );
    }

    private void saveEstimatedItem(
            String serviceCode,
            String serviceName,
            int minimum,
            int maximum
    ) {

        GroomingServiceItem item =
                new GroomingServiceItem();

        item.setGroomingRequest(request);
        item.setPricingStage(
                GroomingPricingStage.ESTIMATED
        );
        item.setServiceCode(serviceCode);
        item.setServiceName(serviceName);
        item.setMinimumPrice(
                BigDecimal.valueOf(minimum)
        );
        item.setMaximumPrice(
                BigDecimal.valueOf(maximum)
        );

        serviceItemRepository.saveAndFlush(item);
    }

    private String estimateUrl() {

        return "/groomer/requests/"
                + request.getId()
                + "/estimate";
    }

    // ==========================================
    // TEST 1: Original selections use same pricing
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void originalSelectionsProduceOriginalEstimate()
            throws Exception {

        mvc.perform(
                        post(estimateUrl())
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(ORIGINAL_SERVICES)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.items.length()")
                                .value(3)
                )
                .andExpect(
                        jsonPath("$.total.minimum")
                                .value(165)
                )
                .andExpect(
                        jsonPath("$.total.maximum")
                                .value(260)
                );
    }

    // ==========================================
    // TEST 2: Administrator can preview base only
    // ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void administratorCanPreviewBaseGrooming()
            throws Exception {

        mvc.perform(
                        post(estimateUrl())
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(BASE_ONLY)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.items.length()")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$.items[0].serviceCode")
                                .value("BASE_GROOMING")
                )
                .andExpect(
                        jsonPath("$.total.minimum")
                                .value(95)
                )
                .andExpect(
                        jsonPath("$.total.maximum")
                                .value(95)
                );
    }

    // ==========================================
    // TEST 3: Remove services without saving changes
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void removesServiceWithoutChangingOriginalEstimate()
            throws Exception {

        String adjustedServices = """
                {
                    "addOns": ["HAIRCUT"]
                }
                """;

        mvc.perform(
                        post(estimateUrl())
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(adjustedServices)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.items.length()")
                                .value(2)
                )
                .andExpect(
                        jsonPath("$.total.minimum")
                                .value(140)
                )
                .andExpect(
                        jsonPath("$.total.maximum")
                                .value(235)
                );

        var storedItems = serviceItemRepository
                .findByGroomingRequestIdOrderByIdAsc(
                        request.getId()
                );

        assertThat(storedItems)
                .hasSize(3);

        assertThat(storedItems)
                .allMatch(item ->
                        item.getPricingStage()
                                == GroomingPricingStage.ESTIMATED
                );

        assertThat(storedItems)
                .extracting(GroomingServiceItem::getServiceCode)
                .containsExactly(
                        "BASE_GROOMING",
                        "HAIRCUT",
                        "NAIL_TRIM_AND_GRIND"
                );

        assertThat(storedItems)
                .extracting(
                        GroomingServiceItem::getMinimumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("45.00"),
                        new BigDecimal("25.00")
                );

        assertThat(storedItems)
                .extracting(
                        GroomingServiceItem::getMaximumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("140.00"),
                        new BigDecimal("25.00")
                );

        assertThat(
                serviceItemRepository
                        .existsByGroomingRequestIdAndPricingStage(
                                request.getId(),
                                GroomingPricingStage.AGREED
                        )
        ).isFalse();

        assertThat(
                requestRepository.findById(request.getId())
                        .orElseThrow()
                        .getStatus()
        ).isEqualTo(GroomingRequestStatus.PENDING);
    }

    // ==========================================
    // TEST 4: Add a different service
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void canAddDifferentServices()
            throws Exception {

        String adjustedServices = """
                {
                    "addOns": ["NAIL_TRIM"]
                }
                """;

        mvc.perform(
                        post(estimateUrl())
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(adjustedServices)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.items.length()")
                                .value(2)
                )
                .andExpect(
                        jsonPath("$.items[1].serviceCode")
                                .value("NAIL_TRIM")
                )
                .andExpect(
                        jsonPath("$.total.minimum")
                                .value(115)
                )
                .andExpect(
                        jsonPath("$.total.maximum")
                                .value(115)
                );
    }

    // ==========================================
    // TEST 5: Reject invalid service selections
    // Six separate test cases
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"addOns\":[\"HAIRCUT\",\"HAIRCUT\"]}",
            "{\"addOns\":[\"NAIL_TRIM\",\"NAIL_GRIND\"]}",
            "{\"addOns\":[\"INVALID_SERVICE\"]}",
            "{\"addOns\":[null]}",
            "{}",
            "{invalid json"
    })
    @WithMockUser(roles = "GROOMER")
    void rejectsInvalidSelections(String body)
            throws Exception {

        mvc.perform(
                        post(estimateUrl())
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message").exists()
                );
    }

    // ==========================================
    // TEST 6: Unknown request
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void rejectsUnknownRequest()
            throws Exception {

        mvc.perform(
                        post("/groomer/requests/-1/estimate")
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(BASE_ONLY)
                )
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // TEST 7: Scheduled request cannot be adjusted
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void rejectsScheduledRequest()
            throws Exception {

        request.setStatus(
                GroomingRequestStatus.SCHEDULED
        );

        request.setAppointmentDate(
                LocalDate.now().plusDays(2)
        );

        request.setAppointmentTime(
                LocalTime.of(10, 0)
        );

        requestRepository.saveAndFlush(request);

        mvc.perform(
                        post(estimateUrl())
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(BASE_ONLY)
                )
                .andExpect(status().isConflict());
    }

    // ==========================================
    // TEST 8: Other roles cannot adjust services
    // Two separate test cases
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "CUSTOMER",
            "EMPLOYEE"
    })
    void rejectsUnauthorizedRoles(String role)
            throws Exception {

        mvc.perform(
                        post(estimateUrl())
                                .with(
                                        user("other-user")
                                                .roles(role)
                                )
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(BASE_ONLY)
                )
                .andExpect(status().isForbidden());
    }

    // ==========================================
    // TEST 9: Anonymous access requires login
    // ==========================================

    @Test
    void rejectsAnonymousAccess()
            throws Exception {

        mvc.perform(
                        post(estimateUrl())
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(BASE_ONLY)
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(
                        redirectedUrlPattern("**/login")
                );
    }

    // ==========================================
    // TEST 10: CSRF protection
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void requiresCsrfToken()
            throws Exception {

        mvc.perform(
                        post(estimateUrl())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(BASE_ONLY)
                )
                .andExpect(status().isForbidden());
    }

    // ==========================================
// Dashboard includes original add-on selections
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void dashboardIncludesServiceAdjustmentInterface()
            throws Exception {

        var result = mvc.perform(
                        get("/groomer")
                )
                .andExpect(status().isOk())
                .andExpect(view().name("groomer"))
                .andExpect(
                        model().attributeExists(
                                "groomingAddOns",
                                "groomingAddOnCategories"
                        )
                )
                .andExpect(
                        content().string(
                                containsString("Adjust Services")
                        )
                )
                .andExpect(
                        content().string(
                                containsString(estimateUrl())
                        )
                )
                .andReturn();

        List<?> pendingRequests = (List<?>)
                result.getModelAndView()
                        .getModel()
                        .get("pendingRequests");

        RequestView requestView = pendingRequests.stream()
                .map(RequestView.class::cast)
                .filter(entry ->
                        entry.id().equals(request.getId())
                )
                .findFirst()
                .orElseThrow();

        assertThat(requestView.originalAddOns())
                .containsExactly(
                        "HAIRCUT",
                        "NAIL_TRIM_AND_GRIND"
                );

        assertThat(requestView.estimatedTotal())
                .isEqualTo("$165 – $260");
    }
}