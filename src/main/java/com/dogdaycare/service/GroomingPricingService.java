package com.dogdaycare.service;

import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingCoatType;
import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.model.GroomingWeightRange;

import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Service
public class GroomingPricingService {

    private static final Set<GroomingAddOn> NAIL_SERVICES =
            Set.of(
                    GroomingAddOn.NAIL_TRIM,
                    GroomingAddOn.NAIL_GRIND,
                    GroomingAddOn.NAIL_TRIM_AND_GRIND
            );

    // ==========================================
    // Calculate complete grooming estimate
    // ==========================================

    public GroomingEstimate calculateEstimate(
            GroomingWeightRange weight,
            GroomingCoatType coat,
            Collection<GroomingAddOn> selectedAddOns
    ) {

        if (weight == null) {
            throw new IllegalArgumentException(
                    "Weight range is required."
            );
        }

        if (coat == null) {
            throw new IllegalArgumentException(
                    "Coat type is required."
            );
        }

        EnumSet<GroomingAddOn> addOns =
                validateAddOns(selectedAddOns);

        // Base grooming is always included.
        GroomingPriceRange basePrice =
                GroomingPricingRules.basePrice(weight, coat);

        Map<GroomingAddOn, GroomingPriceRange> addOnPrices =
                new EnumMap<>(GroomingAddOn.class);

        GroomingPriceRange total = basePrice;

        for (GroomingAddOn addOn : addOns) {

            GroomingPriceRange price =
                    GroomingPricingRules.addOnPrice(
                            addOn,
                            weight,
                            coat
                    );

            addOnPrices.put(addOn, price);

            total = total.add(price);
        }

        return new GroomingEstimate(
                basePrice,
                addOnPrices,
                total
        );
    }

    // ==========================================
    // Validate selected add-ons
    // ==========================================

    private EnumSet<GroomingAddOn> validateAddOns(
            Collection<GroomingAddOn> selectedAddOns
    ) {

        EnumSet<GroomingAddOn> validated =
                EnumSet.noneOf(GroomingAddOn.class);

        // No selected add-ons is valid.
        if (selectedAddOns == null || selectedAddOns.isEmpty()) {
            return validated;
        }

        for (GroomingAddOn addOn : selectedAddOns) {

            if (addOn == null) {
                throw new IllegalArgumentException(
                        "Invalid grooming add-on."
                );
            }

            if (!validated.add(addOn)) {
                throw new IllegalArgumentException(
                        "Duplicate grooming add-on: "
                                + addOn.getDisplayName()
                );
            }
        }

        long selectedNailServices = validated.stream()
                .filter(NAIL_SERVICES::contains)
                .count();

        if (selectedNailServices > 1) {

            throw new IllegalArgumentException(
                    "Select only one nail service."
            );
        }

        return validated;
    }

    // ==========================================
    // Immutable estimate result
    // ==========================================

    public record GroomingEstimate(
            GroomingPriceRange basePrice,
            Map<GroomingAddOn, GroomingPriceRange> addOnPrices,
            GroomingPriceRange total
    ) {

        public GroomingEstimate {

            addOnPrices = Collections.unmodifiableMap(
                    new LinkedHashMap<>(addOnPrices)
            );
        }
    }
}