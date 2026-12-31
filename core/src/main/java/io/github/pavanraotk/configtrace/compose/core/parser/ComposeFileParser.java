package io.github.pavanraotk.configtrace.compose.core.parser;

import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic.Code;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import io.github.pavanraotk.configtrace.compose.core.parser.ComposeModel.Entry;
import io.github.pavanraotk.configtrace.compose.core.parser.ComposeModel.EnvFileReference;
import io.github.pavanraotk.configtrace.compose.core.parser.ComposeModel.Expression;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.api.lowlevel.Compose;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;

/**
 * Reads service environment declarations and their line numbers from a Compose file.
 *
 * <p>Uses only SnakeYAML Engine's node tree, so no objects are constructed from the document.
 * Anything outside the supported subset produces a diagnostic and marks the service incomplete.
 */
public final class ComposeFileParser {

    private static final int MAX_CODE_POINTS = 2_000_000;
    private static final int MAX_DEPTH = 50;

    private static final Pattern NULL = Pattern.compile("|~|null|Null|NULL");
    private static final Pattern BOOLEAN = Pattern.compile("true|True|TRUE|false|False|FALSE");
    /** Numbers whose text Compose reproduces unchanged. */
    private static final Pattern STABLE_NUMBER = Pattern.compile("-?(0|[1-9]\\d{0,14})|-?(0|[1-9]\\d{0,5})\\.\\d{0,5}[1-9]");
    /** Other plain scalars Compose may rewrite: 1.50 becomes 1.5, 0755 becomes 493, and dates are reformatted. */
    private static final Pattern REWRITTEN = Pattern.compile(
            "[-+]?(\\.\\d[\\d_]*|\\d[\\d_]*(\\.[\\d_]*)?)([eE][-+]?\\d+)?"
                    + "|[-+]?0[xXoObB].*|[-+]?\\.(inf|Inf|INF)|\\.(nan|NaN|NAN)|\\d{4}-\\d{1,2}-\\d{1,2}.*");

    private final String path;
    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private boolean nativeCheckAllowed = true;
    private boolean readable;
    private boolean complete;
    private final boolean override;

    private ComposeFileParser(String path, boolean override) {
        this.path = path;
        this.override = override;
    }

    /** @param override true for the second and later files, which Compose allows to be empty */
    public static ComposeModel parse(String path, String content, boolean override) {
        return new ComposeFileParser(path, override).parse(content);
    }

    private ComposeModel parse(String content) {
        List<ComposeModel.Service> services = new ArrayList<>();
        Node root = load(content);
        if (root instanceof MappingNode mapping) {
            readRoot(mapping, services);
        } else if (root != null && !(override && isNull(root))) {
            readable = false;
            diagnostics.add(Diagnostic.error(Code.INVALID_SYNTAX, "Top level is not a mapping", at(root)));
        }
        return new ComposeModel(services, diagnostics, nativeCheckAllowed && readable);
    }

    private Node load(String content) {
        LoadSettings settings = LoadSettings.builder()
                .setLabel("compose")
                .setMaxAliasesForCollections(50)
                .setCodePointLimit(MAX_CODE_POINTS)
                .build();
        try {
            List<Node> documents = new ArrayList<>();
            new Compose(settings).composeAllFromString(content).forEach(documents::add);
            readable = documents.size() == 1 || (override && documents.isEmpty());
            if (override && documents.isEmpty()) {
                return null;
            }
            if (documents.size() == 1) {
                return documents.get(0);
            }
            diagnostics.add(Diagnostic.error(
                    documents.isEmpty() ? Code.INVALID_SYNTAX : Code.UNSUPPORTED,
                    documents.isEmpty() ? "File is empty" : "Multi-document YAML is not supported",
                    new SourceLocation(path, 1)));
        } catch (MarkedYamlEngineException e) {
            // The exception text can quote file content, so only the position is reported.
            int line = e.getProblemMark().map(Mark::getLine).orElse(0) + 1;
            diagnostics.add(Diagnostic.error(Code.INVALID_SYNTAX, "Invalid YAML", new SourceLocation(path, line)));
        } catch (YamlEngineException e) {
            diagnostics.add(Diagnostic.error(Code.INVALID_SYNTAX, "Invalid YAML", new SourceLocation(path, 1)));
        }
        return null;
    }

