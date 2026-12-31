package io.github.pavanraotk.configtrace.compose.core.interpolation;

import io.github.pavanraotk.configtrace.compose.core.masking.SensitiveNames;
import io.github.pavanraotk.configtrace.compose.core.model.Reference;
import io.github.pavanraotk.configtrace.compose.core.model.Reference.Outcome;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates Compose expressions: $NAME, ${NAME}, the {@code - :- + :+ ? :?} operators, nesting and {@code $$}.
 *
 * <p>Pure text processing: it never throws for bad input and never puts values in error messages.
 */
public final class Interpolator {

    /** Supplies interpolation variables. Returns null if the variable is not set. */
    @FunctionalInterface
    public interface Lookup {
        Binding find(String name);
    }

    /**
     * @param value     value, or null if the variable may be set but its value cannot be determined
     * @param source    declaring file line, or null for the process environment
     * @param sensitive true if the value was built from a sensitive variable, whatever this one is called
     */
    public record Binding(String value, SourceLocation source, boolean sensitive) {
        @Override
        public String toString() {
            return "Binding " + source;
        }
    }

    /**
     * @param value evaluated text, or null if evaluation failed
     * @param error reason for the failure, without values, or null
     */
    public record Result(String value, List<Reference> references, String error) {
        @Override
        public String toString() {
            return "Result " + references + (error == null ? "" : " " + error);
        }
    }

    private static final int MAX_DEPTH = 20;

    private final Lookup lookup;
    private final List<Reference> references = new ArrayList<>();

    private Interpolator(Lookup lookup) {
        this.lookup = lookup;
    }

    public static Result evaluate(String template, Lookup lookup) {
        Interpolator interpolator = new Interpolator(lookup);
        try {
            String value = interpolator.expand(template, 0);
            return new Result(value, List.copyOf(interpolator.references), null);
        } catch (Failure e) {
            return new Result(null, List.copyOf(interpolator.references), e.getMessage());
        }
    }

    private String expand(String text, int depth) throws Failure {
        if (depth > MAX_DEPTH) {
            throw new Failure("Expression is nested too deeply");
        }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c != '$' || i + 1 == text.length()) {
                out.append(c);
                i++;
                continue;
            }
            char next = text.charAt(i + 1);
            if (next == '$') {
                out.append('$');
                i += 2;
            } else if (next == '{') {
                int end = closingBrace(text, i + 2);
                out.append(braced(text.substring(i + 2, end), depth));
                i = end + 1;
            } else {
                int end = nameEnd(text, i + 1);
                if (end == i + 1) {
                    out.append(c); // Compose keeps a dollar sign that does not start a name.
                    i++;
                } else {
                    out.append(plain(text.substring(i + 1, end)));
                    i = end;
                }
            }
        }
        return out.toString();
    }

    private String braced(String body, int depth) throws Failure {
        int end = nameEnd(body, 0);
        if (end == 0) {
            throw new Failure("Invalid interpolation expression");
        }
        String name = body.substring(0, end);
        String rest = body.substring(end);
        if (rest.isEmpty()) {
            return plain(name);
        }
        boolean emptyCounts = rest.startsWith(":");
        String operation = emptyCounts ? rest.substring(1) : rest;
        if (operation.isEmpty() || "-+?".indexOf(operation.charAt(0)) < 0) {
            throw new Failure("Invalid interpolation expression");
        }
        String argument = operation.substring(1);
        Binding binding = find(name);
        boolean present = binding != null && !(emptyCounts && binding.value().isEmpty());
        switch (operation.charAt(0)) {
            case '-' -> {
                if (present) {
                    return resolved(name, binding);
                }
                refer(name, Outcome.DEFAULTED, null);
                return expand(argument, depth + 1);
            }
            case '+' -> {
                refer(name, Outcome.ALTERNATE, present ? binding : null);
                return present ? expand(argument, depth + 1) : "";
            }
            default -> {
                if (present) {
                    return resolved(name, binding);
                }
                // The author's message is not repeated: it is free text and may be sensitive.
                refer(name, Outcome.REQUIRED_MISSING, null);
                throw new Failure("Required variable " + name + " is not set");
            }
        }
    }

    private String plain(String name) throws Failure {
        Binding binding = find(name);
        if (binding == null) {
            refer(name, Outcome.MISSING, null);
            return "";
        }
        return resolved(name, binding);
    }

    private String resolved(String name, Binding binding) {
        refer(name, Outcome.RESOLVED, binding);
        return binding.value();
    }

    private void refer(String name, Outcome outcome, Binding binding) {
        references.add(reference(name, outcome, binding));
    }

    /** Records a lookup, carrying sensitivity over from the value found. */
    public static Reference reference(String name, Outcome outcome, Binding binding) {
        return new Reference(name, outcome, binding == null ? null : binding.source(),
                SensitiveNames.matches(name) || (binding != null && binding.sensitive()));
    }

    private Binding find(String name) throws Failure {
        Binding binding = lookup.find(name);
        if (binding == null && name.startsWith("COMPOSE_")) {
            // Compose supplies some of these itself, for example COMPOSE_PROJECT_NAME.
            throw new Failure("Value of " + name + " is determined by Compose and is not modelled");
        }
        if (binding != null && binding.value() == null) {
            throw new Failure("Value of " + name + " cannot be determined");
        }
        return binding;
    }

    private static int closingBrace(String text, int from) throws Failure {
        int depth = 1;
        for (int i = from; i < text.length(); i++) {
            if (text.startsWith("${", i)) {
                depth++;
                i++;
            } else if (text.charAt(i) == '}' && --depth == 0) {
                return i;
            }
        }
        throw new Failure("Invalid interpolation expression");
    }

    private static int nameEnd(String text, int from) {
        int i = from;
        while (i < text.length() && isNameChar(text.charAt(i), i == from)) {
            i++;
        }
        return i;
    }

    private static boolean isNameChar(char c, boolean first) {
        return c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (!first && c >= '0' && c <= '9');
    }

    private static final class Failure extends Exception {
        Failure(String message) {
            super(message, null, false, false);
        }
    }
}
