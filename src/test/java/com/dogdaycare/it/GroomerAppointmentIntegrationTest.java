package com.dogdaycare.it;

import com.dogdaycare.model.*;
import com.dogdaycare.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;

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
import org.springframework.test.web.servlet.ResultActions;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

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
class GroomerAppointmentIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private GroomingServiceItemRepository serviceItemRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private Clock businessClock;

    private Long requestId;

    private LocalDate appointmentDate;

    private LocalTime appointmentTime;

    // ==========================================
    // Test setup
    // ==========================================

    @BeforeEach
    void setup() {

        appointmentDate =
                LocalDate.now(businessClock).plusDays(2);

        appointmentTime = LocalTime.of(10, 0);

        requestId = createPendingRequest("Buddy");
    }

    private Long createPendingRequest(String dogName) {

        GroomingClient client = new GroomingClient();

        client.setFullName("Appointment Test Customer");

        client.setEmail(
                "appointment-" + dogName + "@example.test"
        );

        client.setPhone("2065551234");

        client = clientRepository.save(client);

        GroomingRequest request = new GroomingRequest();

        request.setGroomingClient(client);
        request.setClientName(client.getFullName());
        request.setClientEmail(client.getEmail());
        request.setClientPhone(client.getPhone());

        request.setDogName(dogName);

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
                request,
                "BASE_GROOMING",
                "Base Grooming",
                95,
                95
        );

        saveEstimatedItem(
                request,
                "HAIRCUT",
                "Haircut",
                45,
                140
        );

        saveEstimatedItem(
                request,
                "NAIL_TRIM_AND_GRIND",
                "Nail Trim + Grind",
                25,
                25
        );

        return request.getId();
    }

    private void saveEstimatedItem(
            GroomingRequest request,
            String code,
            String name,
            int minimum,
            int maximum
    ) {

        GroomingServiceItem item =
                new GroomingServiceItem();

        item.setGroomingRequest(request);

        item.setPricingStage(
                GroomingPricingStage.ESTIMATED
        );

        item.setServiceCode(code);
        item.setServiceName(name);

        item.setMinimumPrice(
                BigDecimal.valueOf(minimum)
        );

        item.setMaximumPrice(
                BigDecimal.valueOf(maximum)
        );

        serviceItemRepository.saveAndFlush(item);
    }

    private String approvalUrl(Long id) {

        return "/groomer/requests/" + id + "/approve";
    }

    private String approvalBody(List<String> addOns)
            throws Exception {

        return objectMapper.writeValueAsString(
                Map.of(
                        "appointmentDate",
                        appointmentDate.toString(),

                        "appointmentTime",
                        appointmentTime.toString(),

                        "addOns",
                        addOns
                )
        );
    }

    private void flushAndClear() {

        entityManager.flush();

        entityManager.clear();
    }

    private void assertRequestStillPending() {

        flushAndClear();

        GroomingRequest request = requestRepository
                .findById(requestId)
                .orElseThrow();

        assertThat(request.getStatus())
                .isEqualTo(GroomingRequestStatus.PENDING);

        assertThat(request.getAppointmentDate())
                .isNull();

        assertThat(request.getAppointmentTime())
                .isNull();

        assertThat(serviceItemRepository
                .findByGroomingRequestIdOrderByIdAsc(
                        requestId
                ))
                .hasSize(3)
                .allMatch(item ->
                        item.getPricingStage()
                                == GroomingPricingStage.ESTIMATED
                );
    }

    private String overlapUrl(Long id) {

        return "/groomer/requests/" + id + "/overlaps";
    }

    private String overlapBody() throws Exception {

        return objectMapper.writeValueAsString(
                Map.of(
                        "appointmentDate",
                        appointmentDate.toString(),

                        "appointmentTime",
                        appointmentTime.toString()
                )
        );
    }

    private void scheduleFixture(
            Long id,
            LocalDate date,
            LocalTime time
    ) {

        GroomingRequest request =
                requestRepository.findById(id)
                        .orElseThrow();

        request.setStatus(
                GroomingRequestStatus.SCHEDULED
        );

        request.setAppointmentDate(date);

        request.setAppointmentTime(time);

        requestRepository.saveAndFlush(request);
    }

    private String denialUrl(Long id) {

        return "/groomer/requests/" + id + "/deny";
    }

    private String denialBody(String reason)
            throws Exception {

        return objectMapper.writeValueAsString(
                Map.of("reason", reason)
        );
    }

    private ResultActions submitDenial(String body)
            throws Exception {

        return mvc.perform(
                post(denialUrl(requestId))
                        .with(csrf().asHeader())
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(body)
        );
    }

    // ==========================================
    // TEST 1: Approval preserves original estimate
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void approvesRequestAndPreservesOriginalEstimate()
            throws Exception {

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(
                                                List.of("HAIRCUT")
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("SCHEDULED")
                )
                .andExpect(
                        jsonPath("$.appointmentDate")
                                .value(appointmentDate.toString())
                )
                .andExpect(
                        jsonPath("$.agreedTotal.minimum")
                                .value(140)
                )
                .andExpect(
                        jsonPath("$.agreedTotal.maximum")
                                .value(235)
                );

        flushAndClear();

        GroomingRequest scheduled =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(scheduled.getStatus())
                .isEqualTo(GroomingRequestStatus.SCHEDULED);

        assertThat(scheduled.getAppointmentDate())
                .isEqualTo(appointmentDate);

        assertThat(scheduled.getAppointmentTime())
                .isEqualTo(appointmentTime);

        var originalItems = serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.ESTIMATED
                );

        assertThat(originalItems)
                .extracting(
                        GroomingServiceItem::getServiceCode
                )
                .containsExactly(
                        "BASE_GROOMING",
                        "HAIRCUT",
                        "NAIL_TRIM_AND_GRIND"
                );

        assertThat(originalItems)
                .extracting(
                        GroomingServiceItem::getMinimumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("45.00"),
                        new BigDecimal("25.00")
                );

        assertThat(originalItems)
                .extracting(
                        GroomingServiceItem::getMaximumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("140.00"),
                        new BigDecimal("25.00")
                );

        var agreedItems = serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.AGREED
                );

        assertThat(agreedItems)
                .extracting(
                        GroomingServiceItem::getServiceCode
                )
                .containsExactly(
                        "BASE_GROOMING",
                        "HAIRCUT"
                );

        assertThat(agreedItems)
                .extracting(
                        GroomingServiceItem::getMinimumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("45.00")
                );

        assertThat(agreedItems)
                .extracting(
                        GroomingServiceItem::getMaximumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("140.00")
                );

        assertThat(serviceItemRepository
                .existsByGroomingRequestIdAndPricingStage(
                        requestId,
                        GroomingPricingStage.FINAL
                ))
                .isFalse();
    }

    // ==========================================
    // TEST 2: Administrator can approve base only
    // ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void administratorCanApproveBaseGrooming()
            throws Exception {

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(List.of())
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.agreedTotal.minimum")
                                .value(95)
                )
                .andExpect(
                        jsonPath("$.agreedTotal.maximum")
                                .value(95)
                );

        flushAndClear();

        assertThat(serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.AGREED
                ))
                .extracting(GroomingServiceItem::getServiceCode)
                .containsExactly("BASE_GROOMING");
    }

    // ==========================================
    // TEST 3: Duplicate approvals are rejected
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotApproveSameRequestTwice()
            throws Exception {

        String body = approvalBody(
                List.of("HAIRCUT")
        );

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isOk());

        flushAndClear();

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isConflict());

        assertThat(serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.AGREED
                ))
                .hasSize(2);
    }

    // ==========================================
    // TEST 4: Past appointments are rejected
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void rejectsPastAppointments()
            throws Exception {

        appointmentDate =
                LocalDate.now(businessClock).minusDays(1);

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(List.of())
                                )
                )
                .andExpect(status().isBadRequest());

        assertRequestStillPending();
    }

    // ==========================================
    // TEST 5: Invalid services
    // Four separate test cases
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "[\"HAIRCUT\",\"HAIRCUT\"]",
            "[\"NAIL_TRIM\",\"NAIL_GRIND\"]",
            "[\"INVALID_SERVICE\"]",
            "[null]"
    })
    @WithMockUser(roles = "GROOMER")
    void rejectsInvalidServices(String addOns)
            throws Exception {

        String body = """
                {
                    "appointmentDate": "%s",
                    "appointmentTime": "%s",
                    "addOns": %s
                }
                """.formatted(
                appointmentDate,
                appointmentTime,
                addOns
        );

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isBadRequest());

        assertRequestStillPending();
    }

    // ==========================================
    // TEST 6: Invalid appointment information
    // Four separate test cases
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"appointmentDate\":\"2099-01-05\",\"addOns\":[]}",
            "{\"appointmentDate\":\"2099-01-05\",\"appointmentTime\":\"10:00\"}",
            "{invalid json"
    })
    @WithMockUser(roles = "GROOMER")
    void rejectsInvalidAppointmentInformation(String body)
            throws Exception {

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isBadRequest());

        assertRequestStillPending();
    }

    // ==========================================
    // TEST 7: Overlapping appointments are allowed
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void allowsMultipleDogsAtSameDateAndTime()
            throws Exception {

        Long secondRequestId =
                createPendingRequest("Max");

        String body = approvalBody(List.of());

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isOk());

        mvc.perform(
                        post(approvalUrl(secondRequestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isOk());

        flushAndClear();

        var appointments = requestRepository
                .findByStatusAndAppointmentDateOrderByAppointmentTimeAsc(
                        GroomingRequestStatus.SCHEDULED,
                        appointmentDate
                );

        assertThat(appointments)
                .filteredOn(appointment ->
                        appointmentTime.equals(
                                appointment.getAppointmentTime()
                        )
                )
                .extracting(GroomingRequest::getId)
                .contains(requestId, secondRequestId);
    }

    // ==========================================
    // TEST 8: Unknown request
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void rejectsUnknownRequest()
            throws Exception {

        mvc.perform(
                        post(approvalUrl(-1L))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(List.of())
                                )
                )
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // TEST 9: Unauthorized roles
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
                        post(approvalUrl(requestId))
                                .with(
                                        user("other-user")
                                                .roles(role)
                                )
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(List.of())
                                )
                )
                .andExpect(status().isForbidden());

        assertRequestStillPending();
    }

    // ==========================================
    // TEST 10: Anonymous access
    // ==========================================

    @Test
    void rejectsAnonymousAccess()
            throws Exception {

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(List.of())
                                )
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(
                        redirectedUrlPattern("**/login")
                );

        assertRequestStillPending();
    }

    // ==========================================
    // TEST 11: CSRF protection
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void requiresCsrfToken()
            throws Exception {

        mvc.perform(
                        post(approvalUrl(requestId))
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(List.of())
                                )
                )
                .andExpect(status().isForbidden());

        assertRequestStillPending();
    }

    // ==========================================
