package io.github.pavanraotk.configtrace.compose.core.resolution;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How {@code ${X}} is looked up inside env files, which changed twice between Compose releases. */
public enum ComposeRules {

    /** An env_file sees earlier env_files before the interpolation inputs. */
    BEFORE_2_35,

    /** An env_file sees the interpolation inputs, then the service's environment, then the latest earlier declaration. */
    BEFORE_2_39,

    /** As before, and --env-file files also see the latest earlier declaration, even from the same file. */
    CURRENT;

    private static final Pattern VERSION = Pattern.compile("v?(\\d{1,6})\\.(\\d{1,6})\\..*", Pattern.DOTALL);

    /** @param version output of {@code docker compose version --short}; anything unrecognised means the current rules */
    public static ComposeRules of(String version) {
        Matcher matcher = VERSION.matcher(version.strip());
        if (!matcher.matches() || Integer.parseInt(matcher.group(1)) != 2) {
            return CURRENT;
        }
        int minor = Integer.parseInt(matcher.group(2));
        return minor < 35 ? BEFORE_2_35 : minor < 39 ? BEFORE_2_39 : CURRENT;
    }
}
