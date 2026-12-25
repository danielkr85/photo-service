package com.narvalo.photoservice.dto.response;

import java.util.List;

/** Who an album can be shared with: every group, and everyone who can sign in except the caller. Sorted by name. */
public record AlbumSharingOptionsDto(List<Option> groups, List<Option> users) {

    public record Option(Long id, String name) { }
}
