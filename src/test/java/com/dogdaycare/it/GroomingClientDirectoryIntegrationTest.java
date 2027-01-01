package com.dogdaycare.it;

import com.dogdaycare.model.*;
import com.dogdaycare.repository.GroomingClientRepository;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.service.GroomingDashboardService;
import com.dogdaycare.service.GroomingDashboardService.ClientView;
import com.dogdaycare.service.GroomingDashboardService.ClientDogView;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.hamcrest.Matchers.containsString;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GroomingClientDirectoryIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private GroomingDashboardService dashboardService;

    // ==========================================
    // Test helper methods
    // ==========================================

    private GroomingClient createClient(
            String fullName,
            String email
    ) {

        GroomingClient client = new GroomingClient();

        client.setFullName(fullName);
        client.setEmail(email);
        client.setPhone("2065550123");

        return clientRepository.saveAndFlush(client);
    }

    private GroomingRequest createRequest(
            GroomingClient client,
            String dogName,
            GroomingRequestStatus status,
            GroomingWeightRange weight,
            boolean muzzleRequired
    ) {

        GroomingRequest request = new GroomingRequest();

        request.setGroomingClient(client);

        request.setClientName(client.getFullName());
        request.setClientEmail(client.getEmail());
        request.setClientPhone(client.getPhone());

        request.setDogName(dogName);
        request.setWeightRange(weight);

        request.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        request.setMuzzleRequired(muzzleRequired);

        request.setStatus(status);

        if (
                status == GroomingRequestStatus.SCHEDULED
                        || status == GroomingRequestStatus.COMPLETED
        ) {

            request.setAppointmentDate(
                    LocalDate.of(2027, 1, 5)
            );

            request.setAppointmentTime(
                    LocalTime.of(10, 0)
            );
        }

        if (status == GroomingRequestStatus.COMPLETED) {

            request.setCompletedAt(Instant.now());
        }

        if (status == GroomingRequestStatus.DENIED) {

            request.setDenialReason("Test denial reason.");

        }

        return requestRepository.saveAndFlush(request);
    }

    private ClientView findClientView(Long clientId) {

        return dashboardService.loadClientDirectory()
                .stream()
                .filter(client ->
                        client.id().equals(clientId)
                )
                .findFirst()
                .orElseThrow();
    }

    // ==========================================
    // Test 1: Group dogs and preserve latest information
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void groupsDogsAndDisplaysLatestSubmittedInformation() {

        GroomingClient client = createClient(
                "Directory Test Customer",
                "directory-test@example.test"
        );

        // Older information for Buddy.

        createRequest(
                client,
                "buddy",
                GroomingRequestStatus.COMPLETED,
                GroomingWeightRange.LBS_50_74,
                false
        );

        // Latest submitted information for Buddy.

        createRequest(
                client,
                "Buddy",
                GroomingRequestStatus.SCHEDULED,
                GroomingWeightRange.LBS_75_100,
                true
        );

        createRequest(
                client,
                "Luna",
                GroomingRequestStatus.PENDING,
                GroomingWeightRange.LBS_26_49,
                false
        );

        createRequest(
                client,
                "Rocky",
                GroomingRequestStatus.DENIED,
                GroomingWeightRange.LBS_26_49,
                false
        );

        ClientView view = findClientView(client.getId());

        assertThat(view.fullName())
                .isEqualTo("Directory Test Customer");

        assertThat(view.phone())
                .isEqualTo("(206) 555-0123");

        assertThat(view.daycareAccountLinked())
                .isFalse();

        assertThat(view.dogs())
                .extracting(ClientDogView::dogName)
                .containsExactly("Buddy", "Luna", "Rocky");

        ClientDogView buddy = view.dogs()
                .stream()
                .filter(dog -> "Buddy".equals(dog.dogName()))
                .findFirst()
                .orElseThrow();

        assertThat(buddy.weightRange())
                .isEqualTo(
                        GroomingWeightRange.LBS_75_100
                                .getDisplayName()
                );

        assertThat(buddy.muzzleRequired())
                .isTrue();

        assertThat(buddy.lastRequestAt())
                .isNotBlank();

        assertThat(view.pendingRequests())
                .isEqualTo(1);

        assertThat(view.scheduledAppointments())
                .isEqualTo(1);

        assertThat(view.completedServices())
                .isEqualTo(1);
    }

    // ==========================================
    // Test 2: Keep separate clients and empty profiles
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void keepsSeparateClientsAndIncludesEmptyProfiles() {

        GroomingClient firstClient = createClient(
                "Same Name Customer",
                "directory-first@example.test"
        );

        GroomingClient secondClient = createClient(
                "Same Name Customer",
                "directory-second@example.test"
        );

        GroomingClient emptyClient = createClient(
                "Empty Directory Customer",
                "directory-empty@example.test"
        );

        createRequest(
                firstClient,
                "Buddy",
                GroomingRequestStatus.PENDING,
                GroomingWeightRange.LBS_26_49,
                false
        );

        createRequest(
                secondClient,
                "Buddy",
                GroomingRequestStatus.PENDING,
                GroomingWeightRange.LBS_75_100,
                true
        );

        ClientView first = findClientView(firstClient.getId());

        ClientView second = findClientView(secondClient.getId());

        ClientView empty = findClientView(emptyClient.getId());

        assertThat(first.id())
                .isNotEqualTo(second.id());

        assertThat(first.dogs())
                .hasSize(1);

        assertThat(second.dogs())
                .hasSize(1);

        assertThat(first.dogs().get(0).muzzleRequired())
                .isFalse();

        assertThat(second.dogs().get(0).muzzleRequired())
                .isTrue();

        assertThat(empty.dogs())
                .isEmpty();

        assertThat(empty.pendingRequests())
                .isZero();

        assertThat(empty.scheduledAppointments())
                .isZero();

        assertThat(empty.completedServices())
                .isZero();
    }

    // ==========================================
// Test 3: Render grooming client directory
// ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomerDashboardProvidesClientDirectory()
            throws Exception {

        GroomingClient client = createClient(
                "Dashboard Directory Customer",
                "dashboard-directory@example.test"
        );

        createRequest(
                client,
                "Directory Profile Dog",
                GroomingRequestStatus.DENIED,
                GroomingWeightRange.LBS_75_100,
                true
        );

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(view().name("groomer"))
                .andExpect(
                        model().attributeExists(
                                "groomingClients"
                        )
                )
                .andExpect(content().string(
                        containsString(
                                "Dashboard Directory Customer"
                        )
                ))
                .andExpect(content().string(
                        containsString(
                                "dashboard-directory@example.test"
                        )
                ))
                .andExpect(content().string(
                        containsString(
                                "Directory Profile Dog"
                        )
                ))
                .andExpect(content().string(
                        containsString("View Profile")
                ))
                .andExpect(content().string(
                        containsString(
                                "groomingClientModal-" + client.getId()
                        )
                ));
    }
}