    private void readRoot(MappingNode root, List<ComposeModel.Service> services) {
        for (NodeTuple tuple : root.getValue()) {
            String key = text(tuple.getKeyNode());
            if ("include".equals(key)) {
                nativeCheckAllowed = false;
                unsupported("include is not supported; services from included files are not shown", tuple.getKeyNode());
            } else if ("<<".equals(key)) {
                unsupported("YAML merge keys are not supported", tuple.getKeyNode());
            } else if ("services".equals(key)) {
                if (tuple.getValueNode() instanceof MappingNode mapping) {
                    for (NodeTuple service : mapping.getValue()) {
                        readService(service, services);
                    }
                } else {
                    unsupported("services is not a mapping", tuple.getKeyNode());
                }
            }
        }
    }

    private void readService(NodeTuple tuple, List<ComposeModel.Service> services) {
        String name = text(tuple.getKeyNode());
        if (name == null || name.equals("<<")) {
            unsupported("Unsupported service key", tuple.getKeyNode());
            return;
        }
        List<EnvFileReference> envFiles = new ArrayList<>();
        List<Entry> environment = new ArrayList<>();
        List<Expression> expressions = new ArrayList<>();
        boolean serviceComplete = true;
        boolean environmentComplete = true;
        boolean envFilesComplete = true;

        if (isNull(tuple.getValueNode())) {
            // Valid in an override file, where it changes nothing.
        } else if (!(tuple.getValueNode() instanceof MappingNode service) || isShared(service)) {
            unsupported("Service " + name + " uses an anchor, alias, tag or non-mapping definition", tuple.getKeyNode());
            serviceComplete = false;
        } else {
            for (NodeTuple field : service.getValue()) {
                String key = text(field.getKeyNode());
                complete = true;
                if ("extends".equals(key)) {
                    nativeCheckAllowed = false;
                    unsupported("extends is not supported (service " + name + ")", field.getKeyNode());
                    serviceComplete = false;
                } else if (key == null || key.equals("<<")) {
                    unsupported("YAML merge keys are not supported (service " + name + ")", field.getKeyNode());
                    serviceComplete = false;
                } else if (key.equals("environment")) {
                    readEnvironment(field.getValueNode(), environment);
                    environmentComplete = complete;
                } else if (key.equals("env_file")) {
                    readEnvFiles(field.getValueNode(), envFiles);
                    envFilesComplete = complete;
                }
                collectExpressions("services." + name + "." + key, field.getValueNode(), at(field.getKeyNode()), expressions, 0);
            }
        }
        services.add(new ComposeModel.Service(name, envFiles, environment, expressions,
                serviceComplete && environmentComplete, serviceComplete && envFilesComplete));
    }

    private void readEnvironment(Node node, List<Entry> entries) {
        if (isShared(node)) {
            unsupported("Anchors, aliases and tags are not supported in environment", node);
        } else if (node instanceof MappingNode mapping) {
            Set<String> seen = new HashSet<>();
            for (NodeTuple tuple : mapping.getValue()) {
                String name = text(tuple.getKeyNode());
                if (name == null || name.equals("<<")) {
                    unsupported("YAML merge keys are not supported in environment", tuple.getKeyNode());
                } else if (!seen.add(name)) {
                    diagnostics.add(Diagnostic.error(Code.INVALID_SYNTAX, "Duplicate key " + name, at(tuple.getKeyNode())));
                    entries.add(new Entry(name, null, true, at(tuple.getKeyNode())));
                } else {
                    entries.add(mapEntry(name, tuple));
                }
            }
        } else if (node instanceof SequenceNode sequence) {
            for (Node item : sequence.getValue()) {
                if (item instanceof ScalarNode scalar && !isShared(item) && isText(scalar)) {
                    entries.add(new Entry(null, scalar.getValue(), false, at(item)));
                } else {
                    unsupported("Unsupported environment list item", item);
                }
            }
        } else if (!isNull(node)) {
            unsupported("Unsupported environment definition", node);
        }
    }

