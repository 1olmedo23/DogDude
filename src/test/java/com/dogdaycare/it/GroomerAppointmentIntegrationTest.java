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

    private String rescheduleUrl(Long id) {

        return "/groomer/requests/" + id + "/reschedule";
    }

    private String rescheduleBody(
            LocalDate date,
            LocalTime time
    ) throws Exception {

        return objectMapper.writeValueAsString(
                Map.of(
                        "appointmentDate",
                        date.toString(),

                        "appointmentTime",
                        time.toString()
                )
        );
    }

    private void approveForRescheduling()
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
    }

    private ResultActions submitReschedule(String body)
            throws Exception {

        return mvc.perform(
                post(rescheduleUrl(requestId))
                        .with(csrf().asHeader())
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(body)
        );
    }

    private void assertScheduledSlot(
            Long id,
            LocalDate date,
            LocalTime time
    ) {

        flushAndClear();

        GroomingRequest request =
                requestRepository.findById(id)
                        .orElseThrow();

        assertThat(request.getStatus())
                .isEqualTo(GroomingRequestStatus.SCHEDULED);

        assertThat(request.getAppointmentDate())
                .isEqualTo(date);

        assertThat(request.getAppointmentTime())
                .isEqualTo(time);
    }

    private List<PricingSnapshot> pricingSnapshot(Long id) {

        return serviceItemRepository
                .findByGroomingRequestIdOrderByIdAsc(id)
                .stream()
                .map(item -> new PricingSnapshot(
                        item.getId(),
                        item.getPricingStage(),
                        item.getServiceCode(),
                        item.getServiceName(),
                        item.getMinimumPrice(),
                        item.getMaximumPrice()
                ))
                .toList();
    }

    private record PricingSnapshot(
            Long id,
            GroomingPricingStage stage,
            String serviceCode,
            String serviceName,
            BigDecimal minimum,
            BigDecimal maximum
    ) {
    }

    private String cancellationUrl(Long id) {

        return "/groomer/requests/" + id + "/cancel";
    }

    private String cancellationBody(String reason)
            throws Exception {

        return objectMapper.writeValueAsString(
                Map.of("reason", reason)
        );
    }

    private ResultActions submitCancellation(String body)
            throws Exception {

        return mvc.perform(
                post(cancellationUrl(requestId))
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

    // ==========================================
// Rescheduling test 1: Preserve pricing
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void reschedulesAppointmentWithoutChangingPricing()
            throws Exception {

        approveForRescheduling();

        List<PricingSnapshot> originalPricing =
                pricingSnapshot(requestId);

        assertThat(originalPricing).hasSize(5);

        GroomingRequest originalRequest =
                requestRepository.findById(requestId)
                        .orElseThrow();

        Long originalClientId =
                originalRequest.getGroomingClient().getId();

        String originalDogName =
                originalRequest.getDogName();

        LocalDate newDate =
                appointmentDate.plusDays(1);

        LocalTime newTime =
                LocalTime.of(11, 30);

        submitReschedule(
                rescheduleBody(newDate, newTime)
        )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.requestId")
                                .value(requestId.intValue())
                )
                .andExpect(
                        jsonPath("$.status")
                                .value("SCHEDULED")
                )
                .andExpect(
                        jsonPath("$.appointmentDate")
                                .value(newDate.toString())
                );

        assertScheduledSlot(
                requestId,
                newDate,
                newTime
        );

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);

        GroomingRequest updated =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(updated.getGroomingClient().getId())
                .isEqualTo(originalClientId);

        assertThat(updated.getDogName())
                .isEqualTo(originalDogName);

        assertThat(serviceItemRepository
                .existsByGroomingRequestIdAndPricingStage(
                        requestId,
                        GroomingPricingStage.FINAL
                ))
                .isFalse();

        // Confirm the updated appointment is rendered.

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(
                        content().string(
                                containsString("11:30 AM")
                        )
                )
                .andExpect(
                        content().string(
                                containsString(
                                        rescheduleUrl(requestId)
                                )
                        )
                );
    }

    // ==========================================
