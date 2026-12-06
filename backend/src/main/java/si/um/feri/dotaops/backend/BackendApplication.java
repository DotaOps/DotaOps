package si.um.feri.dotaops.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BackendApplication {

    /**
     * Hikari pings a pooled connection before handing it out when it has been idle for more than
     * 500 ms. With the database ~40 ms away (Supabase pooler), that ping adds a full round trip to
     * almost every user request. Connections are kept healthy by Hikari's background keepalive
     * (spring.datasource.hikari.keepalive-time) instead, so the on-borrow check can be relaxed.
     */
    private static final String HIKARI_ALIVE_BYPASS_WINDOW = "com.zaxxer.hikari.aliveBypassWindowMs";

    public static void main(String[] args) {
        if (System.getProperty(HIKARI_ALIVE_BYPASS_WINDOW) == null) {
            System.setProperty(HIKARI_ALIVE_BYPASS_WINDOW, "30000");
        }

        SpringApplication.run(BackendApplication.class, args);
    }

}
