package com.dogdaycare.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class RatesAndNotesController {

    @GetMapping("/rates-and-notes")
    public String ratesAndNotesPage() {
        return "rates-and-notes";
    }
}