// Rescheduling test 2: Overlapping appointments
// ==========================================

    @Test
    @WithMockUser(roles = "ADMIN")
    void administratorCanRescheduleToOccupiedTime()
            throws Exception {

        approveForRescheduling();

        Long secondRequestId =
                createPendingRequest("Max");

        LocalDate newDate =
                appointmentDate.plusDays(1);

        LocalTime newTime =
                LocalTime.of(13, 0);

        scheduleFixture(
                secondRequestId,
                newDate,
                newTime
        );

        flushAndClear();

        // Confirm the existing overlap endpoint
        // identifies the other dog.

        mvc.perform(
                        post(overlapUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        rescheduleBody(
                                                newDate,
                                                newTime
                                        )
                                )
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

        // The overlap must not block rescheduling.

        submitReschedule(
                rescheduleBody(newDate, newTime)
        )
                .andExpect(status().isOk());

        assertScheduledSlot(
                requestId,
                newDate,
                newTime
        );

        assertScheduledSlot(
                secondRequestId,
                newDate,
                newTime
        );
    }

    // ==========================================
// Rescheduling tests 3-4: Invalid lifecycle status
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "PENDING",
            "DENIED"
    })
    @WithMockUser(roles = "GROOMER")
    void cannotRescheduleNonScheduledRequests(
            String requestStatus
    ) throws Exception {

        if ("DENIED".equals(requestStatus)) {

            submitDenial(
                    denialBody("Test denial reason.")
            )
                    .andExpect(status().isOk());
        }

        flushAndClear();

        var originalPricing =
                pricingSnapshot(requestId);

        submitReschedule(
                rescheduleBody(
                        appointmentDate.plusDays(1),
                        LocalTime.of(11, 0)
                )
        )
                .andExpect(status().isConflict());

        flushAndClear();

        GroomingRequest request =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(request.getStatus())
                .isEqualTo(
                        GroomingRequestStatus.valueOf(
                                requestStatus
                        )
                );

        assertThat(request.getAppointmentDate())
                .isNull();

        assertThat(request.getAppointmentTime())
                .isNull();

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);
    }

    // ==========================================
// Rescheduling tests 5-7: Invalid slot information
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"appointmentTime\":\"10:00\"}",
            "{\"appointmentDate\":\"invalid-date\","
                    + "\"appointmentTime\":\"10:00\"}"
    })
    @WithMockUser(roles = "GROOMER")
    void rejectsInvalidReschedulingInformation(
            String body
    ) throws Exception {

        approveForRescheduling();

        var originalPricing =
                pricingSnapshot(requestId);

        submitReschedule(body)
                .andExpect(status().isBadRequest());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);
    }

    // ==========================================
// Rescheduling test 8: Past dates
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotRescheduleAppointmentToPastDate()
            throws Exception {

        approveForRescheduling();

        submitReschedule(
                rescheduleBody(
                        LocalDate.now(businessClock)
                                .minusDays(1),
                        LocalTime.of(10, 0)
                )
        )
                .andExpect(status().isBadRequest());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Rescheduling test 9: Unknown request
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotRescheduleUnknownRequest()
            throws Exception {

        mvc.perform(
                        post(rescheduleUrl(-1L))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        rescheduleBody(
                                                appointmentDate,
                                                appointmentTime
                                        )
                                )
                )
                .andExpect(status().isNotFound());
    }

    // ==========================================
// Rescheduling tests 10-11: Unauthorized roles
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "CUSTOMER",
            "EMPLOYEE"
    })
    void unauthorizedRolesCannotReschedule(
            String role
    ) throws Exception {

        scheduleFixture(
                requestId,
                appointmentDate,
                appointmentTime
        );

        mvc.perform(
                        post(rescheduleUrl(requestId))
                                .with(
                                        user("other-user")
                                                .roles(role)
                                )
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        rescheduleBody(
                                                appointmentDate.plusDays(1),
                                                LocalTime.of(11, 0)
                                        )
                                )
                )
                .andExpect(status().isForbidden());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Rescheduling test 12: CSRF protection
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void reschedulingRequiresCsrfToken()
            throws Exception {

        approveForRescheduling();

        mvc.perform(
                        post(rescheduleUrl(requestId))
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        rescheduleBody(
                                                appointmentDate.plusDays(1),
                                                LocalTime.of(11, 0)
                                        )
                                )
                )
                .andExpect(status().isForbidden());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Rescheduling test 13: Anonymous access
