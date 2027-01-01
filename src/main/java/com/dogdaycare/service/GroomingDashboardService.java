package com.dogdaycare.service;

import com.dogdaycare.model.GroomingPricingStage;
import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.model.GroomingRequestStatus;
import com.dogdaycare.model.GroomingServiceItem;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.repository.GroomingServiceItemRepository;
import com.dogdaycare.service.GroomerDocumentAccessService.DocumentView;
import com.dogdaycare.model.GroomingClient;
import com.dogdaycare.repository.GroomingClientRepository;
import com.dogdaycare.repository.GroomingRequestRepository.ClientRequestSummary;
import java.time.Instant;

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
import java.time.LocalTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.stream.Stream;

@Service
@Transactional(readOnly = true)
public class GroomingDashboardService {

    private final GroomingRequestRepository requestRepository;

    private final GroomingServiceItemRepository serviceItemRepository;

    private final Clock businessClock;

    private final GroomerDocumentAccessService documentAccessService;

    private final GroomingClientRepository clientRepository;

    public GroomingDashboardService(
            GroomingRequestRepository requestRepository,
            GroomingServiceItemRepository serviceItemRepository,
            Clock businessClock,
            GroomerDocumentAccessService documentAccessService,
            GroomingClientRepository clientRepository
    ) {

        this.requestRepository = requestRepository;
        this.serviceItemRepository = serviceItemRepository;
        this.businessClock = businessClock;
        this.documentAccessService = documentAccessService;
        this.clientRepository = clientRepository;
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

        List<GroomingRequest> scheduledRequests =
                requestRepository
                        .findByStatusOrderByAppointmentDateAscAppointmentTimeAsc(
                                GroomingRequestStatus.SCHEDULED
                        );

        List<Long> requestIds = Stream.concat(
                        requests.stream(),
                        scheduledRequests.stream()
                )
                .map(GroomingRequest::getId)
                .toList();

        List<Long> scheduledRequestIds =
                scheduledRequests.stream()
                        .map(GroomingRequest::getId)
                        .toList();

        Map<Long, List<GroomingServiceItem>> estimatedItems =
                loadServiceItems(
                        requestIds,
                        GroomingPricingStage.ESTIMATED
                );

        Map<Long, List<GroomingServiceItem>> agreedItems =
                loadServiceItems(
                        scheduledRequestIds,
                        GroomingPricingStage.AGREED
                );

        // Reuse document metadata for requests belonging
        // to the same grooming client.

        Map<Long, List<DocumentView>> documentsByClient =
                new HashMap<>();

        List<RequestView> pendingRequests = requests.stream()
                .map(request -> createRequestView(
                        request,
                        estimatedItems.getOrDefault(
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

        LocalDate today = LocalDate.now(businessClock);

        List<AppointmentDayView> appointmentDays =
                createAppointmentDays(
                        scheduledRequests,
                        estimatedItems,
                        agreedItems,
                        documentsByClient,
                        today
                );

        long upcomingAppointments =
                scheduledRequests.stream()
                        .filter(request ->
                                !request.getAppointmentDate()
                                        .isBefore(today)
                        )
                        .count();

        long completedServices =
                requestRepository.countByStatus(
                        GroomingRequestStatus.COMPLETED
                );

        return new DashboardView(
                pendingRequests,
                upcomingAppointments,
                completedServices,
                appointmentDays
        );
    }

    // ==========================================
// Load grooming history
// ==========================================

    public List<HistoryView> loadHistory() {

        List<GroomingRequest> requests = Stream.of(
                        GroomingRequestStatus.COMPLETED,
                        GroomingRequestStatus.CANCELED,
                        GroomingRequestStatus.DENIED
                )
                .flatMap(status ->
                        requestRepository
                                .findByStatusOrderByCreatedAtDesc(status)
                                .stream()
                )
                .sorted(
                        Comparator
                                .comparing(this::historyActivityAt)
                                .thenComparing(GroomingRequest::getId)
                                .reversed()
                )
                .toList();

        if (requests.isEmpty()) {
            return List.of();
        }

        List<Long> requestIds = requests.stream()
                .map(GroomingRequest::getId)
                .toList();

        Map<Long, List<GroomingServiceItem>> estimatedItems =
                loadServiceItems(
                        requestIds,
                        GroomingPricingStage.ESTIMATED
                );

        Map<Long, List<GroomingServiceItem>> agreedItems =
                loadServiceItems(
                        requestIds,
                        GroomingPricingStage.AGREED
                );

        Map<Long, List<GroomingServiceItem>> finalItems =
                loadServiceItems(
                        requestIds,
                        GroomingPricingStage.FINAL
                );

        return requests.stream()
                .map(request -> createHistoryView(
                        request,
                        estimatedItems.getOrDefault(
                                request.getId(),
                                List.of()
                        ),
                        agreedItems.getOrDefault(
                                request.getId(),
                                List.of()
                        ),
                        finalItems.getOrDefault(
                                request.getId(),
                                List.of()
                        )
                ))
                .toList();
    }

// ==========================================
// Determine historical activity timestamp
// ==========================================

    private Instant historyActivityAt(GroomingRequest request) {

        Instant activity = switch (request.getStatus()) {

            case COMPLETED -> request.getCompletedAt();

            case CANCELED -> request.getCanceledAt();

            default -> request.getUpdatedAt();
        };

        return activity != null
                ? activity
                : request.getCreatedAt();
    }

// ==========================================
// Convert historical request
// ==========================================

    private HistoryView createHistoryView(
            GroomingRequest request,
            List<GroomingServiceItem> estimatedItems,
            List<GroomingServiceItem> agreedItems,
            List<GroomingServiceItem> finalItems
    ) {

        DateTimeFormatter dateFormatter =
                DateTimeFormatter.ofPattern(
                        "MMM d, yyyy",
                        Locale.US
                );

        DateTimeFormatter timeFormatter =
                DateTimeFormatter.ofPattern(
                        "h:mm a",
                        Locale.US
                );

        DateTimeFormatter dateTimeFormatter =
                DateTimeFormatter.ofPattern(
                                "MMM d, yyyy 'at' h:mm a",
                                Locale.US
                        )
                        .withZone(businessClock.getZone());

        String appointmentLabel = "Not scheduled";

        if (request.getAppointmentDate() != null) {

            appointmentLabel = request.getAppointmentDate()
                    .format(dateFormatter);

            if (request.getAppointmentTime() != null) {

                appointmentLabel += " at "
                        + request.getAppointmentTime()
                        .format(timeFormatter);
            }
        }

        String statusLabel;
        String badgeClass;
        String noteLabel;
        String note;

        switch (request.getStatus()) {

            case COMPLETED -> {

                statusLabel = "Completed";
                badgeClass = "bg-success";
                noteLabel = "Completion Notes";
                note = request.getCompletionNote();
            }

            case CANCELED -> {

                statusLabel = "Canceled";
                badgeClass = "bg-secondary";
                noteLabel = "Cancellation Reason";
                note = request.getCancellationReason();
            }

            case DENIED -> {

                statusLabel = "Denied";
                badgeClass = "bg-danger";
                noteLabel = "Denial Reason";
                note = request.getDenialReason();
            }

            default -> throw new IllegalArgumentException(
                    "Request is not a historical record."
            );
        }

        List<HistoryPriceView> pricing = Stream.of(
                        createHistoryPriceView(
                                "Original Estimate",
                                estimatedItems
                        ),
                        createHistoryPriceView(
                                "Agreed Pricing",
                                agreedItems
                        ),
                        createHistoryPriceView(
                                "Final Pricing",
                                finalItems
                        )
                )
                .filter(price -> !price.services().isEmpty())
                .toList();

        String summaryPriceLabel = switch (request.getStatus()) {

            case COMPLETED -> "Final total";

            case CANCELED -> "Agreed estimate";

            default -> "Original estimate";
        };

        List<GroomingServiceItem> summaryItems =
                switch (request.getStatus()) {

                    case COMPLETED -> finalItems;

                    case CANCELED -> agreedItems;

                    default -> estimatedItems;
                };

        String summaryPrice = summaryItems.isEmpty()
                ? "Unavailable"
                : formatEstimateTotal(summaryItems);

        String activityLabel =
                request.getStatus() == GroomingRequestStatus.DENIED
                        ? "Last updated"
                        : statusLabel;

        return new HistoryView(
                request.getId(),
                request.getDogName(),
                request.getClientName(),
                request.getClientEmail(),
                formatPhone(request.getClientPhone()),
                request.getWeightRange().getDisplayName(),
                request.getCoatType().getDisplayName(),
                request.isMuzzleRequired(),
                request.getCustomerNote(),
                statusLabel,
                badgeClass,
                appointmentLabel,
                activityLabel,
                dateTimeFormatter.format(historyActivityAt(request)),
                summaryPriceLabel,
                summaryPrice,
                noteLabel,
                note,
                pricing
        );
    }

// ==========================================
// Historical pricing breakdown
// ==========================================

    private HistoryPriceView createHistoryPriceView(
            String label,
            List<GroomingServiceItem> items
    ) {

        return new HistoryPriceView(
                label,
                createServiceViews(items),
                formatEstimateTotal(items)
        );
    }

    // ==========================================
// Load grooming client directory
// ==========================================

    public List<ClientView> loadClientDirectory() {

        List<GroomingClient> clients =
                clientRepository.findAllByOrderByFullNameAsc();

        if (clients.isEmpty()) {

            return List.of();
        }

        // Group lightweight request summaries by client ID.

        Map<Long, List<ClientRequestSummary>> requestsByClient =
                requestRepository.findClientRequestSummaries()
                        .stream()
                        .collect(
                                Collectors.groupingBy(
                                        ClientRequestSummary::getClientId
                                )
                        );

        return clients.stream()
                .map(client -> createClientView(
                        client,
                        requestsByClient.getOrDefault(
                                client.getId(),
                                List.of()
                        )
                ))
                .toList();
    }

// ==========================================
// Convert grooming client information
// ==========================================

    private ClientView createClientView(
            GroomingClient client,
            List<ClientRequestSummary> requests
    ) {

        List<ClientDogView> dogs =
                createClientDogViews(requests);

        boolean daycareAccountLinked =
                client.getUser() != null;

        String customerType = daycareAccountLinked
                ? "Daycare account linked"
                : "Grooming-only customer";

        long pendingRequests = requests.stream()
                .filter(request ->
                        request.getStatus()
                                == GroomingRequestStatus.PENDING
                )
                .count();

        long scheduledAppointments = requests.stream()
                .filter(request ->
                        request.getStatus()
                                == GroomingRequestStatus.SCHEDULED
                )
                .count();

        long completedServices = requests.stream()
                .filter(request ->
                        request.getStatus()
                                == GroomingRequestStatus.COMPLETED
                )
                .count();

        return new ClientView(
                client.getId(),
                client.getFullName(),
                client.getEmail(),
                formatPhone(client.getPhone()),
                daycareAccountLinked,
                customerType,
                dogs,
                pendingRequests,
                scheduledAppointments,
                completedServices
        );
    }

// ==========================================
// Group dogs using latest submitted information
// ==========================================

    private List<ClientDogView> createClientDogViews(
            List<ClientRequestSummary> requests
    ) {

        Map<String, ClientDogView> dogsByName =
                new LinkedHashMap<>();

        DateTimeFormatter dateFormatter =
                DateTimeFormatter.ofPattern(
                                "MMM d, yyyy",
                                Locale.US
                        )
                        .withZone(businessClock.getZone());

        // Requests are already ordered newest first.

        for (ClientRequestSummary request : requests) {

            String dogName = request.getDogName().strip();

            String nameKey =
                    dogName.toLowerCase(Locale.ROOT);

            dogsByName.computeIfAbsent(
                    nameKey,
                    key -> new ClientDogView(
                            dogName,
                            request.getWeightRange().getDisplayName(),
                            request.getCoatType().getDisplayName(),
                            request.getMuzzleRequired(),
                            dateFormatter.format(
                                    request.getCreatedAt()
                            )
                    )
            );
        }

        return dogsByName.values()
                .stream()
                .sorted(
                        Comparator.comparing(
                                ClientDogView::dogName,
                                String.CASE_INSENSITIVE_ORDER
                        )
                )
                .toList();
    }

    // ==========================================
// Load stored services by pricing stage
// ==========================================

    private Map<Long, List<GroomingServiceItem>> loadServiceItems(
            List<Long> requestIds,
            GroomingPricingStage pricingStage
    ) {

        if (requestIds.isEmpty()) {
            return Map.of();
        }

        return serviceItemRepository
                .findByGroomingRequestIdInAndPricingStageOrderByIdAsc(
                        requestIds,
                        pricingStage
                )
                .stream()
                .collect(
                        Collectors.groupingBy(
                                item -> item.getGroomingRequest().getId()
                        )
                );
    }

    // ==========================================
// Group scheduled appointments by date
// ==========================================

    private List<AppointmentDayView> createAppointmentDays(
            List<GroomingRequest> scheduledRequests,
            Map<Long, List<GroomingServiceItem>> estimatedItems,
            Map<Long, List<GroomingServiceItem>> agreedItems,
            Map<Long, List<DocumentView>> documentsByClient,
            LocalDate today
    ) {

        DateTimeFormatter dateFormatter =
                DateTimeFormatter.ofPattern(
                        "EEEE, MMMM d, yyyy",
                        Locale.US
                );

        DateTimeFormatter timeFormatter =
                DateTimeFormatter.ofPattern(
                        "h:mm a",
                        Locale.US
                );

        Map<LocalDate, List<AppointmentView>> appointmentsByDate =
                new LinkedHashMap<>();

        List<GroomingRequest> sortedRequests =
                scheduledRequests.stream()
                        .sorted(
                                Comparator
                                        .comparing(
                                                GroomingRequest::getAppointmentDate
                                        )
                                        .thenComparing(
                                                GroomingRequest::getAppointmentTime
                                        )
                                        .thenComparing(
                                                GroomingRequest::getId
                                        )
                        )
                        .toList();

        for (GroomingRequest request : sortedRequests) {

            List<DocumentView> documents =
                    documentsByClient.computeIfAbsent(
                            request.getGroomingClient().getId(),
                            clientId -> documentAccessService
                                    .listForClient(
                                            request.getGroomingClient()
                                    )
                    );

            RequestView originalRequest =
                    createRequestView(
                            request,
                            estimatedItems.getOrDefault(
                                    request.getId(),
                                    List.of()
                            ),
                            documents
                    );

            List<GroomingServiceItem> approvedServices =
                    agreedItems.getOrDefault(
                            request.getId(),
                            List.of()
                    );

            LocalDate appointmentDate =
                    request.getAppointmentDate();

            LocalTime appointmentTime =
                    request.getAppointmentTime();

            AppointmentView appointment =
                    new AppointmentView(
                            originalRequest,
                            appointmentDate,
                            appointmentTime,
                            appointmentTime.format(timeFormatter),
                            createServiceViews(approvedServices),
                            formatEstimateTotal(approvedServices)
                    );

            appointmentsByDate
                    .computeIfAbsent(
                            appointmentDate,
                            date -> new java.util.ArrayList<>()
                    )
                    .add(appointment);
        }

        return appointmentsByDate.entrySet()
                .stream()
                .map(entry -> new AppointmentDayView(
                        entry.getKey(),
                        entry.getKey().format(dateFormatter),
                        entry.getKey().isBefore(today),
                        List.copyOf(entry.getValue())
                ))
                .toList();
    }

    // ==========================================
    // Convert entities into dashboard data
    // ==========================================

    private RequestView createRequestView(
            GroomingRequest request,
            List<GroomingServiceItem> serviceItems,
            List<DocumentView> documents
    ) {

        List<ServiceItemView> services =
                createServiceViews(serviceItems);

        String estimatedTotal =
                formatEstimateTotal(serviceItems);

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

    private List<ServiceItemView> createServiceViews(
            List<GroomingServiceItem> serviceItems
    ) {

        return serviceItems.stream()
                .map(item -> new ServiceItemView(
                        item.getServiceName(),
                        formatPrice(
                                item.getMinimumPrice(),
                                item.getMaximumPrice()
                        )
                ))
                .toList();
    }

    private String formatEstimateTotal(
            List<GroomingServiceItem> serviceItems
    ) {

        if (serviceItems.isEmpty()) {
            return "Estimate unavailable";
        }

        BigDecimal minimum = serviceItems.stream()
                .map(GroomingServiceItem::getMinimumPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal maximum = serviceItems.stream()
                .map(GroomingServiceItem::getMaximumPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return formatPrice(minimum, maximum);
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
            long completedServices,
            List<AppointmentDayView> appointmentDays
    ) {
    }

    public record AppointmentDayView(
            LocalDate date,
            String dateLabel,
            boolean pastDate,
            List<AppointmentView> appointments
    ) {
    }

    public record AppointmentView(
            RequestView request,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            String timeLabel,
            List<ServiceItemView> agreedServices,
            String agreedTotal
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

    // ==========================================
// Grooming client directory view models
// ==========================================

    public record ClientView(
            Long id,
            String fullName,
            String email,
            String phone,
            boolean daycareAccountLinked,
            String customerType,
            List<ClientDogView> dogs,
            long pendingRequests,
            long scheduledAppointments,
            long completedServices
    ) {
    }

    public record ClientDogView(
            String dogName,
            String weightRange,
            String coatType,
            boolean muzzleRequired,
            String lastRequestAt
    ) {
    }

    // ==========================================
// Grooming history view models
// ==========================================

    public record HistoryView(
            Long id,
            String dogName,
            String clientName,
            String clientEmail,
            String clientPhone,
            String weightRange,
            String coatType,
            boolean muzzleRequired,
            String customerNote,
            String statusLabel,
            String badgeClass,
            String appointmentLabel,
            String activityLabel,
            String activityAt,
            String summaryPriceLabel,
            String summaryPrice,
            String noteLabel,
            String note,
            List<HistoryPriceView> pricing
    ) {
    }

    public record HistoryPriceView(
            String label,
            List<ServiceItemView> services,
            String total
    ) {
    }
}