package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.ScanImportRequestDto;
import com.narvalo.photoservice.dto.request.ScanItemsRequestDto;
import com.narvalo.photoservice.dto.request.ScanRequestDto;
import com.narvalo.photoservice.dto.request.ScanSidecarsRequestDto;
import com.narvalo.photoservice.dto.response.ImportFolderDto;
import com.narvalo.photoservice.dto.response.ScanImportResponseDto;
import com.narvalo.photoservice.dto.response.ScanItemPageDto;
import com.narvalo.photoservice.dto.response.ScanResponseDto;
import com.narvalo.photoservice.dto.response.ScanSidecarsResponseDto;
import com.narvalo.photoservice.dto.response.UploadResponseDto;
import com.narvalo.photoservice.entity.ScanClassification;

import java.io.IOException;
import java.io.Writer;
import java.util.List;

/** Admin backfill scans (ADMIN only, enforced by the security configuration). */
public interface ScanService {

    /** Newest first. */
    List<ScanResponseDto> listScans();

    /** 404 if unknown. */
    ScanResponseDto getScan(Long id);

    /**
     * LOCAL and S3 scans start walking in the background; BROWSER scans wait for items. 400 for a folder outside the
     * import root, a missing bucket, or the library's own folders; 404 for an unknown owner.
     */
    ScanResponseDto startScan(ScanRequestDto request);

    /**
     * BROWSER scans: takes the JSON files that belong to photos of a Google Takeout, for the photos sent after them.
     * 400 unless the scan is a running BROWSER scan without items.
     */
    ScanSidecarsResponseDto addSidecars(Long id, ScanSidecarsRequestDto request);

    /** BROWSER scans: classifies a batch of files the browser found. 400 unless the scan is a running BROWSER scan. */
    ScanResponseDto addItems(Long id, ScanItemsRequestDto request);

    /** BROWSER scans: the browser has sent everything. */
    ScanResponseDto finishScan(Long id);

    /** Stops a running scan; what it found so far stays. */
    ScanResponseDto cancelScan(Long id);

    /** Removes a finished scan and its report. 400 while it runs or has imports in progress. */
    void deleteScan(Long id);

    /** Items in path order, optionally of one classification. */
    ScanItemPageDto getItems(Long id, ScanClassification classification, int page, int size);

    /** The report as CSV (all items, or one classification). */
    void writeCsv(Long id, ScanClassification classification, Writer writer) throws IOException;

    /** LOCAL/S3 scans: queues NEW items for import. 400 for BROWSER scans (they import by uploading). */
    ScanImportResponseDto importItems(Long id, ScanImportRequestDto request);

    /**
     * BROWSER scans: starts the upload of one NEW item for the scan's owner. The browser PUTs the parts and completes
     * it with the usual upload endpoints. 409 if the file is in the library by now.
     */
    UploadResponseDto uploadItem(Long id, Long itemId);

    /** Sub-folders of a folder below the import root ({@code path} relative to it, empty for the root). */
    ImportFolderDto listFolders(String path);
}
