package com.narvalo.photoservice.dto.response;

import java.util.List;

/** Values to offer in the library filters, limited to what the caller can see. */
public record MediaFacetsDto(List<String> cameras) {
}
