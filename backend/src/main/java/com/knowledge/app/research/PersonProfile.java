package com.knowledge.app.research;

import java.time.Instant;

import jakarta.persistence.*;

@Entity
public class PersonProfile {
    @Id
    private Long personId;
    @Enumerated(EnumType.STRING)
    private ResearchStatus status;
    /** Markdown with source links. Kept while newer research runs or if it fails. */
    private String summary;
    private String error;
    private Instant updatedAt;

    protected PersonProfile() {}

    PersonProfile(Long personId) {
        this.personId = personId;
    }

    void running() {
        set(ResearchStatus.RUNNING, null);
    }

    /** Shows what is ready while the rest is still being worked on. */
    void progress(String summary) {
        this.summary = summary;
    }

    void done(String summary) {
        this.summary = summary;
        set(ResearchStatus.DONE, null);
    }

    void failed(String error) {
        set(ResearchStatus.FAILED, error);
    }

    private void set(ResearchStatus status, String error) {
        this.status = status;
        this.error = error;
        this.updatedAt = Instant.now();
    }

    public ResearchStatus getStatus() { return status; }
    public String getSummary() { return summary; }
    public String getError() { return error; }
    public Instant getUpdatedAt() { return updatedAt; }
}
