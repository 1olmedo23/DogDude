package com.dogdaycare.it;

import com.dogdaycare.model.*;
import com.dogdaycare.repository.GroomingClientRepository;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.repository.GroomingServiceItemRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.dogdaycare.service.GroomingDashboardService.AppointmentDayView;
import com.dogdaycare.service.GroomingDashboardService.RequestView;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import static org.springframework.test.web.servlet.request
        .MockMvcRequestBuilders.get;

import static org.springframework.test.web.servlet.result
        .MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GroomingDashboardIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private GroomingServiceItemRepository serviceItemRepository;

    @Autowired
    private Clock businessClock;

    private GroomingClient client;

    @BeforeEach
    void setup() {

        client = new GroomingClient();

        client.setFullName("Dashboard Test Customer");
        client.setEmail("dashboard-test@example.test");
        client.setPhone("2065550123");

        client = clientRepository.save(client);

        GroomingRequest pending = createRequest(
                client,
                "Dashboard Test Buddy"
        );

        pending.setMuzzleRequired(true);
        pending.setCustomerNote("Please call before scheduling.");

        pending = requestRepository.save(pending);

        saveEstimatedService(
                pending,
                "BASE_GROOMING",
                "Base Grooming",
                "95.00",
                "95.00"
        );

        saveEstimatedService(
                pending,
                "HAIRCUT",
                "Haircut",
                "45.00",
                "140.00"
        );

        GroomingRequest denied = createRequest(
                client,
                "Dashboard Test Denied Dog"
        );

        denied.setStatus(GroomingRequestStatus.DENIED);
        denied.setDenialReason("Test denial reason.");

        requestRepository.save(denied);
    }

    // ==========================================
    // Dashboard helper methods
    // ==========================================

    private GroomingRequest createRequest(
            GroomingClient client,
            String dogName
    ) {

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

        return request;
    }

    private void saveEstimatedService(
            GroomingRequest request,
            String serviceCode,
            String serviceName,
            String minimum,
            String maximum
    ) {

        GroomingServiceItem item = new GroomingServiceItem();

        item.setGroomingRequest(request);
        item.setPricingStage(GroomingPricingStage.ESTIMATED);
        item.setServiceCode(serviceCode);
        item.setServiceName(serviceName);
        item.setMinimumPrice(new BigDecimal(minimum));
        item.setMaximumPrice(new BigDecimal(maximum));

        serviceItemRepository.save(item);
    }

    private GroomingRequest createScheduledRequest(
            String dogName,
            LocalDate date,
            LocalTime time
    ) {

        GroomingRequest request =
                createRequest(client, dogName);

        request.setStatus(GroomingRequestStatus.SCHEDULED);
        request.setAppointmentDate(date);
        request.setAppointmentTime(time);

        return requestRepository.save(request);
    }

    private void saveAgreedService(
            GroomingRequest request,
            String serviceCode,
            String serviceName,
            String minimum,
            String maximum
    ) {

        GroomingServiceItem item =
                new GroomingServiceItem();

        item.setGroomingRequest(request);
        item.setPricingStage(GroomingPricingStage.AGREED);
        item.setServiceCode(serviceCode);
        item.setServiceName(serviceName);
        item.setMinimumPrice(new BigDecimal(minimum));
        item.setMaximumPrice(new BigDecimal(maximum));

        serviceItemRepository.save(item);
    }

    // ==========================================
    // Dashboard tests
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomerDashboardDisplaysPendingRequestAndStoredEstimate()
            throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(view().name("groomer"))
                .andExpect(model().attributeExists(
                        "pendingRequests",
                        "pendingRequestCount",
                        "upcomingAppointmentCount",
                        "completedServiceCount"
                ))
                .andExpect(content().string(
                        containsString("Dashboard Test Buddy")
                ))
                .andExpect(content().string(
                        containsString("Dashboard Test Customer")
                ))
                .andExpect(content().string(
                        containsString("Grooming-only customer")
                ))
                .andExpect(content().string(
                        containsString("Muzzle required")
                ))
                .andExpect(content().string(
                        containsString("$140 – $235")
                ))
                .andExpect(content().string(
                        containsString("(206) 555-0123")
                ))
                .andExpect(content().string(
                        containsString("Please call before scheduling.")
                ))
                // The denied dog's name is allowed in the client directory.

                .andExpect(content().string(
                        containsString("Dashboard Test Denied Dog")
                ))

