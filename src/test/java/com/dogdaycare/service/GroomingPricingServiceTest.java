package com.dogdaycare.service;

import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingCoatType;
import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.model.GroomingWeightRange;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GroomingPricingServiceTest {

    private final GroomingPricingService pricingService =
            new GroomingPricingService();

    // ==========================================
    // All base prices and haircut prices
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "LBS_0_25, CURLY, 65, 30, 105",
            "LBS_0_25, SHORT_WIRE, 50, 20, 60",
            "LBS_0_25, FLUFFY_LONG, 60, 25, 90",

            "LBS_26_49, CURLY, 80, 35, 115",
            "LBS_26_49, SHORT_WIRE, 60, 25, 95",
            "LBS_26_49, FLUFFY_LONG, 70, 30, 105",

            "LBS_50_74, CURLY, 90, 40, 125",
            "LBS_50_74, SHORT_WIRE, 70, 30, 105",
            "LBS_50_74, FLUFFY_LONG, 85, 35, 115",

            "LBS_75_100, CURLY, 105, 45, 140",
            "LBS_75_100, SHORT_WIRE, 85, 40, 125",
            "LBS_75_100, FLUFFY_LONG, 95, 45, 140",

            "LBS_101_150, CURLY, 120, 50, 155",
            "LBS_101_150, SHORT_WIRE, 95, 40, 130",
            "LBS_101_150, FLUFFY_LONG, 110, 50, 155",

            "LBS_151_199, CURLY, 120, 50, 155",
            "LBS_151_199, SHORT_WIRE, 110, 45, 140",
            "LBS_151_199, FLUFFY_LONG, 120, 50, 155",

            "LBS_200_PLUS, CURLY, 145, 50, 160",
            "LBS_200_PLUS, SHORT_WIRE, 120, 45, 145",
            "LBS_200_PLUS, FLUFFY_LONG, 125, 50, 160"
    })
    void baseAndHaircutPricesAreCorrect(
            GroomingWeightRange weight,
            GroomingCoatType coat,
            int expectedBase,
            int expectedHaircutMin,
            int expectedHaircutMax
    ) {

        var estimate = pricingService.calculateEstimate(
                weight,
                coat,
                List.of(GroomingAddOn.HAIRCUT)
        );

        assertRange(
                estimate.basePrice(),
                expectedBase,
                expectedBase
        );

        assertRange(
                estimate.addOnPrices().get(
                        GroomingAddOn.HAIRCUT
                ),
                expectedHaircutMin,
                expectedHaircutMax
        );

        assertRange(
                estimate.total(),
                expectedBase + expectedHaircutMin,
                expectedBase + expectedHaircutMax
        );
    }

    // ==========================================
    // Weight-dependent add-ons
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "LBS_0_25, 35, 65, 20, 20",
            "LBS_26_49, 35, 70, 20, 20",
            "LBS_50_74, 40, 70, 25, 20",
            "LBS_75_100, 45, 75, 35, 20",
            "LBS_101_150, 45, 75, 45, 30",
            "LBS_151_199, 45, 75, 45, 30",
            "LBS_200_PLUS, 50, 75, 50, 30"
    })
    void weightDependentAddOnPricesAreCorrect(
            GroomingWeightRange weight,
            int mattingMin,
            int mattingMax,
            int deshedPrice,
            int fleaTickPrice
    ) {

        for (GroomingCoatType coat : GroomingCoatType.values()) {

            assertRange(
                    GroomingPricingRules.addOnPrice(
                            GroomingAddOn.MATTING,
                            weight,
                            coat
                    ),
                    mattingMin,
                    mattingMax
            );

            assertRange(
                    GroomingPricingRules.addOnPrice(
                            GroomingAddOn.DESHED,
                            weight,
                            coat
                    ),
                    deshedPrice,
                    deshedPrice
            );

            assertRange(
                    GroomingPricingRules.addOnPrice(
                            GroomingAddOn.FLEA_TICK_TREATMENT,
                            weight,
                            coat
                    ),
                    fleaTickPrice,
                    fleaTickPrice
            );
        }
    }

    // ==========================================
    // Fixed-price add-ons
    // ==========================================

    @Test
    void fixedAddOnPricesDoNotDependOnWeightOrCoat() {

        for (GroomingWeightRange weight :
                GroomingWeightRange.values()) {

            for (GroomingCoatType coat :
                    GroomingCoatType.values()) {

                assertFixedAddOn(
                        GroomingAddOn.SANITARY_TRIM,
                        weight, coat, 15
                );

                assertFixedAddOn(
                        GroomingAddOn.EAR_PLUCKING,
                        weight, coat, 15
                );

                assertFixedAddOn(
                        GroomingAddOn.GLAND_EXPRESSION,
                        weight, coat, 20
                );

                assertFixedAddOn(
                        GroomingAddOn.NAIL_TRIM,
                        weight, coat, 20
                );

                assertFixedAddOn(
                        GroomingAddOn.NAIL_GRIND,
                        weight, coat, 20
                );

                assertFixedAddOn(
                        GroomingAddOn.NAIL_TRIM_AND_GRIND,
                        weight, coat, 25
                );
            }
        }
    }

    // ==========================================
    // Complete estimate calculations
    // ==========================================

    @Test
    void requestWithoutAddOnsIncludesBaseGrooming() {

        var estimate = pricingService.calculateEstimate(
                GroomingWeightRange.LBS_0_25,
                GroomingCoatType.CURLY,
                List.of()
        );

        assertRange(estimate.basePrice(), 65, 65);
        assertRange(estimate.total(), 65, 65);

        assertThat(estimate.addOnPrices()).isEmpty();
        assertThat(estimate.total().isFixedPrice()).isTrue();
    }

    @Test
    void fixedPriceAddOnsProduceFixedTotal() {

        var estimate = pricingService.calculateEstimate(
                GroomingWeightRange.LBS_0_25,
                GroomingCoatType.SHORT_WIRE,
                List.of(
                        GroomingAddOn.FLEA_TICK_TREATMENT,
                        GroomingAddOn.SANITARY_TRIM,
                        GroomingAddOn.NAIL_TRIM_AND_GRIND
                )
        );

        assertRange(estimate.total(), 110, 110);

        assertThat(estimate.addOnPrices()).hasSize(3);
        assertThat(estimate.total().isFixedPrice()).isTrue();
    }

    @Test
    void variableAndFixedPricesProduceCorrectRange() {

        var estimate = pricingService.calculateEstimate(
                GroomingWeightRange.LBS_50_74,
                GroomingCoatType.CURLY,
                List.of(
                        GroomingAddOn.HAIRCUT,
                        GroomingAddOn.MATTING,
                        GroomingAddOn.DESHED,
                        GroomingAddOn.SANITARY_TRIM,
                        GroomingAddOn.NAIL_TRIM_AND_GRIND
                )
        );

        assertRange(estimate.basePrice(), 90, 90);
        assertRange(estimate.total(), 235, 350);

        assertThat(estimate.addOnPrices()).hasSize(5);
        assertThat(estimate.total().isFixedPrice()).isFalse();
    }

    // ==========================================
    // Nail service validation
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "NAIL_TRIM, NAIL_GRIND",
            "NAIL_TRIM, NAIL_TRIM_AND_GRIND",
            "NAIL_GRIND, NAIL_TRIM_AND_GRIND"
    })
    void multipleNailServicesAreRejected(
            GroomingAddOn first,
            GroomingAddOn second
    ) {

        assertThatThrownBy(() ->
                pricingService.calculateEstimate(
                        GroomingWeightRange.LBS_0_25,
                        GroomingCoatType.CURLY,
                        List.of(first, second)
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Select only one nail service.");
    }

    // ==========================================
    // Duplicate service protection
    // ==========================================

    @Test
    void duplicateAddOnsAreRejected() {

        assertThatThrownBy(() ->
                pricingService.calculateEstimate(
                        GroomingWeightRange.LBS_26_49,
                        GroomingCoatType.CURLY,
                        List.of(
                                GroomingAddOn.HAIRCUT,
                                GroomingAddOn.HAIRCUT
                        )
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate grooming add-on");
    }

    // ==========================================
    // Required selections
    // ==========================================

    @Test
    void missingWeightOrCoatIsRejected() {

        assertThatThrownBy(() ->
                pricingService.calculateEstimate(
                        null,
                        GroomingCoatType.CURLY,
                        List.of()
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Weight range is required.");

        assertThatThrownBy(() ->
                pricingService.calculateEstimate(
                        GroomingWeightRange.LBS_0_25,
                        null,
                        List.of()
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Coat type is required.");
    }

    // ==========================================
    // Test helpers
    // ==========================================

    private void assertFixedAddOn(
            GroomingAddOn addOn,
            GroomingWeightRange weight,
            GroomingCoatType coat,
            int expectedPrice
    ) {

        assertRange(
                GroomingPricingRules.addOnPrice(
                        addOn,
                        weight,
                        coat
                ),
                expectedPrice,
                expectedPrice
        );
    }

    private void assertRange(
            GroomingPriceRange actual,
            int expectedMinimum,
            int expectedMaximum
    ) {

        assertThat(actual).isNotNull();

        assertThat(actual.minimum())
                .isEqualByComparingTo(
                        BigDecimal.valueOf(expectedMinimum)
                );

        assertThat(actual.maximum())
                .isEqualByComparingTo(
                        BigDecimal.valueOf(expectedMaximum)
                );
    }
}