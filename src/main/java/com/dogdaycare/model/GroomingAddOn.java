package com.dogdaycare.model;

public enum GroomingAddOn {

    // Basic add-ons
    HAIRCUT(
            "Haircut",
            GroomingAddOnCategory.BASIC
    ),

    MATTING(
            "Matting",
            GroomingAddOnCategory.BASIC
    ),

    DESHED(
            "De-shed",
            GroomingAddOnCategory.BASIC
    ),

    SANITARY_TRIM(
            "Sanitary Trim",
            GroomingAddOnCategory.BASIC
    ),

    NAIL_TRIM(
            "Nail Trim",
            GroomingAddOnCategory.BASIC
    ),

    NAIL_GRIND(
            "Nail Grind",
            GroomingAddOnCategory.BASIC
    ),

    NAIL_TRIM_AND_GRIND(
            "Nail Trim + Grind",
            GroomingAddOnCategory.BASIC
    ),

    // Specialty add-ons
    FLEA_TICK_TREATMENT(
            "Flea + Tick Treatment",
            GroomingAddOnCategory.SPECIALTY
    ),

    EAR_PLUCKING(
            "Ear Plucking",
            GroomingAddOnCategory.SPECIALTY
    ),

    GLAND_EXPRESSION(
            "Gland Expression",
            GroomingAddOnCategory.SPECIALTY
    );

    private final String displayName;
    private final GroomingAddOnCategory category;

    GroomingAddOn(String displayName,
                  GroomingAddOnCategory category) {

        this.displayName = displayName;
        this.category = category;
    }

    public String getDisplayName() {
        return displayName;
    }

    public GroomingAddOnCategory getCategory() {
        return category;
    }
}