// However, the denied request must not appear
// in the pending requests collection.

                .andExpect(mvcResult -> {

                    List<?> pendingRequests = (List<?>) mvcResult
                            .getModelAndView()
                            .getModel()
                            .get("pendingRequests");

                    assertThat(
                            pendingRequests.stream()
                                    .map(RequestView.class::cast)
                                    .map(RequestView::dogName)
                                    .toList()
                    )
                            .contains("Dashboard Test Buddy")
                            .doesNotContain("Dashboard Test Denied Dog");
                });
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanViewPendingGroomingRequests()
            throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(view().name("groomer"))
                .andExpect(content().string(
                        containsString("Dashboard Test Buddy")
                ));
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotViewGroomerRequestInformation()
            throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void displaysScheduledAppointmentAndPreservesOriginalEstimate()
            throws Exception {

        GroomingRequest scheduled =
                createScheduledRequest(
                        "Scheduled Test Dog",
                        LocalDate.now(businessClock).plusDays(1),
                        LocalTime.of(10, 0)
                );

        saveEstimatedService(
                scheduled,
                "BASE_GROOMING",
                "Base Grooming",
                "95.00",
                "95.00"
        );

        saveEstimatedService(
                scheduled,
                "HAIRCUT",
                "Haircut",
                "45.00",
                "140.00"
        );

        saveAgreedService(
                scheduled,
                "BASE_GROOMING",
                "Base Grooming",
                "95.00",
                "95.00"
        );

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(model().attribute(
                        "upcomingAppointmentCount",
                        1L
                ))
                .andExpect(content().string(
                        containsString("Scheduled Test Dog")
                ))
                .andExpect(content().string(
                        containsString("View Appointment")
                ))
                .andExpect(content().string(
                        containsString("Original Requested Services")
                ))
                .andExpect(content().string(
                        containsString(
                                "groomingAppointmentModal-"
                                        + scheduled.getId()
                        )
                ))
                .andExpect(mvcResult -> {

                    Object attribute = mvcResult
                            .getModelAndView()
                            .getModel()
                            .get("appointmentDays");

                    assertThat(attribute)
                            .isInstanceOf(List.class);

                    List<?> days = (List<?>) attribute;

                    assertThat(days).hasSize(1);

                    AppointmentDayView day =
                            (AppointmentDayView) days.get(0);

                    assertThat(day.appointments()).hasSize(1);

                    var appointment =
                            day.appointments().get(0);

                    assertThat(appointment.request().id())
                            .isEqualTo(scheduled.getId());

                    assertThat(appointment.request().estimatedTotal())
                            .isEqualTo("$140 – $235");

                    assertThat(appointment.agreedTotal())
                            .isEqualTo("$95");

                    assertThat(appointment.agreedServices())
                            .hasSize(1);

                    assertThat(appointment.timeLabel())
                            .isEqualTo("10:00 AM");
                });
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void groupsAppointmentsAndPreservesOverlappingTimes()
            throws Exception {

        LocalDate today = LocalDate.now(businessClock);

        LocalDate tomorrow = today.plusDays(1);

        GroomingRequest later =
                createScheduledRequest(
                        "Afternoon Test Dog",
                        tomorrow,
                        LocalTime.of(14, 0)
                );

        GroomingRequest first =
                createScheduledRequest(
                        "First Morning Test Dog",
                        tomorrow,
                        LocalTime.of(10, 0)
                );

        GroomingRequest second =
                createScheduledRequest(
                        "Second Morning Test Dog",
                        tomorrow,
                        LocalTime.of(10, 0)
                );

        GroomingRequest past =
                createScheduledRequest(
                        "Past Appointment Test Dog",
                        today.minusDays(1),
                        LocalTime.of(9, 0)
                );

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(model().attribute(
                        "upcomingAppointmentCount",
                        3L
                ))
                .andExpect(content().string(
                        containsString("Past appointment date")
                ))
                .andExpect(mvcResult -> {

                    List<?> days = (List<?>) mvcResult
                            .getModelAndView()
                            .getModel()
                            .get("appointmentDays");

                    assertThat(days).hasSize(2);

                    AppointmentDayView pastDay =
                            (AppointmentDayView) days.get(0);

                    AppointmentDayView upcomingDay =
                            (AppointmentDayView) days.get(1);

                    assertThat(pastDay.pastDate()).isTrue();

                    assertThat(pastDay.appointments())
                            .hasSize(1);

                    assertThat(
                            pastDay.appointments()
                                    .get(0)
                                    .request()
                                    .id()
                    ).isEqualTo(past.getId());

                    assertThat(upcomingDay.pastDate())
                            .isFalse();

                    assertThat(upcomingDay.date())
                            .isEqualTo(tomorrow);

                    assertThat(upcomingDay.appointments())
                            .extracting(
                                    appointment ->
                                            appointment.request().id()
                            )
                            .containsExactly(
                                    first.getId(),
                                    second.getId(),
                                    later.getId()
                            );
                });
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void displaysEmptyAppointmentsState()
            throws Exception {

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(model().attribute(
                        "upcomingAppointmentCount",
                        0L
                ))
                .andExpect(content().string(
                        containsString(
                                "No scheduled grooming appointments."
                        )
                ))
                .andExpect(mvcResult -> {

                    List<?> days = (List<?>) mvcResult
                            .getModelAndView()
                            .getModel()
                            .get("appointmentDays");

                    assertThat(days).isEmpty();
                });
    }
}