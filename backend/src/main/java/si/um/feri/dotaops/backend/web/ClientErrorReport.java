package si.um.feri.dotaops.backend.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * One error the browser reports (#184). The frontend sends the page path without its query string and cuts long
 * texts; the backend cuts and redacts again before it logs anything.
 *
 * @param kind    {@code error} (an uncaught error, including React render errors) or {@code unhandledrejection}
 * @param message the error message
 * @param stack   the stack trace, optional
 * @param path    the page path, optional
 * @param release the frontend build, optional
 */
public record ClientErrorReport(
        @NotBlank @Pattern(regexp = "error|unhandledrejection") String kind,
        @NotBlank @Size(max = 2000) String message,
        @Size(max = 16000) String stack,
        @Size(max = 1000) String path,
        @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._-]*") String release
) {
}
