package com.knowledge.app.source;

import jakarta.persistence.*;

@Entity
public class Source {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    private SourceType type;
    private String title;
    private String url;

    protected Source() {}

    public Source(SourceType type, String title, String url) {
        this.type = type;
        this.title = title;
        this.url = url;
    }

    public Long getId() { return id; }
    public SourceType getType() { return type; }
    public String getTitle() { return title; }
    public String getUrl() { return url; }
}
