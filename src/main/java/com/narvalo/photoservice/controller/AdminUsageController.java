package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.UsagePricesRequestDto;
import com.narvalo.photoservice.dto.response.UsageDto;
import com.narvalo.photoservice.service.UsageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Cloud usage and cost estimates. ADMIN only (security configuration). */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/usage")
public class AdminUsageController {

    private final UsageService usageService;

    @GetMapping
    public ResponseEntity<UsageDto> usage() {
        return ResponseEntity.ok(usageService.usage());
    }

    @PutMapping("/prices")
    public ResponseEntity<UsageDto> updatePrices(@Valid @RequestBody UsagePricesRequestDto request) {
        return ResponseEntity.ok(usageService.updatePrices(request));
    }

    @DeleteMapping("/prices")
    public ResponseEntity<UsageDto> resetPrices() {
        return ResponseEntity.ok(usageService.resetPrices());
    }
}
