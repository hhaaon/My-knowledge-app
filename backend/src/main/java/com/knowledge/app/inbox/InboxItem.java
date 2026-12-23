package com.knowledge.app.inbox;

import java.time.Instant;
import java.util.UUID;

import com.knowledge.app.common.Text;
import com.knowledge.app.source.SourceData;
import com.knowledge.app.source.SourceType;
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
    private String comment;
    private String locator;
    @Enumerated(EnumType.STRING)
    private SourceType sourceType;
    private String sourceTitle;
    private String sourceUrl;
    private String principleTitle;
    private String principleStatement;
    private Instant createdAt = Instant.now();

    protected InboxItem() {}

    InboxItem(String text, String url, String personName, UUID clientId) {
        this.text = text;
        this.url = url;
        this.personName = personName;
        this.clientId = clientId;
    }

    /** What another app already knows; it only fills in the form when the item is filed. */
    void describe(String comment, SourceData source, String locator, String principleTitle, String principleStatement) {
        this.comment = comment;
        this.locator = locator;
        this.principleTitle = principleTitle;
        this.principleStatement = principleStatement;
        if (source != null) {
            sourceType = source.type();
            sourceTitle = source.title().strip();
            sourceUrl = Text.blankToNull(source.url());
        }
    }

    public Long getId() { return id; }
    public String getText() { return text; }
    public String getUrl() { return url; }
    public String getPersonName() { return personName; }
    public InboxStatus getStatus() { return status; }
    void setStatus(InboxStatus status) { this.status = status; }
    public String getOriginPath() { return originPath; }
    public Instant getCreatedAt() { return createdAt; }
    public String getComment() { return comment; }
    public String getLocator() { return locator; }
    public SourceData getSource() {
        return sourceType == null ? null : new SourceData(sourceType, sourceTitle, sourceUrl);
    }
    public String getPrincipleTitle() { return principleTitle; }
    public String getPrincipleStatement() { return principleStatement; }
}