// Overlap test 1: No existing appointments
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void returnsEmptyListWhenNoAppointmentsOverlap()
            throws Exception {

        mvc.perform(
                        post(overlapUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(overlapBody())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.dogNames.length()")
                                .value(0)
                );
    }

// ==========================================
// Overlap test 2: Return matching dog names
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void returnsOnlyDogsScheduledAtExactDateAndTime()
            throws Exception {

        Long maxId = createPendingRequest("Max");

        Long rockyId = createPendingRequest("Rocky");

        Long lunaId = createPendingRequest("Luna");

        Long charlieId = createPendingRequest("Charlie");

        createPendingRequest("Pending Dog");

        scheduleFixture(
                maxId,
                appointmentDate,
                appointmentTime
        );

        scheduleFixture(
                rockyId,
                appointmentDate,
                appointmentTime
        );

        scheduleFixture(
                lunaId,
                appointmentDate,
                appointmentTime.plusHours(1)
        );

        scheduleFixture(
                charlieId,
                appointmentDate.plusDays(1),
                appointmentTime
        );

        flushAndClear();

        mvc.perform(
                        post(overlapUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(overlapBody())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.dogNames.length()")
                                .value(2)
                )
                .andExpect(
                        jsonPath("$.dogNames[0]")
                                .value("Max")
                )
                .andExpect(
                        jsonPath("$.dogNames[1]")
                                .value("Rocky")
                );
    }

// ==========================================
// Overlap test 3: Exclude current appointment
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void excludesAppointmentBeingRescheduled()
            throws Exception {

        Long maxId = createPendingRequest("Max");

        scheduleFixture(
                requestId,
                appointmentDate,
                appointmentTime
        );

        scheduleFixture(
                maxId,
                appointmentDate,
                appointmentTime
        );

        flushAndClear();

        mvc.perform(
                        post(overlapUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(overlapBody())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.dogNames.length()")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$.dogNames[0]")
                                .value("Max")
                );
    }

// ==========================================
// Overlap test 4: Invalid appointment date
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void overlapCheckRejectsPastAppointments()
            throws Exception {

        appointmentDate =
                LocalDate.now(businessClock).minusDays(1);

        mvc.perform(
                        post(overlapUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(overlapBody())
                )
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message").exists()
                );
    }

// ==========================================
// Overlap test 5: Customer access denied
// ==========================================

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotCheckGroomerAppointments()
            throws Exception {

        mvc.perform(
                        post(overlapUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(overlapBody())
                )
                .andExpect(status().isForbidden());
    }

// ==========================================
// Overlap test 6: CSRF protection
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void overlapCheckRequiresCsrfToken()
            throws Exception {

        mvc.perform(
                        post(overlapUrl(requestId))
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(overlapBody())
                )
                .andExpect(status().isForbidden());
    }

    // ==========================================
// Denial test 1: Groomer and admin access
// Two separate test cases
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "GROOMER",
            "ADMIN"
    })
    void deniesRequestAndPreservesOriginalEstimate(
            String role
    ) throws Exception {

        String reason =
                "Unable to accommodate the requested services.";

        mvc.perform(
                        post(denialUrl(requestId))
                                .with(
                                        user("authorized-user")
                                                .roles(role)
                                )
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        denialBody(
                                                "  " + reason + "  "
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("DENIED")
                )
                .andExpect(
                        jsonPath("$.denialReason")
                                .value(reason)
                );

        flushAndClear();

        GroomingRequest denied = requestRepository
                .findById(requestId)
                .orElseThrow();

        assertThat(denied.getStatus())
                .isEqualTo(GroomingRequestStatus.DENIED);

        assertThat(denied.getDenialReason())
                .isEqualTo(reason);

        assertThat(denied.getAppointmentDate())
                .isNull();

        assertThat(denied.getAppointmentTime())
                .isNull();

        var items = serviceItemRepository
                .findByGroomingRequestIdOrderByIdAsc(
                        requestId
                );

        assertThat(items)
                .hasSize(3)
                .allMatch(item ->
                        item.getPricingStage()
                                == GroomingPricingStage.ESTIMATED
                );

        assertThat(items)
                .extracting(
                        GroomingServiceItem::getServiceCode
                )
                .containsExactly(
                        "BASE_GROOMING",
                        "HAIRCUT",
                        "NAIL_TRIM_AND_GRIND"
                );

        assertThat(items)
                .extracting(
                        GroomingServiceItem::getMinimumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("45.00"),
                        new BigDecimal("25.00")
                );

        assertThat(items)
                .extracting(
                        GroomingServiceItem::getMaximumPrice
                )
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("95.00"),
                        new BigDecimal("140.00"),
                        new BigDecimal("25.00")
                );
    }

// ==========================================
// Denial test 2: Missing or invalid reasons
// Four separate test cases
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"reason\":null}",
            "{\"reason\":\"   \"}",
            "{invalid json"
    })
    @WithMockUser(roles = "GROOMER")
    void rejectsInvalidDenialReasons(String body)
            throws Exception {

        submitDenial(body)
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message").exists()
                );

        assertRequestStillPending();
    }

