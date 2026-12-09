package com.dogdaycare.controller;

import com.dogdaycare.model.Booking;
import com.dogdaycare.model.User;
import com.dogdaycare.repository.BookingRepository;
import com.dogdaycare.repository.FileRepository;
import com.dogdaycare.repository.UserRepository;
import com.dogdaycare.service.BookingLimitService;
import com.dogdaycare.service.BundleService;
import com.dogdaycare.service.CancelPolicyService;
import com.dogdaycare.service.PricingService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.dogdaycare.service.SetForgetService;
import com.dogdaycare.dto.SetForgetRuleRequest;
import com.dogdaycare.service.PricingRules;

import org.springframework.format.annotation.DateTimeFormat;
import static org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.ResponseBody;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import jakarta.transaction.Transactional;

@Controller
@RequestMapping("/booking")
public class BookingController {

    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final BookingLimitService bookingLimitService;
    private final CancelPolicyService cancelPolicyService;
    private final FileRepository fileRepository;
    private final PricingService pricingService;
    private final BundleService bundleService;
    private final SetForgetService setForgetService;

    private final Clock clock;

    public BookingController(BookingRepository bookingRepository,
                             UserRepository userRepository,
                             BookingLimitService bookingLimitService,
                             CancelPolicyService cancelPolicyService,
                             FileRepository fileRepository,
                             PricingService pricingService,
                             BundleService bundleService,
                             SetForgetService setForgetService,
                             Clock clock) {
        this.bookingRepository = bookingRepository;
        this.userRepository = userRepository;
        this.bookingLimitService = bookingLimitService;
        this.cancelPolicyService = cancelPolicyService;
        this.fileRepository = fileRepository;
        this.pricingService = pricingService;
        this.bundleService = bundleService;
        this.setForgetService = setForgetService;
        this.clock = clock;
    }

    private static String safe(String s) { return s == null ? "" : s.trim(); }

    /**
     * Existing qualifying prepaid dog-days for one
     * Monday-Sunday week.
     *
     * After Hours and non-prepaid bookings are excluded.
     */
    private int existingPrepayDogDays(
            User customer, LocalDate date) {

        LocalDate ws = pricingService.weekStartMonday(date);
        LocalDate we = pricingService.weekEndSunday(date);

        List<Booking> bookings = bookingRepository
                .findByCustomerAndServiceTypeContainingIgnoreCaseAndDateBetweenAndStatusNotIgnoreCase(
                        customer, "daycare", ws, we, "CANCELED"
                );

        return PricingRules.weeklyPrepayDogDays(bookings);
    }

