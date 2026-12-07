package com.dogdaycare.service;

import com.dogdaycare.dto.EmergencyCounts;
import com.dogdaycare.model.Booking;
import com.dogdaycare.repository.BookingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BookingLimitService {

    private final BookingRepository bookingRepository;

    // Configurable caps (application.properties)
    @Value("${booking.cap.total:70}")
    private int totalCap;

    @Value("${booking.cap.daycare:40}")
    private int daycareCap;

    @Value("${booking.cap.boarding:20}")
    private int boardingCap;

    @Value("${booking.cap.emergency:10}")
    private int emergencyCap;

    /** Snapshot counts + caps for a given date. */
    public EmergencyCounts snapshot(LocalDate date) {
        List<Booking> bookings = bookingRepository.findByDate(date);

        int daycare = bookings.stream()
                .filter(b -> !isCanceled(b) && isDaycare(b.getServiceType()))
                .mapToInt(b -> b.getDogCount() == null
                        ? 1
                        : Math.max(1, b.getDogCount()))
                .sum();

        int boarding = bookings.stream()
                .filter(b -> !isCanceled(b) && isBoarding(b.getServiceType()))
                .mapToInt(b -> b.getDogCount() == null
                        ? 1
                        : Math.max(1, b.getDogCount()))
                .sum();

        int total = daycare + boarding;

        int normalCap = daycareCap + boardingCap;

        int emergencyUsed = Math.max(
                0,
                Math.min(emergencyCap, total - normalCap)
        );

        return new EmergencyCounts(
                date,
                total,
                daycare,
                boarding,
                emergencyUsed,
                totalCap,
                daycareCap,
                boardingCap,
                emergencyCap
        );
    }

    /** Can a regular customer book this service on this date (without using emergency)? */
    public boolean canCustomerBook(
            LocalDate date,
            String serviceType,
            int requestedDogs) {

        if (date == null || requestedDogs < 1 || requestedDogs > 5) {
            return false;
        }

        EmergencyCounts c = snapshot(date);

        if (c.getTotal() + requestedDogs > c.totalCap()) {
            return false;
        }

        if (isDaycare(serviceType)) {
            return c.getDaycare() + requestedDogs <= c.daycareCap();
        }

        if (isBoarding(serviceType)) {
            return c.getBoarding() + requestedDogs <= c.boardingCap();
        }

        return false;
    }

    /** Should an admin booking use an emergency spot? */
    public boolean shouldUseEmergency(LocalDate date, String serviceType) {
        EmergencyCounts c = snapshot(date);

        // Reject unknown service types.
        if (!isDaycare(serviceType) && !isBoarding(serviceType)) {
            return false;
        }

        int normalCap = c.daycareCap() + c.boardingCap();

        return c.getTotal() >= normalCap
                && c.getTotal() < c.totalCap()
                && c.emergencyRemaining() > 0;
    }

    /** Can we consume an emergency spot (regardless of service)? */
    public boolean canUseEmergency(LocalDate date) {
        EmergencyCounts c = snapshot(date);
        return c.getTotal() < c.totalCap() && c.emergencyRemaining() > 0;
    }

    // ---------- helpers ----------

    private boolean isCanceled(Booking b) {
        return "CANCELED".equalsIgnoreCase(b.getStatus());
    }

    public static boolean isDaycare(String st) {
        return st != null && st.toLowerCase().contains("daycare");
    }

    public static boolean isBoarding(String st) {
        return st != null && st.toLowerCase().contains("boarding");
    }
}
