package si.um.feri.dotaops.backend.common.observability;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes secrets and personal data from text that goes into the logs (#184): bearer, bot and basic credentials,
 * JWTs, provider keys, secret query and form parameters, secret JSON fields, cookies and email addresses. The rules
 * are deliberately broad; a redacted harmless value costs less than a leaked token. See docs/reference/observability.md.
 */
public final class LogRedaction {

    public static final String REDACTED = "[REDACTED]";

    private static final List<Rule> RULES = List.of(
            // Authorization: Bearer x
            new Rule("(?i)\\b(Bearer)\\s+[A-Za-z0-9._~+/=-]{8,}", "$1 " + REDACTED),
            // Authorization: Bot x (Discord) and Basic x; the value must hold a digit, so "Basic configuration" stays
            new Rule("\\b(Bot|Basic)\\s+(?=[A-Za-z._~+/=-]*[0-9])[A-Za-z0-9._~+/=-]{8,}", "$1 " + REDACTED),
            // A whole Cookie or Set-Cookie header value
            new Rule("(?i)\\b((?:set-)?cookie)\\s*[:=]\\s*[^\\r\\n]+", "$1: " + REDACTED),
            // JWTs (Supabase access tokens, signed state)
            new Rule("\\beyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}", REDACTED),
            // Discord bot tokens
            new Rule("\\b[MNO][A-Za-z0-9_-]{23,27}\\.[A-Za-z0-9_-]{6}\\.[A-Za-z0-9_-]{27,40}\\b", REDACTED),
            // Provider keys with a known prefix: Resend, Supabase secret keys
            new Rule("\\b(?:re_[A-Za-z0-9_]{16,}|sb_secret_[A-Za-z0-9_-]{8,})", REDACTED),
            // Secret query, form or key=value parameters
            new Rule("(?i)(?<=^|[?&\\s\"'{,;(])((?:access_|refresh_|id_)?token|secret|client_secret|password|passwd|"
                    + "api[_-]?key|apikey|key|sig|signature|openid\\.sig|code|jwt|session)=([^&\\s\"',;})]+)",
                    "$1=" + REDACTED),
            // Secret fields in JSON
            new Rule("(?i)(\"(?:access_token|refresh_token|id_token|token|secret|client_secret|password|api_?key|"
                    + "authorization|cookie|jwt)\"\\s*:\\s*)\"[^\"]*\"", "$1\"" + REDACTED + "\""),
            // Email addresses
            new Rule("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", "[REDACTED_EMAIL]"));

    private LogRedaction() {
    }

    public static String redact(String text) {
        if (text == null || text.length() < 6) {
            return text;
        }
        String redacted = text;
        for (Rule rule : RULES) {
            redacted = rule.apply(redacted);
        }
        return redacted;
    }

    private record Rule(Pattern pattern, String replacement) {

        Rule(String regex, String replacement) {
            this(Pattern.compile(regex), replacement);
        }

        String apply(String text) {
            Matcher matcher = pattern.matcher(text);
            return matcher.find() ? matcher.replaceAll(replacement) : text;
        }
    }
}