// ==========================================

    @Test
    void anonymousCannotRescheduleAppointment()
            throws Exception {

        scheduleFixture(
                requestId,
                appointmentDate,
                appointmentTime
        );

        mvc.perform(
                        post(rescheduleUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        rescheduleBody(
                                                appointmentDate.plusDays(1),
                                                LocalTime.of(11, 0)
                                        )
                                )
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(
                        redirectedUrlPattern("**/login")
                );

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Cancellation test 1: Preserve appointment history
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cancelsAppointmentAndPreservesHistory()
            throws Exception {

        approveForRescheduling();

        var originalPricing =
                pricingSnapshot(requestId);

        assertThat(originalPricing).hasSize(5);

        GroomingRequest originalRequest =
                requestRepository.findById(requestId)
                        .orElseThrow();

        Long originalClientId =
                originalRequest.getGroomingClient().getId();

        String originalDogName =
                originalRequest.getDogName();

        // Create another appointment sharing the same time.

        Long secondRequestId =
                createPendingRequest("Max");

        scheduleFixture(
                secondRequestId,
                appointmentDate,
                appointmentTime
        );

        flushAndClear();

        submitCancellation(
                cancellationBody(
                        "  Customer requested cancellation.  "
                )
        )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("CANCELED")
                )
                .andExpect(
                        jsonPath("$.cancellationReason")
                                .value(
                                        "Customer requested cancellation."
                                )
                )
                .andExpect(
                        jsonPath("$.canceledAt").exists()
                );

        flushAndClear();

        GroomingRequest canceled =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(canceled.getStatus())
                .isEqualTo(GroomingRequestStatus.CANCELED);

        assertThat(canceled.getCancellationReason())
                .isEqualTo(
                        "Customer requested cancellation."
                );

        assertThat(canceled.getCanceledAt())
                .isNotNull();

        assertThat(canceled.getAppointmentDate())
                .isEqualTo(appointmentDate);

        assertThat(canceled.getAppointmentTime())
                .isEqualTo(appointmentTime);

        assertThat(canceled.getGroomingClient().getId())
                .isEqualTo(originalClientId);

        assertThat(canceled.getDogName())
                .isEqualTo(originalDogName);

        assertThat(canceled.getDenialReason())
                .isNull();

        assertThat(canceled.getCompletedAt())
                .isNull();

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);

        // The other appointment is unaffected.

        assertScheduledSlot(
                secondRequestId,
                appointmentDate,
                appointmentTime
        );

        // Only the remaining appointment is scheduled.

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(
                        model().attribute(
                                "upcomingAppointmentCount",
                                1L
                        )
                )
                .andExpect(
                        content().string(
                                not(
                                        containsString(
                                                "groomingAppointmentModal-"
                                                        + requestId + "\""
                                        )
                                )
                        )
                );

        // The canceled dog must no longer be
        // included in overlap notifications.

        mvc.perform(
                        post(overlapUrl(secondRequestId))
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
// Cancellation tests 3-5: Invalid reasons
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"reason\":null}",
            "{\"reason\":\"   \"}"
    })
    @WithMockUser(roles = "GROOMER")
    void rejectsInvalidCancellationReasons(
            String body
    ) throws Exception {

        approveForRescheduling();

        submitCancellation(body)
                .andExpect(status().isBadRequest());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );

        GroomingRequest request =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(request.getCancellationReason())
                .isNull();

        assertThat(request.getCanceledAt())
                .isNull();
    }

    // ==========================================
// Cancellation test 6: Reason length
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void rejectsExcessivelyLongCancellationReason()
            throws Exception {

        approveForRescheduling();

        submitCancellation(
                cancellationBody("a".repeat(501))
        )
                .andExpect(status().isBadRequest());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Cancellation tests 7-9: Lifecycle validation
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "PENDING",
            "DENIED",
            "COMPLETED"
    })
    @WithMockUser(roles = "GROOMER")
    void cannotCancelNonScheduledRequests(
            String requestStatus
    ) throws Exception {

        if ("DENIED".equals(requestStatus)) {

            submitDenial(
                    denialBody("Test denial reason.")
            )
                    .andExpect(status().isOk());
        }

        if ("COMPLETED".equals(requestStatus)) {

            approveForRescheduling();

            GroomingRequest completed =
                    requestRepository.findById(requestId)
                            .orElseThrow();

            completed.setStatus(
                    GroomingRequestStatus.COMPLETED
            );

            completed.setCompletedAt(
                    businessClock.instant()
            );

            requestRepository.saveAndFlush(completed);
        }

        flushAndClear();

        var originalPricing =
                pricingSnapshot(requestId);

        submitCancellation(
                cancellationBody("Test cancellation reason.")
        )
                .andExpect(status().isConflict());

        flushAndClear();

        GroomingRequest request =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(request.getStatus())
                .isEqualTo(
                        GroomingRequestStatus.valueOf(
                                requestStatus
                        )
                );

        assertThat(request.getCancellationReason())
                .isNull();

        assertThat(request.getCanceledAt())
                .isNull();

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);
    }

    // ==========================================
