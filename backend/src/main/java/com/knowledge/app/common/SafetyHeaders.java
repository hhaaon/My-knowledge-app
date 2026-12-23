package com.knowledge.app.common;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Tells browsers to run only the app's own scripts, not to show it inside other websites, and search engines to stay away. */
@Component
@Order(0)
class SafetyHeaders extends OncePerRequestFilter {
    /** Notes may contain pictures from anywhere, but nothing else is loaded from outside. */
    private static final String RULES = "default-src 'self'; img-src * data: blob:; font-src 'self' data:; style-src 'self' 'unsafe-inline'; "
            + "object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Content-Security-Policy", RULES);
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "same-origin");
        response.setHeader("X-Robots-Tag", "noindex, nofollow");
        // Not on localhost, where it would force HTTPS on other programs too.
        if (!request.getServerName().equals("localhost") && !request.getServerName().equals("127.0.0.1")) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000");
        }
        chain.doFilter(request, response);
    }
}
