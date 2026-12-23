package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.response.JobDetailDto;
import com.narvalo.photoservice.dto.response.JobPageDto;
import com.narvalo.photoservice.dto.response.JobStatsDto;
import com.narvalo.photoservice.dto.response.UpdatedCountDto;
import com.narvalo.photoservice.entity.JobStatus;
import com.narvalo.photoservice.processing.JobService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Processing jobs: what is queued, what failed and why, and retrying. ADMIN only (security configuration). */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/jobs")
public class AdminJobController {

    private final JobService jobService;

    @GetMapping
    public ResponseEntity<JobPageDto> listJobs(@RequestParam(defaultValue = "FAILED") JobStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(jobService.overview(status, page, size));
    }

    @GetMapping("/stats")
    public ResponseEntity<JobStatsDto> stats() {
        return ResponseEntity.ok(jobService.stats());
    }

    @GetMapping("/{id}")
    public ResponseEntity<JobDetailDto> getJob(@PathVariable long id) {
        return ResponseEntity.ok(jobService.detail(id));
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<Void> retry(@PathVariable long id) {
        jobService.retry(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/retry")
    public ResponseEntity<UpdatedCountDto> retryAll() {
        return ResponseEntity.ok(new UpdatedCountDto(jobService.retryAll()));
    }
}