    private void prepareBookingPage(User customer,
                                    Model model,
                                    String successMessage,
                                    String errorMessage) {

        var all = bookingRepository.findByCustomer(customer);
        // Show only CURRENT week (Mon–Sun) and future on the customer page
        LocalDate visibleFrom = pricingService.weekStartMonday(LocalDate.now(clock));
        var allVisible = all.stream()
                .filter(b -> b.getDate() == null || !b.getDate().isBefore(visibleFrom))
                .collect(Collectors.toList());
        // Customer-facing booking totals:
        // unpaid bookings use live pricing;
        // paid bookings use their finalized amounts.
        Map<Long, BigDecimal> bookingTotals = new HashMap<>();

        for (Booking b : allVisible) {
            if (b.getId() == null ||
                    "CANCELED".equalsIgnoreCase(b.getStatus())) {
                continue;
            }

            bookingTotals.put(
                    b.getId(),
                    pricingService.finalTotalFor(b)
            );
        }

        model.addAttribute("bookingTotals", bookingTotals);
        Map<Long, BigDecimal> boardingServiceTotals = new HashMap<>();

        for (Booking b : allVisible) {
            if (b.getId() == null
                    || "CANCELED".equalsIgnoreCase(b.getStatus())
                    || b.getServiceType() == null
                    || !b.getServiceType().toLowerCase().contains("boarding")) {
                continue;
            }

            boardingServiceTotals.put(
                    b.getId(),
                    pricingService.boardingServiceTotalFor(b)
            );
        }

        model.addAttribute("boardingServiceTotals", boardingServiceTotals);

// Build a date -> service label map for non-canceled bookings in that window
        Map<LocalDate, String> bookedByDate = allVisible.stream()
                .filter(b -> b.getDate() != null)
                .filter(b -> {
                    Object st = b.getStatus();
                    return st == null || !"CANCELED".equalsIgnoreCase(String.valueOf(st));
                })
                .collect(Collectors.groupingBy(
                        Booking::getDate,
                        LinkedHashMap::new,
                        Collectors.mapping(
                                b -> safe(b.getServiceType()),
                                Collectors.toCollection(LinkedHashSet::new)
                        )
                ))
                .entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> {
                            var services = e.getValue().stream()
                                    .filter(s -> s != null && !s.isBlank())
                                    .toList();
                            if (services.isEmpty()) return "Booked";
                            if (services.size() == 1) return services.get(0);
                            return "Multiple";
                        },
                        (a, b) -> a,
                        LinkedHashMap::new
                ));

        model.addAttribute("bookedByDate", bookedByDate);
        // Compact service labels for the monthly calendar
        Map<LocalDate, String> serviceLabelsByDate = new HashMap<>();

        bookedByDate.forEach((date, service) -> {

            String label = switch (safe(service)) {
                case "Daycare (6 AM - 3 PM)" -> "(6-3)";
                case "Daycare (6 AM - 8 PM)" -> "(6-8)";
                case "Daycare After Hours (6 AM - 11 PM)" -> "(6-11)";
                case "Boarding" -> "Boarding";
                case "Multiple" -> "Multiple";
                default -> "Service";
            };

            serviceLabelsByDate.put(date, label);
        });

        model.addAttribute("serviceLabelsByDate", serviceLabelsByDate);
        // Existing reservations for the monthly calendar.
        Map<LocalDate, List<Booking>> activeBookingsByDate = allVisible.stream()
                .filter(b -> b.getDate() != null)
                .filter(b -> !"CANCELED".equalsIgnoreCase(b.getStatus()))
                .collect(Collectors.groupingBy(
                        Booking::getDate,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        Map<Long, Boolean> calendarCanCancelById = new HashMap<>();

        for (List<Booking> dailyBookings : activeBookingsByDate.values()) {
            for (Booking b : dailyBookings) {
                if (b.getId() == null) continue;

                boolean canCancel =
                        "APPROVED".equalsIgnoreCase(b.getStatus())
                                && cancelPolicyService.canCustomerCancel(b, clock);

                calendarCanCancelById.put(b.getId(), canCancel);
            }
        }

        model.addAttribute("activeBookingsByDate", activeBookingsByDate);
        model.addAttribute("calendarCanCancelById", calendarCanCancelById);
        // ==========================================
// Monthly Calendar - Boarding Pickup Dates
// ==========================================

// Use all active boarding reservations, including
// previous dates, to correctly identify pickup days.
        Set<LocalDate> boardingDates = all.stream()
                .filter(b -> b.getDate() != null)
                .filter(b -> !"CANCELED".equalsIgnoreCase(b.getStatus()))
                .filter(b -> BookingLimitService.isBoarding(
                        b.getServiceType()))
                .map(Booking::getDate)
                .collect(Collectors.toSet());

        Set<LocalDate> pickupDates = boardingDates.stream()
                .map(d -> d.plusDays(1))
                .filter(d -> !boardingDates.contains(d))
                .collect(Collectors.toSet());

        model.addAttribute("pickupDates", pickupDates);

        Comparator<Booking> sortByDateThenTime =
                Comparator.comparing(Booking::getDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Booking::getTime, Comparator.nullsLast(Comparator.naturalOrder()));

        var daycare = allVisible.stream()
                .filter(b -> b.getServiceType() != null && b.getServiceType().toLowerCase().contains("daycare"))
                .sorted(sortByDateThenTime)
                .toList();

        var boarding = allVisible.stream()
                .filter(b -> b.getServiceType() != null && b.getServiceType().toLowerCase().contains("boarding"))
                .sorted(sortByDateThenTime)
                .toList();

        var daycareShort = daycare.stream()
                .filter(b -> "Daycare (6 AM - 3 PM)".equalsIgnoreCase(safe(b.getServiceType())))
                .toList();

        var daycareLong = daycare.stream()
                .filter(b -> "Daycare (6 AM - 8 PM)".equalsIgnoreCase(safe(b.getServiceType())))
                .toList();

        var daycareAfterHours = daycare.stream()
                .filter(b -> "Daycare After Hours (6 AM - 11 PM)".equalsIgnoreCase(safe(b.getServiceType())))
                .toList();

        var files = fileRepository.findByUserIdOrderByCreatedAtDesc(customer.getId());
        model.addAttribute("files", files);

        model.addAttribute("bookings", allVisible);
        model.addAttribute("bookingsDaycare", daycare);
        model.addAttribute("bookingsBoarding", boarding);
        model.addAttribute("bookingsDaycareShort", daycareShort);
        model.addAttribute("bookingsDaycareLong", daycareLong);
        model.addAttribute("bookingsDaycareAfterHours", daycareAfterHours);
        model.addAttribute("today", LocalDate.now(clock));

        model.addAttribute("services", List.of(
                "Daycare (6 AM - 3 PM)",
                "Daycare (6 AM - 8 PM)",
                "Daycare After Hours (6 AM - 11 PM)",
                "Boarding"
        ));
        model.addAttribute("activePage", "booking");

        if (successMessage != null && !successMessage.isBlank()) {
            model.addAttribute("successMessage", successMessage);
        }
        if (errorMessage != null && !errorMessage.isBlank()) {
            model.addAttribute("errorMessage", errorMessage);
        }

        // Permanent weekly banner flags (THIS week: Mon–Sun of today)
        LocalDate selected = LocalDate.now(clock);
        boolean hasWeekPaid = bundleService.hasWeekPaid(customer, selected);
        model.addAttribute("hasWeekPaidThisWeek", hasWeekPaid);
        model.addAttribute("weekStart", pricingService.weekStartMonday(selected));
        model.addAttribute("weekEnd", pricingService.weekEndSunday(selected));

        // === Provisional daycare quotes (always dynamic; no locking) ===
        // For each Mon–Sun week, compute provisional quotes for ALL eligible, opted-in daycare bookings.
        // We INCLUDE paid bookings here so customers still see prices after payment.
        Map<Long, BigDecimal> provisionalQuotes = new HashMap<>();
        var byWeek = daycare.stream()
                .filter(b -> {
                    Object st = b.getStatus();
                    return st == null || !"CANCELED".equalsIgnoreCase(String.valueOf(st));
                })
                .collect(Collectors.groupingBy(b -> pricingService.weekStartMonday(b.getDate())));

        for (var entry : byWeek.entrySet()) {
            var weekBookings = entry.getValue();

            // Eligible daycare for the week (opted-in + advance-eligible)
            var eligible = weekBookings.stream()
                    .filter(b -> PricingRules.isStandardDaycare(
                            b.getServiceType()))
                    .filter(Booking::isWantsAdvancePay)
                    .filter(Booking::isAdvanceEligible)
                    .toList();

            if (eligible.isEmpty()) continue;

            int qualifyingDogDays =
                    PricingRules.weeklyPrepayDogDays(eligible);

            boolean atLeast4 = qualifyingDogDays >= 4;

            // Quote every eligible daycare in that week (paid or not)
            for (var b : eligible) {
                BigDecimal base = pricingService.quoteDaycareAtTier(b, atLeast4);
                int n = (b.getDogCount() != null ? b.getDogCount() : 1);
                provisionalQuotes.put(b.getId(), base.multiply(BigDecimal.valueOf(n)));
            }
        }
        model.addAttribute("provisionalQuotes", provisionalQuotes);
    }

    private Map<Short, Object> buildSetForgetRuleByDay(Object activeSetForgetPlanObj) {
        Map<Short, Object> byDay = new HashMap<>();
        if (activeSetForgetPlanObj instanceof com.dogdaycare.model.SetForgetPlan plan && plan.getRules() != null) {
            plan.getRules().stream()
                    .filter(r -> r != null && r.isActive())
                    .forEach(r -> byDay.put(r.getDayOfWeek(), r));
        }
        return byDay;
    }

    @GetMapping("/week-paid")
    @ResponseBody
    public Map<String, Boolean> isWeekPaid(
            @RequestParam("date")
            @DateTimeFormat(iso = ISO.DATE) LocalDate date,
            Authentication authentication
    ) {
        User customer = userRepository
                .findByUsername(authentication.getName())
                .orElseThrow();

        boolean weekPaid = bundleService.hasWeekPaid(
                customer,
                pricingService.weekStartMonday(date)
        );

        boolean advanceEligible =
                PricingRules.isAdvanceEligible(date, clock);

        boolean canPrepay = !weekPaid && advanceEligible;

        return Map.of(
                "weekPaid", weekPaid,
                "advanceEligible", canPrepay
        );
    }

    @GetMapping
    public String bookingPage(Authentication authentication, Model model,
                              @RequestParam(value = "month", required = false) String monthIso,
                              @ModelAttribute("successMessage") String successMessage,
                              @ModelAttribute("errorMessage") String errorMessage) {
        User customer = userRepository.findByUsername(authentication.getName()).orElseThrow();
        setForgetService.generateBookingsForActivePlan(customer);

        var activeSetForgetPlan = setForgetService.getActivePlan(customer);
        model.addAttribute("setForgetPlan", activeSetForgetPlan);
        model.addAttribute("hasSetForgetPlan", activeSetForgetPlan != null);

        model.addAttribute("setForgetRuleByDay", buildSetForgetRuleByDay(activeSetForgetPlan));
        model.addAttribute("setForgetDays", List.of(
                Map.of("value", (short) 1, "label", "Monday"),
                Map.of("value", (short) 2, "label", "Tuesday"),
                Map.of("value", (short) 3, "label", "Wednesday"),
                Map.of("value", (short) 4, "label", "Thursday"),
                Map.of("value", (short) 5, "label", "Friday"),
                Map.of("value", (short) 6, "label", "Saturday"),
                Map.of("value", (short) 7, "label", "Sunday")
        ));

        model.addAttribute("setForgetServices", List.of(
                "Daycare (6 AM - 3 PM)",
                "Daycare (6 AM - 8 PM)",
                "Daycare After Hours (6 AM - 11 PM)"
        ));

        // --- Base grouping you already show (bookings lists, files, etc.) ---
        prepareBookingPage(customer, model,
                (successMessage != null && !successMessage.isBlank()) ? successMessage : null,
                (errorMessage != null && !errorMessage.isBlank()) ? errorMessage : null);

        // Drop-off times (filter by service type on the frontend)
        List<String> dropoffTimes = List.of(
                "06:00", "06:30",
                "07:00", "07:30",
                "08:00", "08:30",
                "09:00", "09:30",
                "10:00", "10:30",
                "11:00", "11:30",
                "12:00", "12:30",
                "13:00", "13:30",
                "14:00", "14:30",
                "15:00", "15:30",
                "16:00", "16:30",
                "17:00", "17:30",
                "18:00", "18:30",
                "19:00", "19:30"
        );

        model.addAttribute("dropoffTimes", dropoffTimes);

        model.addAttribute("hasWeekPaidThisWeek",
                bundleService.hasWeekPaid(customer, LocalDate.now(clock)));
        model.addAttribute("today", LocalDate.now(clock));

        // ==========================================
        // Monthly Customer Booking Calendar
        // ==========================================

        // Default to the current month.
        java.time.YearMonth displayMonth =
                java.time.YearMonth.from(LocalDate.now(clock));

        // Allow navigation to another month.
        if (monthIso != null && !monthIso.isBlank()) {
            try {
                displayMonth = java.time.YearMonth.parse(monthIso);
            } catch (Exception ex) {
                // Invalid month: display the current month.
            }
        }

        // First day of the selected month.
        LocalDate firstDay = displayMonth.atDay(1);

        // Start the calendar on Monday.
        // Include days from the previous month when necessary.
        LocalDate calendarStart =
                pricingService.weekStartMonday(firstDay);

        // Generate six complete calendar weeks (42 dates).
        List<LocalDate> monthDays = IntStream.range(0, 42)
                .mapToObj(calendarStart::plusDays)
                .toList();

        // Values for Thymeleaf.
        model.addAttribute("displayMonth", displayMonth);
        model.addAttribute("monthDays", monthDays);
        model.addAttribute("prevMonth", displayMonth.minusMonths(1));
        model.addAttribute("nextMonth", displayMonth.plusMonths(1));

        return "booking";
    }

    private boolean isPickupDayOfBoarding(User customer, LocalDate day) {
        if (customer == null || day == null) return false;

        // "Pickup day" means: customer had Boarding yesterday, but does NOT have Boarding today.
        LocalDate prev = day.minusDays(1);

        boolean hadBoardingYesterday = !bookingRepository
                .findByCustomerAndServiceTypeContainingIgnoreCaseAndDateAndStatusNotIgnoreCase(
                        customer, "boarding", prev, "CANCELED"
                )
                .isEmpty();

        boolean hasBoardingToday = !bookingRepository
                .findByCustomerAndServiceTypeContainingIgnoreCaseAndDateAndStatusNotIgnoreCase(
                        customer, "boarding", day, "CANCELED"
                )
                .isEmpty();

        return hadBoardingYesterday && !hasBoardingToday;
    }
    /**
     * Determines whether a daycare service is prohibited
     * on the customer's boarding pickup date.
     *
     * Allowed services are defined in PricingRules.
     */
    private boolean isPickupDayServiceBlocked(
            User customer,
            LocalDate date,
            String serviceType) {

        boolean daycareService =
                PricingRules.isStandardDaycare(serviceType)
                        || PricingRules.isAfterHours(serviceType);

        if (!daycareService) {
            return false;
        }

        return isPickupDayOfBoarding(customer, date)
                && !PricingRules.canBookOnPickupDay(serviceType);
    }

    @GetMapping("/quote")
    @ResponseBody
    public Map<String, Object> quote(
            Authentication authentication,
            @RequestParam String serviceType,
            @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate date,
            @RequestParam(required = false) String time,
            @RequestParam(name = "wantsAdvancePay", defaultValue = "false") boolean wantsAdvancePay,
            @RequestParam(name = "dogCount", defaultValue = "1") Integer dogCount,
            @RequestParam(name = "boardingNights", defaultValue = "1") Integer boardingNights,
            @RequestParam(name = "multiDay", defaultValue = "false") boolean multiDay,
            @RequestParam(name = "selectedDates", required = false) List<String> selectedDates
    ) {
        User customer = userRepository.findByUsername(authentication.getName()).orElseThrow();

        // Clamp dogCount to [1..5]
        if (dogCount == null) dogCount = 1;
        dogCount = Math.max(1, Math.min(5, dogCount));

        // Clamp nights to [1..30]
        if (boardingNights == null) boardingNights = 1;
        boardingNights = Math.max(1, Math.min(30, boardingNights));

        // Parse time (optional)
        LocalTime localTime = null;
        if (time != null && !time.isBlank()) {
            localTime = LocalTime.parse(time);
        }

        boolean isDaycare = serviceType != null && serviceType.toLowerCase().contains("daycare");
        boolean isBoarding = serviceType != null && serviceType.toLowerCase().contains("boarding");
        boolean isAfterHours = serviceType != null && serviceType.toLowerCase().contains("after hours");
        // Prevent quoting prohibited pickup-day services.
        if (isPickupDayServiceBlocked(
                customer, date, serviceType)) {

            return Map.of(
                    "amount", "0.00",
                    "currency", "USD",
                    "advanceEligible", false,
                    "wantsAdvancePayApplied", false,
                    "weekAlreadyPaid", false,
                    "note", "After Hours cannot be booked on a boarding pickup day."
            );
        }

        boolean advanceEligible =
                PricingRules.isStandardDaycare(serviceType)
                        && PricingRules.isAdvanceEligible(date, clock);

        if (isAfterHours) {
            LinkedHashSet<LocalDate> quotedDates = new LinkedHashSet<>();
            if (multiDay && selectedDates != null && !selectedDates.isEmpty()) {
                for (String raw : selectedDates) {
                    try {
                        LocalDate selected = LocalDate.parse(raw);
                        if (isPickupDayServiceBlocked(customer, selected, serviceType)) {
                            return Map.of("amount", "0.00", "currency", "USD",
                                    "advanceEligible", false, "wantsAdvancePayApplied", false,
                                    "weekAlreadyPaid", false,
                                    "note", "After Hours cannot be booked on a boarding pickup day: " + selected);
                        }
                        quotedDates.add(selected);
                    } catch (Exception e) {
                        return Map.of("amount", "0.00", "currency", "USD",
                                "advanceEligible", false, "wantsAdvancePayApplied", false,
                                "weekAlreadyPaid", false, "note", "Invalid selectedDates value.");
                    }
                }
            }
            if (quotedDates.isEmpty()) {
                quotedDates.add(date);
            }

            int dayCount = quotedDates.size();

            BigDecimal dayTotal = PricingRules.AFTER_HOURS
                    .multiply(BigDecimal.valueOf(dogCount))
                    .setScale(2, RoundingMode.HALF_UP);

            Map<String, String> pricesByDate = new LinkedHashMap<>();

            for (LocalDate d : quotedDates) {
                pricesByDate.put(
                        d.toString(),
                        dayTotal.toPlainString()
                );
            }

            BigDecimal total = dayTotal
                    .multiply(BigDecimal.valueOf(dayCount));
            return Map.of(
                    "amount", total.toPlainString(),
                    "currency", "USD",
                    "advanceEligible", false,
                    "wantsAdvancePayApplied", false,
                    "weekAlreadyPaid", false,
                    "pricesByDate", pricesByDate,
                    "note", "Daycare After Hours flat rate × " + dogCount
            );
        }

        boolean weekAlreadyPaid = bundleService.hasWeekPaid(customer, pricingService.weekStartMonday(date));
        boolean wantsAdvancePayFinal = isDaycare && advanceEligible && wantsAdvancePay && !weekAlreadyPaid;

        BigDecimal amount;
        String note;

        if (isDaycare) {
            // -------------------- MULTI-DAY DAYCARE QUOTE (no save) --------------------
            boolean wantsMultiDayQuote = multiDay
                    && !isAfterHours
                    && !isBoarding
                    && selectedDates != null
                    && !selectedDates.isEmpty();

            if (wantsMultiDayQuote) {

                // Parse + dedupe + keep order
                LinkedHashSet<LocalDate> dates = new LinkedHashSet<>();
                for (String ds : selectedDates) {
                    if (ds == null || ds.isBlank()) continue;
                    try {
                        dates.add(LocalDate.parse(ds.trim()));
                    } catch (Exception ex) {
                        return Map.of(
                                "amount", "0.00",
                                "currency", "USD",
                                "advanceEligible", false,
                                "wantsAdvancePayApplied", false,
                                "weekAlreadyPaid", false,
                                "note", "Invalid selectedDates value."
                        );
                    }
                }

                if (dates.isEmpty()) {
                    return Map.of(
                            "amount", "0.00",
                            "currency", "USD",
                            "advanceEligible", false,
                            "wantsAdvancePayApplied", false,
                            "weekAlreadyPaid", false,
                            "note", "No dates selected."
                    );
                }

                // time in quote endpoint may be null; use "06:00" fallback if missing
                LocalTime quoteTime;
                try {
                    quoteTime = (time == null || time.isBlank()) ? LocalTime.of(6, 0) : LocalTime.parse(time);
                } catch (Exception ex) {
                    quoteTime = LocalTime.of(6, 0);
                }

                // Compute per-date advance eligibility and per-week paid state
                Map<LocalDate, Boolean> advEligibleByDate = new HashMap<>();
                Map<LocalDate, Boolean> weekAlreadyPaidByWeekStart = new HashMap<>();

                for (LocalDate d : dates) {
                    if (isPickupDayServiceBlocked(
                            customer, d, serviceType)) {

                        return Map.of(
                                "amount", "0.00",
                                "currency", "USD",
                                "advanceEligible", false,
                                "wantsAdvancePayApplied", false,
                                "weekAlreadyPaid", false,
                                "note", "Selected service unavailable on pickup day: " + d
                        );
                    }

                    boolean advEligible =
                            PricingRules.isAdvanceEligible(d, clock);

                    advEligibleByDate.put(d, advEligible);

                    LocalDate ws = pricingService.weekStartMonday(d);

                    weekAlreadyPaidByWeekStart.putIfAbsent(
                            ws,
                            bundleService.hasWeekPaid(customer, ws)
                    );
                }

                // Group selected dates by week start
                Map<LocalDate, List<LocalDate>> datesByWeek = dates.stream()
                        .collect(Collectors.groupingBy(
                                pricingService::weekStartMonday,
                                LinkedHashMap::new,
                                Collectors.toList()
                        ));

                // Existing eligible count per week from DB (same as your POST logic)
                Map<LocalDate, Long> existingEligibleCountByWeek = new HashMap<>();
                for (var e : datesByWeek.entrySet()) {
                    LocalDate ws = e.getKey();
                    LocalDate we = pricingService.weekEndSunday(ws);

                    long existingEligible =
                            existingPrepayDogDays(customer, ws);

                    existingEligibleCountByWeek.put(ws, existingEligible);
                }

                BigDecimal grandTotal = BigDecimal.ZERO;
                Map<String, String> pricesByDate = new LinkedHashMap<>();

                for (var e : datesByWeek.entrySet()) {
                    LocalDate ws = e.getKey();
                    boolean weekPaid = weekAlreadyPaidByWeekStart.getOrDefault(ws, false);

                    long selectedEligibleInWeek =
                            e.getValue().stream()
                                    .filter(d -> advEligibleByDate
                                            .getOrDefault(d, false))
                                    .filter(d -> wantsAdvancePay && !weekPaid)
                                    .count() * dogCount;

                    long existingEligible = existingEligibleCountByWeek.getOrDefault(ws, 0L);

                    boolean atLeast4ForWeek = (existingEligible + selectedEligibleInWeek) >= 4;

                    for (LocalDate d : e.getValue()) {
                        boolean advEligible = advEligibleByDate.getOrDefault(d, false);
                        boolean wantsAdvancePayFinalForDay = advEligible && wantsAdvancePay && !weekPaid;

                        BigDecimal perDog;
                        if (!wantsAdvancePayFinalForDay) {
                            perDog = pricingService.previewDaycarePrice(customer, d, serviceType, advEligible, false);
                        } else {
                            Booking temp = new Booking();
                            temp.setServiceType(serviceType);
                            perDog = pricingService.quoteDaycareAtTier(temp, atLeast4ForWeek);
                        }

                        BigDecimal dayTotal = perDog.multiply(BigDecimal.valueOf(dogCount))
                                .setScale(2, RoundingMode.HALF_UP);

                        // Store the calculated total for this selected date.
                        pricesByDate.put(
                                d.toString(),
                                dayTotal.toPlainString()
                        );

                        grandTotal = grandTotal.add(dayTotal);
                    }
                }

                grandTotal = grandTotal.setScale(2, RoundingMode.HALF_UP);

                return Map.of(
                        "amount", grandTotal.toPlainString(),
                        "currency", "USD",
                        "advanceEligible", true,
                        "wantsAdvancePayApplied", wantsAdvancePay,
                        "weekAlreadyPaid", false,
                        "pricesByDate", pricesByDate,
                        "note", "Multi-day daycare quote (" + dates.size() + " day(s))"
                );
            }
            if (wantsAdvancePayFinal) {
                int projectedDogDays =
                        existingPrepayDogDays(customer, date)
                                + dogCount;

                Booking temp = new Booking();
                temp.setServiceType(serviceType);

                amount = pricingService.quoteDaycareAtTier(
                        temp, projectedDogDays >= 4
                );
            } else {
                amount = pricingService.previewDaycarePrice(
                        customer,
                        date,
                        serviceType,
                        advanceEligible,
                        false
                );
            }
            note = wantsAdvancePayFinal
                    ? "Daycare prepay preview"
                    : (advanceEligible ? "Daycare immediate preview" : "Daycare (not prepay-eligible)");

            var total = amount.multiply(BigDecimal.valueOf(dogCount)).setScale(2, RoundingMode.HALF_UP);

            return Map.of(
                    "amount", total.toString(),
                    "currency", "USD",
                    "advanceEligible", advanceEligible,
                    "wantsAdvancePayApplied", wantsAdvancePayFinal,
                    "weekAlreadyPaid", weekAlreadyPaid,
                    "note", note
            );
        }

        if (isBoarding) {

            BigDecimal serviceTotal =
                    pricingService.previewBoardingServicePrice(
                            customer,
                            date,
                            boardingNights,
                            dogCount
                    );

            note = "Boarding service price for "
                    + boardingNights + " night(s) and "
                    + dogCount + " dog(s). ";

            return Map.of(
                    "amount", serviceTotal.toPlainString(),
                    "currency", "USD",
                    "advanceEligible", false,
                    "wantsAdvancePayApplied", false,
                    "weekAlreadyPaid", false,
                    "note", note
            );
        }

        return Map.of(
                "amount", "0.00",
                "currency", "USD",
                "advanceEligible", false,
                "wantsAdvancePayApplied", false,
                "weekAlreadyPaid", false,
                "note", "Unknown service."
        );
    }

    @PostMapping
    public String createBooking(Authentication authentication,
                                @RequestParam String serviceType,
                                @RequestParam String date,
                                @RequestParam String time,
                                @RequestParam(name = "dogCount", defaultValue = "1") Integer dogCount,
                                @RequestParam(name = "wantsAdvancePay", required = false, defaultValue = "false") boolean wantsAdvancePay,
                                @RequestParam(name = "boardingNights", defaultValue = "1") Integer boardingNights,
                                @RequestParam(name = "multiDay", defaultValue = "false") boolean multiDay,
                                @RequestParam(name = "selectedDates", required = false) List<String> selectedDates,
                                @RequestParam(name = "selectedTimes", required = false) List<String> selectedTimes,
                                @RequestParam(name = "month", required = false) String month,
                                RedirectAttributes redirectAttributes) {

        // Preserve the displayed calendar month after booking submission.
        if (month != null && !month.isBlank()) {
            try {
                java.time.YearMonth displayedMonth =
                        java.time.YearMonth.parse(month);

                redirectAttributes.addAttribute(
                        "month", displayedMonth.toString());
            } catch (java.time.format.DateTimeParseException ex) {
                // Invalid month: retain the existing default behavior.
            }
        }

        // --- HARD BLOCK: no bookings for past *days* ---
        final LocalDate requestedDate;
        try {
            requestedDate = LocalDate.parse(date); // expects yyyy-MM-dd
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("errorMessage", "Invalid date.");
            return "redirect:/booking";
        }

        final LocalDate today = LocalDate.now(clock);
        if (requestedDate.isBefore(today)) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    "You can’t book a previous day. Please choose today or a future date."
            );
            return "redirect:/booking";
        }

        final User customer = userRepository.findByUsername(authentication.getName()).orElseThrow();

        if (dogCount == null) dogCount = 1;
        dogCount = Math.max(1, Math.min(5, dogCount));

        final LocalTime localTime;
        try {
            localTime = LocalTime.parse(time); // expects HH:mm
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("errorMessage", "Invalid time.");
            return "redirect:/booking";
        }

        // Apply the shared boarding pickup-day policy.
        if (isPickupDayServiceBlocked(
                customer, requestedDate, serviceType)) {

            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    "After Hours cannot be booked on a boarding " +
                            "pickup day. Please choose Daycare (6 AM - 3 PM) " +
                            "or Daycare (6 AM - 8 PM)."
            );

            return "redirect:/booking";
        }

        // Prevent double-booking on the same calendar day (any service)
        var sameDay = bookingRepository.findByCustomerAndDate(customer, requestedDate);
        boolean hasAnyServiceSameDay = sameDay.stream()
                .anyMatch(b -> !"CANCELED".equalsIgnoreCase(b.getStatus()));
        if (hasAnyServiceSameDay) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    "You have already booked a service for this day."
            );
            return "redirect:/booking";
        }

        // Capacity check
        boolean canBook = bookingLimitService.canCustomerBook(requestedDate, serviceType, dogCount);
        if (!canBook) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    "We’re full for this day. Please try a different date. " +
                            "If this is an emergency, please contact the business at (XXX) XXX-XXXX."
            );
            return "redirect:/booking";
        }

        // Flags
        boolean isDaycareFlag  = serviceType != null && serviceType.toLowerCase().contains("daycare");
        boolean isAfterHours   = serviceType != null && serviceType.toLowerCase().contains("after hours");
        boolean isBoardingFlag = serviceType != null && serviceType.toLowerCase().contains("boarding");

        // Standard daycare prepay cutoff: before 2 AM
        // on the service date.
        boolean advanceEligible =
                PricingRules.isStandardDaycare(serviceType)
                        && PricingRules.isAdvanceEligible(
                        requestedDate, clock
                );

        // Block prepay if customer week already paid
        LocalDate weekStart = pricingService.weekStartMonday(requestedDate);
        boolean weekAlreadyPaid = bundleService.hasWeekPaid(customer, weekStart);

        boolean wantsAdvancePayFinal =
                !isAfterHours && isDaycareFlag && advanceEligible && wantsAdvancePay && !weekAlreadyPaid;

        // -------------------- BOARDING: create a multi-night stay --------------------
        if (isBoardingFlag) {

            if (boardingNights == null) boardingNights = 1;
            boardingNights = Math.max(1, Math.min(30, boardingNights));

            // 1) Validate each night: no past day, no same-day booking, capacity ok
            for (int i = 0; i < boardingNights; i++) {
                LocalDate d = requestedDate.plusDays(i);

                if (d.isBefore(today)) {
                    redirectAttributes.addFlashAttribute("errorMessage", "You can’t book a previous day.");
                    return "redirect:/booking";
                }

                var same = bookingRepository.findByCustomerAndDate(customer, d);
                boolean hasAny = same.stream().anyMatch(b -> !"CANCELED".equalsIgnoreCase(b.getStatus()));
                if (hasAny) {
                    redirectAttributes.addFlashAttribute(
                            "errorMessage",
                            "You have already booked a service for " + d + "."
                    );
                    return "redirect:/booking";
                }

                boolean ok = bookingLimitService.canCustomerBook(d, serviceType, dogCount);
                if (!ok) {
                    redirectAttributes.addFlashAttribute(
                            "errorMessage",
                            "We’re full for " + d + ". Please try a different date. " +
                                    "If this is an emergency, please contact the business at (XXX) XXX-XXXX."
                    );
                    return "redirect:/booking";
                }
            }

            // 2) Create all nights first (quotedRateAtLock null) so next-day boarding checks work
            List<Booking> created = new ArrayList<>();

            for (int i = 0; i < boardingNights; i++) {
                LocalDate d = requestedDate.plusDays(i);

                Booking booking = new Booking();
                booking.setCustomer(customer);
                booking.setServiceType(serviceType); // "Boarding"
                booking.setDate(d);
                booking.setTime(localTime);
                booking.setStatus("APPROVED");
                booking.setDogCount(dogCount);

                booking.setCreatedAt(LocalDateTime.now(clock));
                booking.setAdvanceEligible(false);
                booking.setWantsAdvancePay(false);

                booking.setQuotedRateAtLock(null);

                created.add(booking);
            }

            bookingRepository.saveAll(created);

            // 3) Now compute final prices using existing boarding logic (only last night gets pickup fee once)
            for (Booking b : created) {
                BigDecimal perDog = pricingService.priceFor(b);
                BigDecimal total = perDog.multiply(BigDecimal.valueOf(dogCount))
                        .setScale(2, RoundingMode.HALF_UP);
                b.setQuotedRateAtLock(total);
            }

            bookingRepository.saveAll(created);

            redirectAttributes.addFlashAttribute("successMessage", "Boarding stay submitted successfully!");
            return "redirect:/booking";
        }

        // -------------------- DAYCARE MULTI-DAY: create multiple dates in one submit --------------------
        boolean isMultiDayDaycare = multiDay
                && isDaycareFlag
                && !isBoardingFlag
                && selectedDates != null
                && !selectedDates.isEmpty();

        if (isMultiDayDaycare) {

            // Associate each selected date with its own drop-off time. Legacy callers
            // that send no selectedTimes retain their existing shared "time" behavior.
            LinkedHashSet<LocalDate> dates = new LinkedHashSet<>();
            Map<LocalDate, LocalTime> dateTimesByDate = new LinkedHashMap<>();
            if (selectedTimes != null && selectedTimes.size() != selectedDates.size()) {
                redirectAttributes.addFlashAttribute("errorMessage", "Dates and drop-off times do not match.");
                return "redirect:/booking";
            }
            for (int i = 0; i < selectedDates.size(); i++) {
                String ds = selectedDates.get(i);
                if (ds == null || ds.isBlank()) continue;
                try {
                    LocalDate selected = LocalDate.parse(ds.trim());
                    LocalTime selectedTime = selectedTimes == null ? localTime :
                            LocalTime.parse(selectedTimes.get(i));
                    if (!dates.add(selected)) {
                        redirectAttributes.addFlashAttribute("errorMessage", "Duplicate dates are not allowed.");
                        return "redirect:/booking";
                    }
                    dateTimesByDate.put(selected, selectedTime);
                } catch (Exception ex) {
                    redirectAttributes.addFlashAttribute("errorMessage", "A selected date or time was invalid.");
                    return "redirect:/booking";
                }
            }

            if (dates.isEmpty()) {
                redirectAttributes.addFlashAttribute("errorMessage", "Please select at least one date.");
                return "redirect:/booking";
            }
            if (!dates.contains(requestedDate)) {
                redirectAttributes.addFlashAttribute("errorMessage", "The first booking date must be included in selected dates.");
                return "redirect:/booking";
            }

            // Validate each date BEFORE saving anything
            for (LocalDate d : dates) {
                if (d.isBefore(today)) {
                    redirectAttributes.addFlashAttribute("errorMessage", "You can’t book a previous day.");
                    return "redirect:/booking";
                }

                // Apply pickup-day policy to every selected date.
                if (isPickupDayServiceBlocked(
                        customer, d, serviceType)) {

                    redirectAttributes.addFlashAttribute(
                            "errorMessage",
                            "The selected service cannot be booked " +
                                    "on boarding pickup day: " + d + "."
                    );

                    return "redirect:/booking";
                }

                // Prevent double-booking on that calendar day (any service)
                var same = bookingRepository.findByCustomerAndDate(customer, d);
                boolean hasAny = same.stream().anyMatch(b -> !"CANCELED".equalsIgnoreCase(b.getStatus()));
                if (hasAny) {
                    redirectAttributes.addFlashAttribute(
                            "errorMessage",
                            "You have already booked a service for " + d + "."
                    );
                    return "redirect:/booking";
                }

                // Capacity check per selected date
                boolean ok = bookingLimitService.canCustomerBook(d, serviceType, dogCount);
                if (!ok) {
                    redirectAttributes.addFlashAttribute(
                            "errorMessage",
                            "We’re full for " + d + ". Please remove that day or choose different dates. " +
                                    "If this is an emergency, please contact the business at (XXX) XXX-XXXX."
                    );
                    return "redirect:/booking";
                }
            }

            // --- Compute advance eligibility per date, then compute tier per week INCLUDING the selected dates ---
            Map<LocalDate, Boolean> advEligibleByDate = new HashMap<>();
            Map<LocalDate, Boolean> weekAlreadyPaidByWeekStart = new HashMap<>();

            for (LocalDate d : dates) {
                boolean advEligible = PricingRules.isStandardDaycare(serviceType)
                        && PricingRules.isAdvanceEligible(d, clock);

                advEligibleByDate.put(d, advEligible);

                LocalDate ws =
                        pricingService.weekStartMonday(d);

                weekAlreadyPaidByWeekStart.putIfAbsent(
                        ws,
                        bundleService.hasWeekPaid(customer, ws)
                );
            }

            // Group selected dates by week start
            Map<LocalDate, List<LocalDate>> datesByWeek = dates.stream()
                    .collect(Collectors.groupingBy(
                            pricingService::weekStartMonday,
                            LinkedHashMap::new,
                            Collectors.toList()
                    ));

            // For each week, compute existing eligible count (wantsAdvancePay && advanceEligible) from DB
            Map<LocalDate, Long> existingEligibleCountByWeek = new HashMap<>();
            for (var e : datesByWeek.entrySet()) {
                LocalDate ws = e.getKey();
                LocalDate we = pricingService.weekEndSunday(ws);

                long existingEligible =
                        existingPrepayDogDays(customer, ws);

                existingEligibleCountByWeek.put(ws, existingEligible);
            }

            // Build bookings and lock prices
            List<Booking> created = new ArrayList<>();

            for (var e : datesByWeek.entrySet()) {
                LocalDate ws = e.getKey();
                boolean weekPaid = weekAlreadyPaidByWeekStart.getOrDefault(ws, false);

                // Among SELECTED dates in this week, how many are eligible AND requested wantsAdvancePay?
                long selectedEligibleInWeek =
                        e.getValue().stream()
                                .filter(d -> advEligibleByDate
                                        .getOrDefault(d, false))
                                .filter(d -> wantsAdvancePay && !weekPaid)
                                .count() * dogCount;

                long existingEligible = existingEligibleCountByWeek.getOrDefault(ws, 0L);

                // If qualifies, tier is based on (existing eligible + all selected eligible in this week)
                boolean atLeast4ForWeek = (existingEligible + selectedEligibleInWeek) >= 4;

                for (LocalDate d : e.getValue()) {
                    boolean advEligible = advEligibleByDate.getOrDefault(d, false);
                    boolean wantsAdvancePayFinalForDay = advEligible && wantsAdvancePay && !weekPaid;

                    Booking booking = new Booking();
                    booking.setCustomer(customer);
                    booking.setServiceType(serviceType);
                    booking.setDate(d);
                    booking.setTime(dateTimesByDate.get(d));
                    booking.setStatus("APPROVED");
                    booking.setDogCount(dogCount);

                    booking.setCreatedAt(LocalDateTime.now(clock));
                    booking.setAdvanceEligible(advEligible);
                    booking.setWantsAdvancePay(wantsAdvancePayFinalForDay);

                    BigDecimal perDogBase;

                    // If not qualifying for prepay, use immediate bands (your PricingService logic)
                    if (isAfterHours) {
                        perDogBase = PricingRules.AFTER_HOURS;
                    } else if (!wantsAdvancePayFinalForDay) {
                        perDogBase = pricingService.previewDaycarePrice(customer, d, serviceType, advEligible, false);
                    } else {
                        Booking temp = new Booking();
                        temp.setServiceType(serviceType);
                        perDogBase = pricingService.quoteDaycareAtTier(temp, atLeast4ForWeek);
                    }

                    BigDecimal total = perDogBase.multiply(BigDecimal.valueOf(dogCount))
                            .setScale(2, RoundingMode.HALF_UP);

                    booking.setQuotedRateAtLock(total);
                    created.add(booking);
                }
            }

            bookingRepository.saveAll(created);

            // quotedRateAtLock is TOTAL for that booking
            BigDecimal grand = created.stream()
                    .map(b -> b.getQuotedRateAtLock() == null ? BigDecimal.ZERO : b.getQuotedRateAtLock())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);

            boolean anyPrepay = created.stream().anyMatch(Booking::isWantsAdvancePay);

            String msg = "Booked " + created.size() + " daycare day(s)! Total: $" + grand.toPlainString();
            if (anyPrepay) {
                msg += " We’ll contact you to process payment.";
            }

            redirectAttributes.addFlashAttribute("successMessage", msg);
            return "redirect:/booking";
        }

