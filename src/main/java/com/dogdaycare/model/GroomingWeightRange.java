package com.dogdaycare.model;

public enum GroomingWeightRange {

    LBS_0_25("0–25 lbs"),
    LBS_26_49("26–49 lbs"),
    LBS_50_74("50–74 lbs"),
    LBS_75_100("75–100 lbs"),
    LBS_101_150("101–150 lbs"),
    LBS_151_199("151–199 lbs"),
    LBS_200_PLUS("200+ lbs");

    private final String displayName;

    GroomingWeightRange(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}