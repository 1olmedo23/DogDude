package com.dogdaycare.service;

import com.dogdaycare.model.GroomingPricingStage;
import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.model.GroomingRequestStatus;
import com.dogdaycare.model.GroomingServiceItem;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.repository.GroomingServiceItemRepository;
import com.dogdaycare.service.GroomerDocumentAccessService.DocumentView;

import java.util.HashMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class GroomingDashboardService {

    private final GroomingRequestRepository requestRepository;

    private final GroomingServiceItemRepository serviceItemRepository;

    private final Clock businessClock;

    private final GroomerDocumentAccessService documentAccessService;

    public GroomingDashboardService(
            GroomingRequestRepository requestRepository,
            GroomingServiceItemRepository serviceItemRepository,
            Clock businessClock,
            GroomerDocumentAccessService documentAccessService
    ) {

        this.requestRepository = requestRepository;
        this.serviceItemRepository = serviceItemRepository;
        this.businessClock = businessClock;
        this.documentAccessService = documentAccessService;
    }

    // ==========================================
    // Load groomer dashboard
    // ==========================================

    public DashboardView loadDashboard() {

        List<GroomingRequest> requests =
                requestRepository
                        .findByStatusOrderByCreatedAtAsc(
                                GroomingRequestStatus.PENDING
                        );

        List<Long> requestIds = requests.stream()
                .map(GroomingRequest::getId)
                .toList();

        Map<Long, List<GroomingServiceItem>> itemsByRequest =
                loadEstimatedItems(requestIds);

        // Reuse document metadata for requests belonging
// to the same grooming client.

        Map<Long, List<DocumentView>> documentsByClient =
                new HashMap<>();

        List<RequestView> pendingRequests = requests.stream()
                .map(request -> createRequestView(
                        request,
                        itemsByRequest.getOrDefault(
                                request.getId(),
                                List.of()
                        ),
                        documentsByClient.computeIfAbsent(
                                request.getGroomingClient().getId(),
                                clientId -> documentAccessService
                                        .listForClient(
                                                request.getGroomingClient()
                                        )
                        )
                ))
                .toList();

        long upcomingAppointments =
                requestRepository
                        .countByStatusAndAppointmentDateGreaterThanEqual(
                                GroomingRequestStatus.SCHEDULED,
                                LocalDate.now(businessClock)
                        );

        long completedServices =
                requestRepository.countByStatus(
                        GroomingRequestStatus.COMPLETED
                );

        return new DashboardView(
                pendingRequests,
                upcomingAppointments,
                completedServices
        );
    }

    // ==========================================
    // Load stored estimated services
    // ==========================================

    private Map<Long, List<GroomingServiceItem>> loadEstimatedItems(
            List<Long> requestIds
    ) {

        if (requestIds.isEmpty()) {
            return Map.of();
        }

        return serviceItemRepository
                .findByGroomingRequestIdInAndPricingStageOrderByIdAsc(
                        requestIds,
                        GroomingPricingStage.ESTIMATED
                )
                .stream()
                .collect(
                        Collectors.groupingBy(
                                item -> item.getGroomingRequest().getId()
                        )
                );
    }

    // ==========================================
    // Convert entities into dashboard data
    // ==========================================

    private RequestView createRequestView(
            GroomingRequest request,
            List<GroomingServiceItem> serviceItems,
            List<DocumentView> documents
    ) {

        List<ServiceItemView> services = serviceItems.stream()
                .map(item -> new ServiceItemView(
                        item.getServiceName(),
                        formatPrice(
                                item.getMinimumPrice(),
                                item.getMaximumPrice()
                        )
                ))
                .toList();

        BigDecimal minimum = serviceItems.stream()
                .map(GroomingServiceItem::getMinimumPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal maximum = serviceItems.stream()
                .map(GroomingServiceItem::getMaximumPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        String estimatedTotal = serviceItems.isEmpty()
                ? "Estimate unavailable"
                : formatPrice(minimum, maximum);

        // Preserve the customer's originally selected add-ons.

        List<String> originalAddOns = serviceItems.stream()
                .map(GroomingServiceItem::getServiceCode)
                .filter(code -> !"BASE_GROOMING".equals(code))
                .toList();

        boolean daycareAccountLinked =
                request.getGroomingClient().getUser() != null;

        String customerType = daycareAccountLinked
                ? "Daycare account linked"
                : "Grooming-only customer";

        String submittedAt = DateTimeFormatter
                .ofPattern(
                        "MMM d, yyyy 'at' h:mm a",
                        Locale.US
                )
                .withZone(businessClock.getZone())
                .format(request.getCreatedAt());

        return new RequestView(
                request.getId(),
                request.getClientName(),
                request.getClientEmail(),
                formatPhone(request.getClientPhone()),
                request.getDogName(),
                request.getWeightRange().getDisplayName(),
                request.getCoatType().getDisplayName(),
                request.isMuzzleRequired(),
                request.getCustomerNote(),
                customerType,
                daycareAccountLinked,
                submittedAt,
                services,
                estimatedTotal,
                documents,
                originalAddOns
        );
    }

    // ==========================================
    // Display formatting
    // ==========================================

    private String formatPrice(
            BigDecimal minimum,
            BigDecimal maximum
    ) {

        String minimumText =
                "$" + minimum.stripTrailingZeros().toPlainString();

        if (minimum.compareTo(maximum) == 0) {
            return minimumText;
        }

        return minimumText
                + " – $"
                + maximum.stripTrailingZeros().toPlainString();
    }

    private String formatPhone(String phone) {

        if (phone == null || !phone.matches("\\d{10}")) {
            return phone;
        }

        return "(" + phone.substring(0, 3)
                + ") " + phone.substring(3, 6)
                + "-" + phone.substring(6);
    }

    // ==========================================
    // Dashboard view models
    // ==========================================

    public record DashboardView(
            List<RequestView> pendingRequests,
            long upcomingAppointments,
            long completedServices
    ) {
    }

    public record RequestView(
            Long id,
            String clientName,
            String clientEmail,
            String clientPhone,
            String dogName,
            String weightRange,
            String coatType,
            boolean muzzleRequired,
            String customerNote,
            String customerType,
            boolean daycareAccountLinked,
            String submittedAt,
            List<ServiceItemView> services,
            String estimatedTotal,
            List<DocumentView> documents,
            List<String> originalAddOns
    ) {
    }

    public record ServiceItemView(
            String serviceName,
            String price
    ) {
    }
}