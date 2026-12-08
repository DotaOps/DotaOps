package si.um.feri.dotaops.backend.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.common.observability.ClientErrorRecorder;
import si.um.feri.dotaops.backend.common.security.ClientIpAddressResolver;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;

/**
 * Frontend error reporting (46. Uvedi observability, health, metrics in SLO, #184): the browser posts uncaught errors
 * here, and the backend logs them without secrets and counts them as {@code dotaops.frontend.errors}. No login, so
 * errors on public pages are reported too; at most 30 reports per client IP address in 10 minutes.
 */
@RestController
@RequestMapping("/api/client-errors")
public class ClientErrorController {

    private final ClientErrorRecorder recorder;
    private final RequestRateLimiter rateLimiter;
    private final ClientIpAddressResolver clientIpAddressResolver;

    public ClientErrorController(
            ClientErrorRecorder recorder,
            RequestRateLimiter rateLimiter,
            ClientIpAddressResolver clientIpAddressResolver
    ) {
        this.recorder = recorder;
        this.rateLimiter = rateLimiter;
        this.clientIpAddressResolver = clientIpAddressResolver;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    void report(@Valid @RequestBody ClientErrorReport report, HttpServletRequest request) {
        rateLimiter.checkClientErrorReport(clientIpAddressResolver.resolve(request));
        recorder.record(report);
    }
}
