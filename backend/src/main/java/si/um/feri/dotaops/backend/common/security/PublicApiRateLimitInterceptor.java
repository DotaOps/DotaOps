package si.um.feri.dotaops.backend.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import si.um.feri.dotaops.backend.config.properties.PublicApiProperties;

/**
 * Rate limit of the public, login-free API (security model section 12, rule 9): every request under
 * {@code /api/public/} counts against the client's IP address. Over the limit the request is answered with
 * {@code 429 RATE_LIMITED} before it reaches the database. CORS preflight requests are not counted.
 */
@Component
public class PublicApiRateLimitInterceptor implements HandlerInterceptor {

    private final RequestRateLimiter requestRateLimiter;
    private final ClientIpAddressResolver clientIpAddressResolver;
    private final PublicApiProperties properties;

    public PublicApiRateLimitInterceptor(
            RequestRateLimiter requestRateLimiter,
            ClientIpAddressResolver clientIpAddressResolver,
            PublicApiProperties properties
    ) {
        this.requestRateLimiter = requestRateLimiter;
        this.clientIpAddressResolver = clientIpAddressResolver;
        this.properties = properties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (CorsUtils.isPreFlightRequest(request)) {
            return true;
        }

        requestRateLimiter.checkPublicRead(clientIpAddressResolver.resolve(request), properties.requestsPerMinute());
        return true;
    }
}