// Cancellation test 10: Canceled lifecycle
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotCancelOrRescheduleCanceledAppointment()
            throws Exception {

        approveForRescheduling();

        submitCancellation(
                cancellationBody("Original cancellation reason.")
        )
                .andExpect(status().isOk());

        flushAndClear();

        GroomingRequest original =
                requestRepository.findById(requestId)
                        .orElseThrow();

        var originalCanceledAt =
                original.getCanceledAt();

        var originalPricing =
                pricingSnapshot(requestId);

        // Reject repeated cancellation.

        submitCancellation(
                cancellationBody("Replacement cancellation reason.")
        )
                .andExpect(status().isConflict());

        // Reject rescheduling a canceled appointment.

        submitReschedule(
                rescheduleBody(
                        appointmentDate.plusDays(1),
                        LocalTime.of(11, 0)
                )
        )
                .andExpect(status().isConflict());

        flushAndClear();

        GroomingRequest canceled =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(canceled.getStatus())
                .isEqualTo(GroomingRequestStatus.CANCELED);

        assertThat(canceled.getCancellationReason())
                .isEqualTo("Original cancellation reason.");

        assertThat(canceled.getCanceledAt())
                .isEqualTo(originalCanceledAt);

        assertThat(canceled.getAppointmentDate())
                .isEqualTo(appointmentDate);

        assertThat(canceled.getAppointmentTime())
                .isEqualTo(appointmentTime);

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);
    }

    // ==========================================
// Cancellation test 11: Unknown request
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotCancelUnknownAppointment()
            throws Exception {

        mvc.perform(
                        post(cancellationUrl(-1L))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        cancellationBody(
                                                "Test cancellation reason."
                                        )
                                )
                )
                .andExpect(status().isNotFound());
    }

    // ==========================================
// Cancellation tests 12-13: Unauthorized roles
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "CUSTOMER",
            "EMPLOYEE"
    })
    void unauthorizedRolesCannotCancelAppointment(
            String role
    ) throws Exception {

        scheduleFixture(
                requestId,
                appointmentDate,
                appointmentTime
        );

        mvc.perform(
                        post(cancellationUrl(requestId))
                                .with(
                                        user("other-user")
                                                .roles(role)
                                )
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        cancellationBody(
                                                "Unauthorized cancellation."
                                        )
                                )
                )
                .andExpect(status().isForbidden());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Cancellation test 14: CSRF protection
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cancellationRequiresCsrfToken()
            throws Exception {

        approveForRescheduling();

        mvc.perform(
                        post(cancellationUrl(requestId))
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        cancellationBody(
                                                "Test cancellation reason."
                                        )
                                )
                )
                .andExpect(status().isForbidden());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Cancellation test 15: Anonymous access
// ==========================================

    @Test
    void anonymousCannotCancelAppointment()
            throws Exception {

        scheduleFixture(
                requestId,
                appointmentDate,
                appointmentTime
        );

        mvc.perform(
                        post(cancellationUrl(requestId))
                                .with(csrf().asHeader())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        cancellationBody(
                                                "Anonymous cancellation."
                                        )
                                )
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(
                        redirectedUrlPattern("**/login")
                );

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );
    }

    // ==========================================
