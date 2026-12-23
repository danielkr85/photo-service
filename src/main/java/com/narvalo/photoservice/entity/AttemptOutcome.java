package com.narvalo.photoservice.entity;

/** How one attempt at a processing job ended. RETRY: failed, and the job will be tried again. */
public enum AttemptOutcome {
    DONE, RETRY, FAILED
}
