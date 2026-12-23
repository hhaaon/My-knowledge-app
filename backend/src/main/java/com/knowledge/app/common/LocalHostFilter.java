package com.knowledge.app.common;

import java.io.IOException;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Listening on localhost keeps other machines out; this also stops a website
 * from reaching the API by pointing its own domain name at 127.0.0.1.
 * The one extra name allowed is this PC's Tailscale address, used by the phone.
 */
@Component
@Order(1)
class LocalHostFilter extends OncePerRequestFilter {
    private static final Set<String> LOCAL = Set.of("localhost", "127.0.0.1");

    private final String extraHost;

    LocalHostFilter(@Value("${knowledge.allowed-host}") String extraHost) {
        this.extraHost = extraHost;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = request.getServerName();
        boolean internal = request.getRequestURI().startsWith("/actuator") && request.getHeader("X-Forwarded-For") != null;
        if (!internal && (LOCAL.contains(host) || (!extraHost.isEmpty() && extraHost.equalsIgnoreCase(host)))) chain.doFilter(request, response);
        else response.sendError(HttpServletResponse.SC_FORBIDDEN);
    }
}
