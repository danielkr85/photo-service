package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.UploadCompleteRequestDto;
import com.narvalo.photoservice.dto.request.UploadRequestDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.UploadResponseDto;

import java.util.UUID;

/** Browser-to-bucket uploads: the server hands out presigned part URLs and never sees the bytes. */
public interface UploadService {

    /** 409 (with the existing id if visible) if the file is already in the library; 400 for unsupported types. */
    UploadResponseDto startUpload(UploadRequestDto request);

    /** Completes the multipart upload and queues processing. Owner only; 400 if already completed. */
    MediaDetailDto completeUpload(UUID mediaId, UploadCompleteRequestDto request);

    /** Abandons an upload in progress. Owner only. */
    void abortUpload(UUID mediaId);

    /** Removes uploads that were started but never completed. Returns how many. */
    int cleanupStaleUploads();
}