// ==========================================
// Denial test 3: Reason length restriction
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void rejectsExcessivelyLongDenialReason()
            throws Exception {

        submitDenial(
                denialBody("x".repeat(501))
        )
                .andExpect(status().isBadRequest());

        assertRequestStillPending();
    }

// ==========================================
// Denial test 4: Scheduled appointment
// cannot be denied
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotDenyScheduledAppointment()
            throws Exception {

        mvc.perform(
                        post(approvalUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        approvalBody(
                                                List.of("HAIRCUT")
                                        )
                                )
                )
                .andExpect(status().isOk());

        flushAndClear();

        submitDenial(
                denialBody("Test denial reason.")
        )
                .andExpect(status().isConflict());

        GroomingRequest scheduled = requestRepository
                .findById(requestId)
                .orElseThrow();

        assertThat(scheduled.getStatus())
                .isEqualTo(GroomingRequestStatus.SCHEDULED);

        assertThat(scheduled.getDenialReason())
                .isNull();

        assertThat(scheduled.getAppointmentDate())
                .isEqualTo(appointmentDate);

        assertThat(scheduled.getAppointmentTime())
                .isEqualTo(appointmentTime);

        assertThat(serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.AGREED
                ))
                .hasSize(2);
    }

// ==========================================
// Denial test 5: Duplicate denial
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotDenySameRequestTwice()
            throws Exception {

        submitDenial(
                denialBody("Original denial reason.")
        )
                .andExpect(status().isOk());

        flushAndClear();

        submitDenial(
                denialBody("Replacement denial reason.")
        )
                .andExpect(status().isConflict());

        GroomingRequest denied = requestRepository
                .findById(requestId)
                .orElseThrow();

        assertThat(denied.getStatus())
                .isEqualTo(GroomingRequestStatus.DENIED);

        assertThat(denied.getDenialReason())
                .isEqualTo("Original denial reason.");
    }

