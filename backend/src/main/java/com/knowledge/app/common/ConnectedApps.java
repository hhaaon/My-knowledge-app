package com.knowledge.app.common;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Lets the pages of chosen other apps add ideas to the inbox. They cannot read or change anything. */
@Configuration
class ConnectedApps implements WebMvcConfigurer {
    private final List<String> origins;
    private final String extraHost;

    ConnectedApps(@Value("${knowledge.connected-apps}") List<String> origins, @Value("${knowledge.allowed-host}") String extraHost) {
        this.origins = origins.stream().map(String::strip).filter(o -> !o.isEmpty()).toList();
        this.extraHost = extraHost;
        if (this.origins.contains("*")) throw new IllegalArgumentException("knowledge.connected-apps must name each app");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (origins.isEmpty()) return;
        List<String> allowed = new ArrayList<>(origins);
        // Tailscale forwards the phone's HTTPS as HTTP, which makes this app's own page look like a foreign one.
        if (!extraHost.isEmpty()) allowed.add("https://" + extraHost);
        registry.addMapping("/api/inbox").allowedMethods("POST").allowedHeaders("Content-Type")
                .allowedOrigins(allowed.toArray(String[]::new));
    }
}
