package com.dogdaycare.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public record GroomingPriceRange(
        BigDecimal minimum,
        BigDecimal maximum
) {

    public GroomingPriceRange {

        Objects.requireNonNull(minimum, "Minimum price is required.");
        Objects.requireNonNull(maximum, "Maximum price is required.");

        minimum = minimum.setScale(2, RoundingMode.UNNECESSARY);
        maximum = maximum.setScale(2, RoundingMode.UNNECESSARY);

        if (minimum.signum() < 0 || maximum.signum() < 0) {
            throw new IllegalArgumentException(
                    "Grooming prices cannot be negative."
            );
        }

        if (minimum.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(
                    "Minimum price cannot exceed maximum price."
            );
        }
    }

    public static GroomingPriceRange fixed(int amount) {

        return range(amount, amount);
    }

    public static GroomingPriceRange range(int minimum, int maximum) {

        return new GroomingPriceRange(
                BigDecimal.valueOf(minimum),
                BigDecimal.valueOf(maximum)
        );
    }

    public GroomingPriceRange add(GroomingPriceRange other) {

        Objects.requireNonNull(other, "Price range is required.");

        return new GroomingPriceRange(
                minimum.add(other.minimum()),
                maximum.add(other.maximum())
        );
    }

    public boolean isFixedPrice() {

        return minimum.compareTo(maximum) == 0;
    }
}