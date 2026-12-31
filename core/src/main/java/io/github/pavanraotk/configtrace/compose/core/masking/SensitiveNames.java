package io.github.pavanraotk.configtrace.compose.core.masking;

import io.github.pavanraotk.configtrace.compose.core.model.Declaration;
import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import java.util.List;
import java.util.Locale;

/** Best-effort detection of variables to mask, by name only. A safeguard, not a guarantee. */
public final class SensitiveNames {

    public static final String MASK = "••••••";

    private static final List<String> PATTERNS = List.of(
            "password", "passwd", "passphrase", "secret", "token", "credential",
            "api_key", "apikey", "private_key", "access_key", "encryption_key", "signing_key");

    private SensitiveNames() {}

    public static boolean matches(String name) {
        String normalised = name.toLowerCase(Locale.ROOT).replace('-', '_').replace('.', '_');
        return PATTERNS.stream().anyMatch(normalised::contains);
    }

    /** Also true if any declaration was built from a sensitive variable, for example a URL containing a password. */
    public static boolean isSensitive(ResolvedVariable variable) {
        return matches(variable.name())
                || (variable.winner() != null && usesSensitive(variable.winner()))
                || variable.overridden().stream().anyMatch(SensitiveNames::usesSensitive);
    }

    private static boolean usesSensitive(Declaration declaration) {
        return declaration.references().stream().anyMatch(r -> matches(r.name()));
    }
}
