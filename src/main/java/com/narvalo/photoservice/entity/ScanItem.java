package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** One file found by a scan and how it compares with the library. */
@Entity
@Table(name = "scan_items")
@Getter
@Setter
@NoArgsConstructor
public class ScanItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "scan_id", nullable = false)
    private Long scanId;

    @Column(name = "path", nullable = false)
    private String path;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "last_modified")
    private Instant lastModified;

    /** The capture time the file gets if it has no date of its own (see {@link ScanDateSource}). */
    @Column(name = "taken_at")
    private Instant takenAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "taken_at_source")
    private ScanDateSource takenAtSource;

    /** From a Google Takeout; an imported file gets these where it has none of its own. */
    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "description")
    private String description;

    /** It was in Google's Locked Folder: imported as a sensitive item. */
    @Column(name = "sensitive", nullable = false)
    private boolean sensitive;

    @Column(name = "sha256")
    private String sha256;

    @Enumerated(EnumType.STRING)
    @Column(name = "classification", nullable = false)
    private ScanClassification classification;

    /** IN_LIBRARY: the library item with the same content. */
    @Column(name = "matched_media_id")
    private UUID matchedMediaId;

    /** DUPLICATE_IN_SCAN: the first item in this scan with the same content. */
    @Column(name = "matched_item_id")
    private Long matchedItemId;

    @Enumerated(EnumType.STRING)
    @Column(name = "import_status", nullable = false)
    private ImportStatus importStatus;

    @Column(name = "imported_media_id")
    private UUID importedMediaId;

    /** Why the file couldn't be read (ERROR) or imported (import FAILED). */
    @Column(name = "error")
    private String error;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Builder
    public ScanItem(Long scanId, String path, long sizeBytes, Instant lastModified, Instant takenAt,
            ScanDateSource takenAtSource, String sha256,
            ScanClassification classification, UUID matchedMediaId, Long matchedItemId, String error,
            Instant createdAt) {
        this.scanId = scanId;
        this.path = path;
        this.sizeBytes = sizeBytes;
        this.lastModified = lastModified;
        this.takenAt = takenAt;
        this.takenAtSource = takenAtSource;
        this.sha256 = sha256;
        this.classification = classification;
        this.matchedMediaId = matchedMediaId;
        this.matchedItemId = matchedItemId;
        this.error = error;
        this.importStatus = ImportStatus.NONE;
        this.createdAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ScanItem other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return ScanItem.class.hashCode();
    }
}
