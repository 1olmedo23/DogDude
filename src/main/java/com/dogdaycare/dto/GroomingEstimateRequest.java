package com.dogdaycare.dto;

import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingCoatType;
import com.dogdaycare.model.GroomingWeightRange;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class GroomingEstimateRequest {

    @NotNull(message = "Please select your dog's weight range.")
    private GroomingWeightRange weightRange;

    @NotNull(message = "Please select your dog's coat type.")
    private GroomingCoatType coatType;

    @NotNull(message = "Invalid add-on selection.")
    @Size(max = 10, message = "Too many add-on services selected.")
    private List<@NotNull(message = "Invalid add-on service.")
            GroomingAddOn> addOns = new ArrayList<>();
}