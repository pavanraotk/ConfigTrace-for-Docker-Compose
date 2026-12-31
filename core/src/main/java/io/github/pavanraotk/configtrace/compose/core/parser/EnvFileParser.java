package io.github.pavanraotk.configtrace.compose.core.parser;

import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import java.util.ArrayList;
import java.util.List;

/** Parses the dotenv dialect used by Compose, recording the line of every entry. */
public final class EnvFileParser {

    private final String path;
    private final String text;
    private final List<EnvFile.Entry> entries = new ArrayList<>();
    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private int position;
    private int line = 1;
    private String unsupported;

    private EnvFileParser(String path, String text) {
        this.path = path;
        this.text = text;
    }

    public static EnvFile parse(String path, String content) {
        String text = content.replace("\r\n", "\n");
        return new EnvFileParser(path, text.startsWith("\uFEFF") ? text.substring(1) : text).parse();
    }

    private EnvFile parse() {
        while (position < text.length()) {
            if (!parseLine()) {
                // Compose rejects the whole file here, so nothing after this point can be trusted.
                return new EnvFile(entries, diagnostics, false);
            }
        }
        return new EnvFile(entries, diagnostics, true);
    }

    private boolean parseLine() {
        int start = position;
        int end = lineEnd(position);
        SourceLocation location = new SourceLocation(path, line);
        String current = text.substring(start, end);
        if (current.isBlank() || current.stripLeading().startsWith("#")) {
            advance(end);
            return true;
        }

        int separator = separator(current);
        String name = (separator < 0 ? current : current.substring(0, separator)).strip();
        if (name.startsWith("export ") || name.startsWith("export\t")) {
            name = name.substring(7).strip();
        }
        if (name.isEmpty() || name.chars().anyMatch(Character::isWhitespace)) {
            return fail("Invalid variable name", location);
        }
        if (separator < 0) {
            entries.add(new EnvFile.Entry(name, null, false, null, location));
            advance(end);
            return true;
        }

        position = start + separator + 1;
        while (position < end && isBlank(text.charAt(position))) {
            position++;
        }
        unsupported = null;
        char first = position < end ? text.charAt(position) : '\n';
        String template;
        if (first == '"' || first == '\'') {
            template = quoted(first);
            if (template == null) {
                return fail("Unterminated quoted value", location);
            }
        } else {
            template = unquoted(text.substring(position, end));
            advance(end);
        }
        entries.add(new EnvFile.Entry(
                name, unsupported == null ? template : null, first == '\'', unsupported, location));
        if (unsupported != null) {
            diagnostics.add(Diagnostic.warning(
                    Diagnostic.Code.UNSUPPORTED, unsupported + " (" + name + ")", location));
        }
        return true;
    }

    private String unquoted(String value) {
        if (value.startsWith("#") || value.contains("\\$")) {
            unsupported = "Ambiguous unquoted value";
            return null;
        }
        for (int i = 1; i < value.length(); i++) {
            if (value.charAt(i) == '#' && isBlank(value.charAt(i - 1))) {
                return value.substring(0, i).strip();
            }
        }
        return value.strip();
    }

    /** Reads a quoted value, which may span lines, and moves past the rest of its last line. */
    private String quoted(char quote) {
        StringBuilder out = new StringBuilder();
        for (int i = position + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == quote) {
                advance(lineEnd(i));
                return out.toString();
            }
            if (c != '\\' || i + 1 == text.length()) {
                out.append(c);
                continue;
            }
            char escaped = text.charAt(++i);
            if (quote == '\'') {
                out.append(escaped == '\'' ? "'" : "\\" + escaped);
                continue;
            }
            switch (escaped) {
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case '"', '\\' -> out.append(escaped);
                case '$' -> out.append("$$"); // Still a template: keep the dollar sign escaped.
                default -> unsupported = "Unsupported escape sequence";
            }
        }
        return null;
    }

    private boolean fail(String message, SourceLocation location) {
        diagnostics.add(Diagnostic.error(Diagnostic.Code.INVALID_SYNTAX, message, location));
        return false;
    }

    /** Moves to the line after {@code end}, counting the lines passed. */
    private void advance(int end) {
        int next = Math.min(end + 1, text.length());
        line += (int) text.substring(lineStart(), next).chars().filter(c -> c == '\n').count();
        position = next;
    }

    private int lineStart() {
        return text.lastIndexOf('\n', position - 1) + 1;
    }

    private int lineEnd(int from) {
        int end = text.indexOf('\n', from);
        return end < 0 ? text.length() : end;
    }

    private static int separator(String current) {
        for (int i = 0; i < current.length(); i++) {
            if (current.charAt(i) == '=' || current.charAt(i) == ':') {
                return i;
            }
        }
        return -1;
    }

    private static boolean isBlank(char c) {
        return c == ' ' || c == '\t';
    }
}
