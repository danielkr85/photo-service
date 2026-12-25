package com.narvalo.photoservice.controller;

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
import com.narvalo.photoservice.service.ScanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Admin backfill scans. Restricted to ADMIN by the security configuration. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/scans")
public class AdminScanController {

    private final ScanService scanService;

    @GetMapping
    public ResponseEntity<List<ScanResponseDto>> listScans() {
        return ResponseEntity.ok(scanService.listScans());
    }

    @PostMapping
    public ResponseEntity<ScanResponseDto> startScan(@Valid @RequestBody ScanRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(scanService.startScan(request));
    }

    @GetMapping("/folders")
    public ResponseEntity<ImportFolderDto> listFolders(@RequestParam(required = false) String path) {
        return ResponseEntity.ok(scanService.listFolders(path));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ScanResponseDto> getScan(@PathVariable Long id) {
        return ResponseEntity.ok(scanService.getScan(id));
    }

    /** Browser scans: the folder's JSON files, before its photos (Google Takeout keeps dates and places there). */
    @PostMapping("/{id}/sidecars")
    public ResponseEntity<ScanSidecarsResponseDto> addSidecars(@PathVariable Long id,
            @Valid @RequestBody ScanSidecarsRequestDto request) {
        return ResponseEntity.ok(scanService.addSidecars(id, request));
    }

    @PostMapping("/{id}/items")
    public ResponseEntity<ScanResponseDto> addItems(@PathVariable Long id,
            @Valid @RequestBody ScanItemsRequestDto request) {
        return ResponseEntity.ok(scanService.addItems(id, request));
    }

    @PostMapping("/{id}/finish")
    public ResponseEntity<ScanResponseDto> finishScan(@PathVariable Long id) {
        return ResponseEntity.ok(scanService.finishScan(id));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ScanResponseDto> cancelScan(@PathVariable Long id) {
        return ResponseEntity.ok(scanService.cancelScan(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteScan(@PathVariable Long id) {
        scanService.deleteScan(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/items")
    public ResponseEntity<ScanItemPageDto> getItems(@PathVariable Long id,
            @RequestParam(required = false) ScanClassification classification,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size) {
        return ResponseEntity.ok(scanService.getItems(id, classification, page, size));
    }

    /** The report as CSV, written straight to the response (no size limit). */
    @GetMapping(value = "/{id}/items.csv", produces = "text/csv")
    public void exportCsv(@PathVariable Long id, @RequestParam(required = false) ScanClassification classification,
            jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        scanService.getScan(id); // 404 before any output
        String name = "scan-" + id + (classification != null ? "-" + classification.name().toLowerCase() : "")
                + ".csv";
        response.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8).toString());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(name).build().toString());
        Writer writer = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        scanService.writeCsv(id, classification, writer);
    }

    @PostMapping("/{id}/import")
    public ResponseEntity<ScanImportResponseDto> importItems(@PathVariable Long id,
            @Valid @RequestBody ScanImportRequestDto request) {
        return ResponseEntity.ok(scanService.importItems(id, request));
    }

    @PostMapping("/{id}/items/{itemId}/upload")
    public ResponseEntity<UploadResponseDto> uploadItem(@PathVariable Long id, @PathVariable Long itemId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(scanService.uploadItem(id, itemId));
    }
}
