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

    @BeforeEach
    void setup() {

        GroomingClient client = new GroomingClient();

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
                .andExpect(content().string(
                        not(containsString("Dashboard Test Denied Dog"))
                ));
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
}