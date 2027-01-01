package com.dogdaycare.controller;

import com.dogdaycare.service.GroomingDashboardService;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingAddOnCategory;

@Controller
@RequestMapping("/groomer")
@PreAuthorize("hasAnyRole('GROOMER', 'ADMIN')")
public class GroomerController {

    private final GroomingDashboardService dashboardService;

    public GroomerController(
            GroomingDashboardService dashboardService
    ) {

        this.dashboardService = dashboardService;
    }

    @GetMapping
    public String groomerDashboard(Model model) {

        var dashboard = dashboardService.loadDashboard();

        model.addAttribute("activePage", "groomer");

        model.addAttribute(
                "pendingRequests",
                dashboard.pendingRequests()
        );

        model.addAttribute(
                "pendingRequestCount",
                dashboard.pendingRequests().size()
        );

        model.addAttribute(
                "upcomingAppointmentCount",
                dashboard.upcomingAppointments()
        );

        model.addAttribute(
                "appointmentDays",
                dashboard.appointmentDays()
        );

        model.addAttribute(
                "completedServiceCount",
                dashboard.completedServices()
        );

        model.addAttribute(
                "groomingAddOns",
                GroomingAddOn.values()
        );

        model.addAttribute(
                "groomingAddOnCategories",
                GroomingAddOnCategory.values()
        );

        model.addAttribute(
                "groomingClients",
                dashboardService.loadClientDirectory()
        );

        model.addAttribute(
                "groomingHistory",
                dashboardService.loadHistory()
        );

        return "groomer";
    }
}