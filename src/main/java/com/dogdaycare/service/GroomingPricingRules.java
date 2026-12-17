package com.dogdaycare.service;

import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingCoatType;
import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.model.GroomingWeightRange;

import java.util.Objects;

public final class GroomingPricingRules {

    private GroomingPricingRules() {
    }

    // ==========================================
    // Base grooming
    //
    // Columns:
    // Curly | Short + Wire | Fluffy + Long
    // ==========================================

    private static final int[][] BASE_PRICES = {

            {65, 50, 60},      // 0-25 lbs
            {80, 60, 70},      // 26-49 lbs
            {90, 70, 85},      // 50-74 lbs
            {105, 85, 95},     // 75-100 lbs
            {120, 95, 110},    // 101-150 lbs
            {120, 110, 120},   // 151-199 lbs
            {145, 120, 125}    // 200+ lbs
    };

    // ==========================================
    // Haircut
    //
    // Each entry: minimum and maximum
    // Columns:
    // Curly | Short + Wire | Fluffy + Long
    // ==========================================

    private static final int[][][] HAIRCUT_PRICES = {

            {{30, 105}, {20, 60}, {25, 90}},     // 0-25
            {{35, 115}, {25, 95}, {30, 105}},    // 26-49
            {{40, 125}, {30, 105}, {35, 115}},   // 50-74
            {{45, 140}, {40, 125}, {45, 140}},   // 75-100
            {{50, 155}, {40, 130}, {50, 155}},   // 101-150
            {{50, 155}, {45, 140}, {50, 155}},   // 151-199
            {{50, 160}, {45, 145}, {50, 160}}    // 200+
    };

    // ==========================================
    // Matting
    // ==========================================

    private static final int[][] MATTING_PRICES = {

            {35, 65},   // 0-25 lbs
            {35, 70},   // 26-49 lbs
            {40, 70},   // 50-74 lbs
            {45, 75},   // 75-100 lbs
            {45, 75},   // 101-150 lbs
            {45, 75},   // 151-199 lbs
            {50, 75}    // 200+ lbs
    };

    // ==========================================
    // De-shedding
    // ==========================================

    private static final int[] DESHED_PRICES = {

            20,    // 0-25 lbs
            20,    // 26-49 lbs
            25,    // 50-74 lbs
            35,    // 75-100 lbs
            45,    // 101-150 lbs
            45,    // 151-199 lbs
            50     // 200+ lbs
    };

    // ==========================================
    // Flea + Tick Treatment
    // ==========================================

    private static final int[] FLEA_TICK_PRICES = {

            20,    // 0-25 lbs
            20,    // 26-49 lbs
            20,    // 50-74 lbs
            20,    // 75-100 lbs
            30,    // 101-150 lbs
            30,    // 151-199 lbs
            30     // 200+ lbs
    };

    // ==========================================
    // Fixed-price add-ons
    // ==========================================

    private static final int SANITARY_TRIM_PRICE = 15;
    private static final int EAR_PLUCKING_PRICE = 15;
    private static final int GLAND_EXPRESSION_PRICE = 20;

    private static final int NAIL_TRIM_PRICE = 20;
    private static final int NAIL_GRIND_PRICE = 20;
    private static final int NAIL_TRIM_AND_GRIND_PRICE = 25;

    // ==========================================
    // Base grooming price
    // ==========================================

    public static GroomingPriceRange basePrice(
            GroomingWeightRange weight,
            GroomingCoatType coat
    ) {

        int row = weightIndex(weight);
        int column = coatIndex(coat);

        return GroomingPriceRange.fixed(
                BASE_PRICES[row][column]
        );
    }

    // ==========================================
    // Add-on prices
    // ==========================================

    public static GroomingPriceRange addOnPrice(
            GroomingAddOn addOn,
            GroomingWeightRange weight,
            GroomingCoatType coat
    ) {

        Objects.requireNonNull(addOn, "Add-on is required.");

        int row = weightIndex(weight);
        int column = coatIndex(coat);

        return switch (addOn) {

            case HAIRCUT -> GroomingPriceRange.range(
                    HAIRCUT_PRICES[row][column][0],
                    HAIRCUT_PRICES[row][column][1]
            );

            case MATTING -> GroomingPriceRange.range(
                    MATTING_PRICES[row][0],
                    MATTING_PRICES[row][1]
            );

            case DESHED -> GroomingPriceRange.fixed(
                    DESHED_PRICES[row]
            );

            case SANITARY_TRIM -> GroomingPriceRange.fixed(
                    SANITARY_TRIM_PRICE
            );

            case FLEA_TICK_TREATMENT -> GroomingPriceRange.fixed(
                    FLEA_TICK_PRICES[row]
            );

            case EAR_PLUCKING -> GroomingPriceRange.fixed(
                    EAR_PLUCKING_PRICE
            );

            case GLAND_EXPRESSION -> GroomingPriceRange.fixed(
                    GLAND_EXPRESSION_PRICE
            );

            case NAIL_TRIM -> GroomingPriceRange.fixed(
                    NAIL_TRIM_PRICE
            );

            case NAIL_GRIND -> GroomingPriceRange.fixed(
                    NAIL_GRIND_PRICE
            );

            case NAIL_TRIM_AND_GRIND -> GroomingPriceRange.fixed(
                    NAIL_TRIM_AND_GRIND_PRICE
            );
        };
    }

    // ==========================================
    // Explicit matrix row mapping
    // ==========================================

    private static int weightIndex(GroomingWeightRange weight) {

        Objects.requireNonNull(weight, "Weight range is required.");

        return switch (weight) {

            case LBS_0_25 -> 0;
            case LBS_26_49 -> 1;
            case LBS_50_74 -> 2;
            case LBS_75_100 -> 3;
            case LBS_101_150 -> 4;
            case LBS_151_199 -> 5;
            case LBS_200_PLUS -> 6;
        };
    }

    // ==========================================
    // Explicit matrix column mapping
    // ==========================================

    private static int coatIndex(GroomingCoatType coat) {

        Objects.requireNonNull(coat, "Coat type is required.");

        return switch (coat) {

            case CURLY -> 0;
            case SHORT_WIRE -> 1;
            case FLUFFY_LONG -> 2;
        };
    }
}