package com.knowledge.app.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Page addresses handled in the browser. Keep in step with the routes in App.tsx. */
@Configuration
class FrontendRoutes implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String path : new String[] {"/", "/principles/{id}", "/people", "/people/{id}", "/graph", "/ask", "/inbox",
                "/inbox/{id}", "/documents", "/documents/{id}", "/account", "/feedback", "/join"}) {
            registry.addViewController(path).setViewName("forward:/index.html");
        }
    }
}