    private Entry mapEntry(String name, NodeTuple tuple) {
        SourceLocation location = at(tuple.getKeyNode());
        Node value = tuple.getValueNode();
        if (!isShared(value) && value instanceof ScalarNode scalar) {
            if (isNull(scalar)) {
                return new Entry(name, null, false, location);
            }
            if (isText(scalar) || STABLE_NUMBER.matcher(scalar.getValue()).matches()) {
                return new Entry(name, scalar.getValue(), false, location);
            }
            if (BOOLEAN.matcher(scalar.getValue()).matches()) {
                return new Entry(name, scalar.getValue().toLowerCase(java.util.Locale.ROOT), false, location);
            }
            diagnostics.add(Diagnostic.warning(Code.UNSUPPORTED,
                    "Compose may rewrite or reject this unquoted value; quote it to keep it as written (" + name + ")", location));
        } else {
            diagnostics.add(Diagnostic.warning(Code.UNSUPPORTED, "Unsupported value for " + name, location));
        }
        return new Entry(name, null, true, location);
    }

    private void readEnvFiles(Node node, List<EnvFileReference> files) {
        if (isShared(node)) {
            unsupported("Anchors, aliases and tags are not supported in env_file", node);
        } else if (node instanceof SequenceNode sequence) {
            sequence.getValue().forEach(item -> readEnvFile(item, files));
        } else {
            readEnvFile(node, files);
        }
    }

    private void readEnvFile(Node node, List<EnvFileReference> files) {
        if (node instanceof ScalarNode scalar && !isShared(node) && isText(scalar)) {
            files.add(new EnvFileReference(scalar.getValue(), true, at(node)));
            return;
        }
        if (node instanceof MappingNode mapping && !isShared(node)) {
            String file = null;
            boolean required = true;
            boolean supported = true;
            for (NodeTuple tuple : mapping.getValue()) {
                String key = text(tuple.getKeyNode());
                String value = text(tuple.getValueNode());
                if ("path".equals(key)) {
                    file = value;
                } else if ("required".equals(key) && value != null && BOOLEAN.matcher(value).matches()) {
                    required = Boolean.parseBoolean(value);
                } else {
                    supported = false; // Includes format: raw, which changes how the file is parsed.
                }
            }
            if (file != null && supported) {
                files.add(new EnvFileReference(file, required, at(node)));
                return;
            }
        }
        unsupported("Unsupported env_file entry", node);
    }

    private void collectExpressions(String yamlPath, Node node, SourceLocation location, List<Expression> out, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        if (node instanceof ScalarNode scalar) {
            if (scalar.getValue().contains("$")) {
                out.add(new Expression(yamlPath, scalar.getValue(), location));
            }
        } else if (node instanceof SequenceNode sequence) {
            for (int i = 0; i < sequence.getValue().size(); i++) {
                Node item = sequence.getValue().get(i);
                collectExpressions(yamlPath + "[" + i + "]", item, at(item), out, depth + 1);
            }
        } else if (node instanceof MappingNode mapping) {
            for (NodeTuple tuple : mapping.getValue()) {
                collectExpressions(yamlPath + "." + text(tuple.getKeyNode()), tuple.getValueNode(), at(tuple.getKeyNode()), out, depth + 1);
            }
        }
    }

    private void unsupported(String message, Node node) {
        diagnostics.add(Diagnostic.warning(Code.UNSUPPORTED, message, at(node)));
        complete = false;
    }

    /** True for anchored or aliased nodes and for explicit tags such as {@code !reset}. */
    private static boolean isShared(Node node) {
        return node.getAnchor().isPresent() || !node.getTag().getValue().startsWith("tag:yaml.org,2002:")
                && !node.getTag().getValue().equals("!ENV_VARIABLE");
    }

    private static boolean isNull(Node node) {
        return node instanceof ScalarNode scalar && scalar.getScalarStyle() == ScalarStyle.PLAIN
                && NULL.matcher(scalar.getValue()).matches();
    }

    /** True if Compose treats the scalar as a string, using its own rules rather than the YAML library's. */
    private static boolean isText(ScalarNode scalar) {
        return scalar.getScalarStyle() != ScalarStyle.PLAIN
                || !(NULL.matcher(scalar.getValue()).matches()
                        || BOOLEAN.matcher(scalar.getValue()).matches()
                        || REWRITTEN.matcher(scalar.getValue()).matches());
    }

    private static String text(Node node) {
        return node instanceof ScalarNode scalar && !isShared(node) ? scalar.getValue() : null;
    }

    private SourceLocation at(Node node) {
        return new SourceLocation(path, node.getStartMark().map(Mark::getLine).orElse(0) + 1);
    }
}
