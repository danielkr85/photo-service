package com.narvalo.photoservice.mapper;

import com.narvalo.photoservice.dto.response.ScanItemDto;
import com.narvalo.photoservice.dto.response.ScanResponseDto;
import com.narvalo.photoservice.entity.Scan;
import com.narvalo.photoservice.entity.ScanClassification;
import com.narvalo.photoservice.entity.ScanItem;

import java.util.Map;

public final class ScanMapper {

    private ScanMapper() {}

    public static ScanResponseDto toDto(Scan s, Map<ScanClassification, Long> classifications, long newBytes,
            ScanResponseDto.Imports imports, ScanResponseDto.Reading reading) {
        return new ScanResponseDto(s.getId(), s.getSource(), s.getRoot(), s.getS3Bucket(), s.getS3Prefix(),
                s.getStatus(),
                new ScanResponseDto.Owner(s.getTargetOwner().getId(), s.getTargetOwner().getDisplayName()),
                s.getFilesFound(), s.getFilesProcessed(), reading, classifications, newBytes, imports, s.getError(),
                s.getStartedAt(), s.getFinishedAt());
    }

    public static ScanResponseDto.Reading toDto(com.narvalo.photoservice.scanning.ScanWalker.Reading r) {
        return new ScanResponseDto.Reading(r.path(), r.bytesRead(), r.size(), r.startedAt());
    }

    public static ScanItemDto toDto(ScanItem i, String matchedPath, boolean matchedInTrash) {
        return new ScanItemDto(i.getId(), i.getPath(), i.getSizeBytes(), i.getLastModified(), i.getTakenAt(),
                i.getTakenAtSource(), i.getLatitude(), i.getLongitude(), i.getDescription(), i.isSensitive(),
                i.getSha256(),
                i.getClassification(), i.getMatchedMediaId(), matchedInTrash, i.getMatchedItemId(), matchedPath,
                i.getImportStatus(), i.getImportedMediaId(), i.getError());
    }
}