// Complete appointment and preserve pricing
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void completesAppointmentAndPreservesPricing()
            throws Exception {

        approveForRescheduling();

        var originalPricing = pricingSnapshot(requestId);

        submitCompletion("""
            {
                "addOns": [
                    "HAIRCUT",
                    "NAIL_TRIM_AND_GRIND"
                ],
                "finalPrices": {
                    "HAIRCUT": 85
                },
                "completionNote": "Grooming completed successfully."
            }
            """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.finalTotal").value(205))
                .andExpect(jsonPath("$.completedAt").exists());

        flushAndClear();

        GroomingRequest request =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(request.getStatus())
                .isEqualTo(GroomingRequestStatus.COMPLETED);

        assertThat(request.getCompletedAt())
                .isNotNull();

        assertThat(request.getCompletionNote())
                .isEqualTo("Grooming completed successfully.");

        assertThat(request.getAppointmentDate())
                .isEqualTo(appointmentDate);

        assertThat(request.getAppointmentTime())
                .isEqualTo(appointmentTime);

        var finalItems = serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.FINAL
                );

        assertThat(finalItems).hasSize(3);

        assertThat(finalItems)
                .allSatisfy(item ->
                        assertThat(item.getMinimumPrice())
                                .isEqualByComparingTo(
                                        item.getMaximumPrice()
                                )
                );

        BigDecimal finalTotal = finalItems.stream()
                .map(GroomingServiceItem::getMinimumPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        assertThat(finalTotal)
                .isEqualByComparingTo("205.00");

        assertThat(pricingSnapshot(requestId).stream()
                .filter(item ->
                        item.stage() != GroomingPricingStage.FINAL
                )
                .toList())
                .isEqualTo(originalPricing);
    }

    // ==========================================
// Remove add-ons and prevent repeated completion
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void completesBaseGroomingAndLocksAppointment()
            throws Exception {

        approveForRescheduling();

        String body = """
            {
                "addOns": [],
                "finalPrices": {}
            }
            """;

        submitCompletion(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalTotal").value(95));

        flushAndClear();

        var completedPricing = pricingSnapshot(requestId);

        var finalItems = serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.FINAL
                );

        assertThat(finalItems).hasSize(1);

        assertThat(finalItems.get(0).getServiceCode())
                .isEqualTo("BASE_GROOMING");

        submitCompletion(body)
                .andExpect(status().isConflict());

        flushAndClear();

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(completedPricing);
    }

    private ResultActions submitCompletion(String body)
            throws Exception {

        return mvc.perform(
                post("/groomer/requests/"
                        + requestId
                        + "/complete")
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
        );
    }

    // ==========================================
// Reject invalid final pricing
// ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {
                "addOns": ["HAIRCUT"],
                "finalPrices": {"HAIRCUT": 44.99}
            }
            """,
            """
            {
                "addOns": ["HAIRCUT"],
                "finalPrices": {"HAIRCUT": 140.01}
            }
            """,
            """
            {
                "addOns": ["HAIRCUT"],
                "finalPrices": {"HAIRCUT": 85.50}
            }
            """,
            """
            {
                "addOns": ["HAIRCUT"],
                "finalPrices": {}
            }
            """,
            """
            {
                "addOns": [],
                "finalPrices": {"BASE_GROOMING": 50}
            }
            """
    })
    @WithMockUser(roles = "GROOMER")
    void rejectsInvalidFinalPricing(String body)
            throws Exception {

        approveForRescheduling();

        var originalPricing = pricingSnapshot(requestId);

        submitCompletion(body)
                .andExpect(status().isBadRequest());

        assertScheduledSlot(
                requestId,
                appointmentDate,
                appointmentTime
        );

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);
    }

    // ==========================================
// Preserve stored agreed pricing at completion
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void completionUsesStoredAgreedPricing()
            throws Exception {

        approveForRescheduling();

        var agreedHaircut = serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        requestId,
                        GroomingPricingStage.AGREED
                )
                .stream()
                .filter(item ->
                        "HAIRCUT".equals(item.getServiceCode())
                )
                .findFirst()
                .orElseThrow();

        agreedHaircut.setMinimumPrice(
                new BigDecimal("60.00")
        );

        agreedHaircut.setMaximumPrice(
                new BigDecimal("80.00")
        );

        serviceItemRepository.save(agreedHaircut);

        flushAndClear();

        mvc.perform(
                        post("/groomer/requests/"
                                + requestId
                                + "/completion-options")
                                .with(csrf().asHeader())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].serviceCode")
                        .value("BASE_GROOMING"))
                .andExpect(jsonPath("$.items[0].agreed")
                        .value(true))
                .andExpect(jsonPath("$.items[1].serviceCode")
                        .value("HAIRCUT"))
                .andExpect(jsonPath("$.items[1].price.minimum")
                        .value(60))
                .andExpect(jsonPath("$.items[1].price.maximum")
                        .value(80));

        submitCompletion("""
            {
                "addOns": ["HAIRCUT"],
                "finalPrices": {"HAIRCUT": 100}
            }
            """)
                .andExpect(status().isBadRequest());

        submitCompletion("""
            {
                "addOns": ["HAIRCUT"],
                "finalPrices": {"HAIRCUT": 75}
            }
            """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalTotal").value(170));
    }

    // ==========================================
// Completion requires a scheduled appointment
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void cannotCompletePendingRequest()
            throws Exception {

        flushAndClear();

        var originalPricing = pricingSnapshot(requestId);

        submitCompletion("""
            {
                "addOns": [],
                "finalPrices": {}
            }
            """)
                .andExpect(status().isConflict());

        flushAndClear();

        GroomingRequest request =
                requestRepository.findById(requestId)
                        .orElseThrow();

        assertThat(request.getStatus())
                .isEqualTo(GroomingRequestStatus.PENDING);

        assertThat(request.getCompletedAt())
                .isNull();

        assertThat(pricingSnapshot(requestId))
                .isEqualTo(originalPricing);
    }
}