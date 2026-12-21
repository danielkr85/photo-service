package com.narvalo.photoservice.dto.response;

import java.util.List;

/** A folder below the import root and its sub-folders, for picking what to scan. */
public record ImportFolderDto(String path, String parent, List<String> folders) {
}
