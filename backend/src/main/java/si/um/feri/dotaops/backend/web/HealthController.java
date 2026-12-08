package si.um.feri.dotaops.backend.web;

import java.time.OffsetDateTime;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The old health address, now an alias of readiness (46. Uvedi observability, health, metrics in SLO, #184): 200 with
 * {@code "status": "ok"} while {@code /actuator/health/readiness} is up, otherwise 503 with
 * {@code "status": "unavailable"}. Liveness stays at {@code /actuator/health/liveness}.
 */
@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final ObjectProvider<HealthEndpoint> healthEndpoint;

    public HealthController(ObjectProvider<HealthEndpoint> healthEndpoint) {
        this.healthEndpoint = healthEndpoint;
    }

    @GetMapping
    ResponseEntity<Map<String, Object>> health() {
        boolean ready = ready();
        return ResponseEntity.status(ready ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "status", ready ? "ok" : "unavailable",
                "service", "dotaops-backend",
                "timestamp", OffsetDateTime.now().toString()));
    }

    private boolean ready() {
        HealthEndpoint endpoint = healthEndpoint.getIfAvailable();
        if (endpoint == null) {
            return true;
        }
        HealthDescriptor readiness = endpoint.healthForPath("readiness");
        HealthDescriptor health = readiness != null ? readiness : endpoint.health();
        return health == null || Status.UP.equals(health.getStatus());
    }
}
