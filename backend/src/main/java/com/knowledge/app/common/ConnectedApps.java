package com.knowledge.app.common;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/** Lets the pages of chosen other apps add ideas to the inbox. They cannot read or change anything. */
@Configuration
class ConnectedApps {
    /** A filter before the login, so that such a page can also read why it was refused. */
    @Bean
    FilterRegistrationBean<CorsFilter> connectedAppsFilter(@Value("${knowledge.connected-apps}") List<String> origins,
                                                           @Value("${knowledge.allowed-host}") String extraHost) {
        List<String> allowed = new ArrayList<>(origins.stream().map(String::strip).filter(o -> !o.isEmpty()).toList());
        if (allowed.contains("*")) throw new IllegalArgumentException("knowledge.connected-apps must name each app");
        var source = new UrlBasedCorsConfigurationSource();
        if (!allowed.isEmpty()) {
            // Tailscale forwards the phone's HTTPS as HTTP, which makes this app's own page look like a foreign one.
            if (!extraHost.isEmpty()) allowed.add("https://" + extraHost);
            var rules = new CorsConfiguration();
            rules.setAllowedOrigins(allowed);
            rules.setAllowedMethods(List.of("POST"));
            rules.setAllowedHeaders(List.of("Content-Type", "Authorization"));
            source.registerCorsConfiguration("/api/inbox", rules);
        }
        var filter = new FilterRegistrationBean<>(new CorsFilter(source));
        filter.setOrder(2);
        return filter;
    }
}
