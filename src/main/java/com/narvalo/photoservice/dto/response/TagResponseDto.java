package com.narvalo.photoservice.dto.response;

import java.util.List;

/** A tag and the groups it shares items with (sorted by name; empty = sharing nothing). */
public record TagResponseDto(Long id, String name, List<GroupRef> sharedWith) {

    public record GroupRef(Long id, String name) { }
}
