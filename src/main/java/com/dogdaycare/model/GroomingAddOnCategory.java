package com.dogdaycare.model;

public enum GroomingAddOnCategory {

    BASIC("Basic Add-ons"),
    SPECIALTY("Specialty Add-ons");

    private final String displayName;

    GroomingAddOnCategory(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}