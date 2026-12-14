package com.dogdaycare.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/groomer")
@PreAuthorize("hasAnyRole('GROOMER', 'ADMIN')")
public class GroomerController {

    @GetMapping
    public String groomerDashboard(Model model) {

        model.addAttribute("activePage", "groomer");

        return "groomer";
    }
}