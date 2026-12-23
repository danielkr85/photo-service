package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.UsagePricesRequestDto;
import com.narvalo.photoservice.dto.response.UsageDto;

/** Cloud usage and cost estimates (admin). */
public interface UsageService {

    /** Storage now, this and last month's S3 activity, and the last 30 days day by day. */
    UsageDto usage();

    /** Replaces the prices the estimates use; returns the usage recalculated with them. */
    UsageDto updatePrices(UsagePricesRequestDto request);

    /** Goes back to the configured default prices. */
    UsageDto resetPrices();
}
