package com.dogdaycare.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/booking/grooming")
@PreAuthorize("hasRole('CUSTOMER')")
public class CustomerGroomingController {

    @GetMapping
    public String groomingPage(Model model) {

        model.addAttribute("activePage", "customer-grooming");

        return "customer-grooming";
    }
}