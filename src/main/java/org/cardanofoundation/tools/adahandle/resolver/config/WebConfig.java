package org.cardanofoundation.tools.adahandle.resolver.config;

import com.bloxbean.cardano.yaci.store.common.config.Jackson2WebMvc;
import lombok.RequiredArgsConstructor;
import org.cardanofoundation.tools.adahandle.resolver.sync.SyncStatusHeaders;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableWebMvc
@EnableScheduling
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final SyncStatusHeaders syncStatusHeaders;
    private final ApplicationContext applicationContext;

    /**
     * JSON with Jackson 2, as before Spring Boot 4. {@code @EnableWebMvc} turns off Spring Boot's MVC configuration and
     * with it {@code spring.http.converters.preferred-json-mapper=jackson2}, which Yaci Store sets. Spring Framework 7
     * would then use Jackson 3, which ignores the Jackson 2 annotations on Yaci Store's models: /api/v1/sync/status
     * would lose its snake_case names. It would also sort the resolver's fields and write error timestamps as text.
     */
    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        Jackson2WebMvc.useJackson2(builder, applicationContext);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {

        // A public, read-only API: any site may call it from a browser, but only with GET and without credentials
        // (cookies, HTTP authentication), so a page can't make a visitor's browser act on their behalf.
        registry.addMapping("/api/**")
                .allowedOrigins("*")
                .allowedMethods("GET", "HEAD")
                // Without this, a browser hides the sync status headers from the page's scripts.
                .exposedHeaders(SyncStatusHeaders.ALL.toArray(String[]::new))
                .allowCredentials(false).maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(syncStatusHeaders).addPathPatterns("/api/**");
    }
}
