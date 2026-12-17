package com.dogdaycare.model;

public enum GroomingCoatType {

    CURLY("Curly"),
    SHORT_WIRE("Short + Wire"),
    FLUFFY_LONG("Fluffy + Long");

    private final String displayName;

    GroomingCoatType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}