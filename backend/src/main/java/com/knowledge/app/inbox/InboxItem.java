package com.knowledge.app.inbox;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;

/** Captured text waiting to be filed. Its text never changes. */
@Entity
public class InboxItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String text;
    private String url;
    private String personName;
    @Enumerated(EnumType.STRING)
    private InboxStatus status = InboxStatus.OPEN;
    /** Set only for imported notes, together with contentHash. */
    private String originPath;
    private String contentHash;
    private UUID clientId;
    private Instant createdAt = Instant.now();

    protected InboxItem() {}

    InboxItem(String text, String url, String personName, UUID clientId) {
        this.text = text;
        this.url = url;
        this.personName = personName;
        this.clientId = clientId;
    }

    public Long getId() { return id; }
    public String getText() { return text; }
    public String getUrl() { return url; }
    public String getPersonName() { return personName; }
    public InboxStatus getStatus() { return status; }
    void setStatus(InboxStatus status) { this.status = status; }
    public String getOriginPath() { return originPath; }
    public Instant getCreatedAt() { return createdAt; }
}