// -------------------- NON-BOARDING: existing single-day behavior --------------------
        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setServiceType(serviceType);
        booking.setDate(requestedDate);
        booking.setTime(localTime);
        booking.setStatus("APPROVED");
        booking.setDogCount(dogCount);

        booking.setCreatedAt(LocalDateTime.now(clock));
        booking.setAdvanceEligible(advanceEligible);
        booking.setWantsAdvancePay(wantsAdvancePayFinal);

// Price lock
        BigDecimal base;
        if (isAfterHours) {
            base = PricingRules.AFTER_HOURS;
        } else if (isDaycareFlag) {
            if (wantsAdvancePayFinal) {
                int projectedDogDays =
                        existingPrepayDogDays(
                                customer, requestedDate
                        ) + dogCount;

                Booking temp = new Booking();
                temp.setServiceType(serviceType);

                base = pricingService.quoteDaycareAtTier(
                        temp, projectedDogDays >= 4
                );
            } else {
                base = pricingService.previewDaycarePrice(
                        customer,
                        requestedDate,
                        serviceType,
                        advanceEligible,
                        false
                );
            }
        } else {
            base = BigDecimal.ZERO;
        }

        BigDecimal total = base.multiply(BigDecimal.valueOf(dogCount))
                .setScale(2, RoundingMode.HALF_UP);
        booking.setQuotedRateAtLock(total);

        bookingRepository.save(booking);

        String msg = "Booking submitted successfully! Total: $" + total.toPlainString();
        if (wantsAdvancePayFinal) {
            msg += " We’ll contact you to process payment.";
        }
        redirectAttributes.addFlashAttribute("successMessage", msg);
        return "redirect:/booking";
    }

    @PostMapping("/set-forget/save")
    public String saveSetForgetPlan(Authentication authentication,
                                    @RequestParam(name = "wantsAdvancePay", defaultValue = "false") boolean wantsAdvancePay,
                                    @RequestParam(name = "dogCount", defaultValue = "1") Integer dogCount,
                                    @RequestParam(name = "durationOption") String durationOption,
                                    @RequestParam(name = "dayOfWeek", required = false) List<Short> dayOfWeek,
                                    @RequestParam(name = "serviceType", required = false) List<String> serviceType,
                                    @RequestParam(name = "dropoffTime", required = false) List<String> dropoffTime,
                                    RedirectAttributes redirectAttributes) {

        User customer = userRepository.findByUsername(authentication.getName()).orElseThrow();

        List<SetForgetRuleRequest> rules = new ArrayList<>();

        if (dayOfWeek != null && serviceType != null && dropoffTime != null) {
            int size = Math.min(dayOfWeek.size(), Math.min(serviceType.size(), dropoffTime.size()));

            for (int i = 0; i < size; i++) {
                Short day = dayOfWeek.get(i);
                String svc = serviceType.get(i);
                String time = dropoffTime.get(i);

                if (day == null || svc == null || svc.isBlank()) {
                    continue;
                }

                SetForgetRuleRequest req = new SetForgetRuleRequest();
                req.setDayOfWeek(day);
                req.setServiceType(svc);
                req.setDropoffTime((time == null || time.isBlank()) ? "06:00" : time);
                rules.add(req);
            }
        }

        if (rules.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Please select at least one day and service for Set & Forget.");
            return "redirect:/booking#pane-setforget";
        }

        try {
            setForgetService.saveOrUpdatePlan(
                    customer,
                    wantsAdvancePay,
                    dogCount,
                    durationOption,
                    rules
            );

            redirectAttributes.addFlashAttribute("successMessage", "Your Set & Forget plan has been saved.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("errorMessage", "Unable to save your Set & Forget plan right now.");
        }

        return "redirect:/booking#pane-setforget";
    }

    @PostMapping("/cancel/{id}")
    @Transactional
    public String cancelBooking(
            @PathVariable Long id,
            Authentication authentication,
            @RequestParam(name = "month", required = false) String month,
            @RequestParam(name = "returnTab", required = false) String returnTab,
            RedirectAttributes redirectAttributes) {

        // Return to the reservation management tab when applicable.
        if ("your".equals(returnTab)) {
            redirectAttributes.addAttribute("view", "your");
        }

        // Preserve the displayed calendar month.
        if (month != null && !month.isBlank()) {
            try {
                java.time.YearMonth displayedMonth =
                        java.time.YearMonth.parse(month);

                redirectAttributes.addAttribute(
                        "month", displayedMonth.toString());

            } catch (java.time.format.DateTimeParseException ex) {
                // Invalid month: retain the default behavior.
            }
        }
        Booking booking = bookingRepository.findById(id).orElse(null);
        if (booking != null && booking.getCustomer() != null
                && booking.getCustomer().getUsername().equals(authentication.getName())) {

            // Enforce 72-hour rule for Boarding (customers only)
            boolean canCancel = cancelPolicyService.canCustomerCancel(booking, clock);
            if (!canCancel) {
                redirectAttributes.addFlashAttribute(
                        "errorMessage",
                        cancelPolicyService.policyMessage(booking)
                );
                return "redirect:/booking";
            }

            setForgetService.addExceptionForBookingIfNeeded(
                    booking, "CUSTOMER_CANCEL"
            );

            booking.setStatus("CANCELED");
            bookingRepository.save(booking);

            redirectAttributes.addFlashAttribute("successMessage", "Your booking has been canceled.");
        }
        return "redirect:/booking";
    }

    @PostMapping("/set-forget/cancel")
    public String cancelSetForgetPlan(Authentication authentication,
                                      RedirectAttributes redirectAttributes) {

        User customer = userRepository.findByUsername(authentication.getName()).orElseThrow();

        try {
            int deleted = setForgetService.cancelPlan(customer);

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    "Your Set & Forget plan was canceled. " + deleted + " future booking(s) were removed."
            );
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    "Unable to cancel your Set & Forget plan right now."
            );
        }

        return "redirect:/booking#pane-setforget";
    }
}