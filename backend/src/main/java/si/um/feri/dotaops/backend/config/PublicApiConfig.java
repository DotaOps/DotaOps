package si.um.feri.dotaops.backend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import si.um.feri.dotaops.backend.common.security.PublicApiRateLimitInterceptor;
import si.um.feri.dotaops.backend.config.properties.PublicApiProperties;

/** The public, login-free API under {@code /api/public/}: its rate limit (security model section 12, rule 9). */
@Configuration
@EnableConfigurationProperties(PublicApiProperties.class)
public class PublicApiConfig implements WebMvcConfigurer {

    private final PublicApiRateLimitInterceptor publicApiRateLimitInterceptor;

    public PublicApiConfig(PublicApiRateLimitInterceptor publicApiRateLimitInterceptor) {
        this.publicApiRateLimitInterceptor = publicApiRateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(publicApiRateLimitInterceptor).addPathPatterns("/api/public/**");
    }
}