// ==========================================
// Denial test 6: Unknown request
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotDenyUnknownRequest()
            throws Exception {

        mvc.perform(
                        post(denialUrl(-1L))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        denialBody("Test reason.")
                                )
                )
                .andExpect(status().isNotFound());
    }

// ==========================================
// Denial test 7: Unauthorized roles
// Two separate test cases
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "CUSTOMER",
            "EMPLOYEE"
    })
    void unauthorizedRolesCannotDenyRequest(
            String role
    ) throws Exception {

        mvc.perform(
                        post(denialUrl(requestId))
                                .with(
                                        user("unauthorized-user")
                                                .roles(role)
                                )
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        denialBody("Test reason.")
                                )
                )
                .andExpect(status().isForbidden());

        assertRequestStillPending();
    }

// ==========================================
// Denial test 8: Anonymous access
// ==========================================

    @Test
    void anonymousCannotDenyRequest()
            throws Exception {

        submitDenial(
                denialBody("Test reason.")
        )
                .andExpect(status().is3xxRedirection())
                .andExpect(
                        redirectedUrlPattern("**/login")
                );

        assertRequestStillPending();
    }

// ==========================================
// Denial test 9: CSRF protection
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void denialRequiresCsrfToken()
            throws Exception {

        mvc.perform(
                        post(denialUrl(requestId))
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        denialBody("Test reason.")
                                )
                )
                .andExpect(status().isForbidden());

        assertRequestStillPending();
    }

    // ==========================================
// Dashboard removes denied requests
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void dashboardRemovesDeniedRequest()
            throws Exception {

        // The pending request initially has a denial interface.

        mvc.perform(
                        get("/groomer")
                )
                .andExpect(status().isOk())
                .andExpect(
                        content().string(
                                containsString(
                                        denialUrl(requestId)
                                )
                        )
                );

        // Deny the request.

        submitDenial(
                denialBody("Unable to accommodate this request.")
        )
                .andExpect(status().isOk());

        flushAndClear();

        // The denied request must not appear in
        // the pending requests dashboard.

        mvc.perform(
                        get("/groomer")
                )
                .andExpect(status().isOk())
                .andExpect(
                        content().string(
                                not(
                                        containsString(
                                                denialUrl(requestId)
                                        )
                                )
                        )
                );
    }
}