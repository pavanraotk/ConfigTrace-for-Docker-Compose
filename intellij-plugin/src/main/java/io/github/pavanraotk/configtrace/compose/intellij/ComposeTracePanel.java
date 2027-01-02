package io.github.pavanraotk.configtrace.compose.intellij;

import com.intellij.icons.AllIcons;
import com.intellij.ide.trustedProjects.TrustedProjects;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.ui.SimpleToolWindowPanel;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorNotificationPanel;
import com.intellij.ui.InlineBanner;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.EnvironmentUtil;
import com.intellij.util.ui.JBUI;
import io.github.pavanraotk.configtrace.compose.adapter.AnalysisRunner;
import io.github.pavanraotk.configtrace.compose.adapter.ComposeCli;
import io.github.pavanraotk.configtrace.compose.adapter.ProcessEnvironment;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import io.github.pavanraotk.configtrace.compose.core.report.Explanation;
import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import io.github.pavanraotk.configtrace.compose.core.report.MatrixReport;
import io.github.pavanraotk.configtrace.compose.core.report.VariableGroup;
import io.github.pavanraotk.configtrace.compose.core.resolution.ComposeFiles;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.table.TableRowSorter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;

/** The tool window: inputs, search and filters, service matrix, explanation and diagnostics. */
final class ComposeTracePanel extends SimpleToolWindowPanel implements Disposable {

    /** States what the analysis never covers, not that a difference was found. */
    static final String SCOPE_NOTICE = "Analysis of the selected Compose files and interpolation inputs. Image defaults, "
            + "entrypoint changes and docker compose run options are not evaluated, so a running container may have other values.";
    private static final String TOGGLE_GROUP = "configtrace.toggleGroup";

    private static final Duration COMPOSE_TIMEOUT = Duration.ofSeconds(15);

    private final Project project;
    private final TraceSettings settings;
    private final Supplier<Map<String, String>> ideEnvironment;

    private final Set<String> revealed = new HashSet<>();
    private final MatrixTableModel tableModel = new MatrixTableModel(revealed);
    private final JBTable table = new JBTable(tableModel);
    private final TableRowSorter<MatrixTableModel> sorter = new TableRowSorter<>(tableModel) {
        /** Sorting would separate the variables from their group's heading. */
        @Override
        public boolean isSortable(int column) {
            return !tableModel.grouped() && super.isSortable(column);
        }
    };
    private final SearchTextField search = new SearchTextField(false);
    private final JBCheckBox differentFilter = new JBCheckBox("Different");
    private final JBCheckBox missingFilter = new JBCheckBox("Missing");
    private final JBCheckBox unknownFilter = new JBCheckBox("Unknown");
    private final JBLabel inputsLabel = new JBLabel();
    private final JBLabel summaryLabel = new JBLabel();
    private final DefaultListModel<Explanation.Line> explanationModel = new DefaultListModel<>();
    private final DefaultListModel<Explanation.Line> diagnosticsModel = new DefaultListModel<>();
    private final JBList<Explanation.Line> diagnosticsList;

    /** Explicit --env-file choices, in order. Kept for this session only. */
    private final List<Path> interpolationFiles = new ArrayList<>();
    private Path composeFile;
    private Result result;
    private int generation;
    private boolean disposed;

    /** What one analysis used and found. */
    record Result(ResolutionContext context, boolean usedIdeEnvironment, Matrix matrix, List<Diagnostic> diagnostics) {}

    ComposeTracePanel(Project project) {
        this(project, initialFile(project), EnvironmentUtil::getEnvironmentMap);
    }

    ComposeTracePanel(Project project, @Nullable Path composeFile, Supplier<Map<String, String>> ideEnvironment) {
        super(true, true);
        this.project = project;
        this.settings = new TraceSettings(project);
        this.composeFile = composeFile;
        this.ideEnvironment = ideEnvironment;

        tableModel.setGrouped(settings.grouped());
        table.setRowSorter(sorter);
        table.setDefaultRenderer(Object.class, new MatrixCellRenderer());
        table.setShowGrid(false);
        table.setCellSelectionEnabled(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getSelectionModel().addListSelectionListener(e -> explainSelection());
        table.getColumnModel().getSelectionModel().addListSelectionListener(e -> explainSelection());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (clickedHeading(e)) {
                    return;
                }
                if (e.getClickCount() == 2 && selectedCell() instanceof Matrix.Cell cell
                        && cell.variable() != null && cell.variable().winner() != null) {
                    navigate(cell.variable().winner().location());
                }
            }
        });
        toggleGroupsWithEnter();
        missingFilter.setToolTipText("Variables that are unset or absent in at least one service");
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                applyFilters();
            }
        });

        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        filters.add(search);
        filters.add(new JBLabel("Show only:"));
        for (JBCheckBox filter : List.of(differentFilter, missingFilter, unknownFilter)) {
            filter.addActionListener(e -> applyFilters());
            filters.add(filter);
        }
        JPanel info = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(16), 0));
        info.add(inputsLabel);
        info.add(summaryLabel);
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(JBUI.Borders.empty(4, 8));
        header.add(info, BorderLayout.NORTH);
        header.add(filters, BorderLayout.SOUTH);

        JBSplitter details = new JBSplitter(true, 0.6f);
        details.setFirstComponent(new JBScrollPane(list(explanationModel, "Select a value to see where it comes from")));
        diagnosticsList = list(diagnosticsModel, "No diagnostics");
        details.setSecondComponent(new JBScrollPane(diagnosticsList));
        JBSplitter splitter = new JBSplitter(false, 0.6f);
        splitter.setFirstComponent(new JBScrollPane(table));
        splitter.setSecondComponent(details);

        JPanel content = new JPanel(new BorderLayout());
        JPanel top = new JPanel(new BorderLayout());
        top.add(new InlineBanner(SCOPE_NOTICE, EditorNotificationPanel.Status.Info).showCloseButton(false), BorderLayout.NORTH);
        top.add(header, BorderLayout.CENTER);
        content.add(top, BorderLayout.NORTH);
        content.add(splitter, BorderLayout.CENTER);
        setContent(content);
        setToolbar(createToolbar().getComponent());
        updateInputsLabel(null);
    }

    private static @Nullable Path initialFile(Project project) {
        Path saved = new TraceSettings(project).composeFile();
        if (saved != null && Files.isRegularFile(saved)) {
            return saved;
        }
        VirtualFile folder = ProjectUtil.guessProjectDir(project);
        return folder == null || !folder.isInLocalFileSystem()
                ? null : ComposeFiles.defaultFile(folder.toNioPath(), LocalFiles::read).orElse(null);
    }

    private JBList<Explanation.Line> list(DefaultListModel<Explanation.Line> model, String emptyText) {
        JBList<Explanation.Line> list = new WrappingLineList(model);
        list.getEmptyText().setText(emptyText);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) {
                    navigate(list.getSelectedValue().location());
                }
            }
        });
        return list;
    }

    private ActionToolbar createToolbar() {
        DefaultActionGroup group = new DefaultActionGroup();
        group.add(action("Refresh", "Analyse the saved files again", AllIcons.Actions.Refresh, this::refresh));
        group.add(action("Choose Compose File…", "Analyse a different Compose file", AllIcons.Actions.MenuOpen, this::chooseComposeFile));
        group.add(toggle("Include Override File", "Merge compose.override.yaml, as docker compose up does",
                AllIcons.Actions.SplitVertically, settings::includeOverride, this::setIncludeOverride));
        group.addSeparator();
        group.add(action("Add Interpolation File…", "Add an --env-file. Later files win, and .env is no longer used",
                AllIcons.General.Add, this::chooseInterpolationFile));
        group.add(action("Use Default .env", "Remove added interpolation files", AllIcons.Actions.Rollback, () -> setInterpolationFiles(List.of())));
        group.add(toggle("Use IntelliJ's Environment Variables",
                "Let IntelliJ's own variables take part in interpolation. They can differ from your terminal's",
                AllIcons.General.User, settings::useIdeEnvironment, this::setUseIdeEnvironment));
        group.addSeparator();
        group.add(toggle("Group by Prefix", "Group variables whose names start the same way, such as DB_",
                AllIcons.Actions.GroupByPrefix, settings::grouped, this::setGrouped));
        group.add(action("Expand All", "Open every group", AllIcons.Actions.Expandall, this::expandAll, this::canFold));
        group.add(action("Collapse All", "Close every group", AllIcons.Actions.Collapseall, this::collapseAll, this::canFold));
        group.addSeparator();
        DumbAwareAction copy = action("Copy as Markdown", "Copy the selected rows, or all that match the search and filters, with sensitive values masked",
                AllIcons.Actions.Copy, this::copy);
        copy.registerCustomShortcutSet(CommonShortcuts.getCopy(), table, this);
        group.add(copy);
        group.add(action("Reveal or Mask Selected Values", "Show or hide sensitive values in the selected rows",
                AllIcons.Actions.Show, this::toggleReveal));

        ActionToolbar toolbar = ActionManager.getInstance().createActionToolbar("ConfigTraceCompose", group, false);
        toolbar.setTargetComponent(this);
        return toolbar;
    }

    private static DumbAwareAction action(String text, String description, Icon icon, Runnable runnable) {
        return action(text, description, icon, runnable, () -> true);
    }

    private static DumbAwareAction action(
            String text, String description, Icon icon, Runnable runnable, Supplier<Boolean> enabled) {
        return new DumbAwareAction(text, description, icon) {
            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(enabled.get());
            }

            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                runnable.run();
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        };
    }

    private static ToggleAction toggle(
            String text, String description, Icon icon, Supplier<Boolean> state, Consumer<Boolean> change) {
        return new ToggleAction(text, description, icon) {
            @Override
            public boolean isSelected(@NotNull AnActionEvent e) {
                return state.get();
            }

            @Override
            public void setSelected(@NotNull AnActionEvent e, boolean selected) {
                change.accept(selected);
            }

            @Override
            public boolean isDumbAware() {
                return true;
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        };
    }

    /** Re-reads the files and rebuilds the matrix in a cancellable background task. */
    void refresh() {
        int current = ++generation;
        if (composeFile == null) {
            table.getEmptyText().setText("No Compose file found in the project folder. Choose one from the toolbar.");
            return;
        }
        Path file = composeFile;
        List<Path> envFiles = List.copyOf(interpolationFiles);
        boolean includeOverride = settings.includeOverride();
        boolean useIdeEnvironment = settings.useIdeEnvironment();
        table.getEmptyText().setText("Analysing…");

        new Task.Backgroundable(project, "Analysing Docker Compose environment", true) {
            private Result analysed;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                analysed = analyse(file, includeOverride, envFiles, useIdeEnvironment, indicator);
            }

            @Override
            public void onSuccess() {
                if (!disposed && current == generation) {
                    show(analysed);
                }
            }

            @Override
            public void onCancel() {
                if (!disposed && current == generation) {
                    table.getEmptyText().setText("Analysis cancelled");
                }
            }
        }.queue();
    }

    private Result analyse(
            Path file, boolean includeOverride, List<Path> envFiles, boolean useIdeEnvironment, ProgressIndicator indicator) {
        Optional<Path> override = includeOverride ? ComposeFiles.defaultOverride(file, LocalFiles::read) : Optional.empty();
        Map<String, String> environment = ideEnvironment.get();
        ResolutionContext context = new ResolutionContext(
                Stream.concat(Stream.of(file), override.stream()).toList(), envFiles,
                useIdeEnvironment ? environment : ProcessEnvironment.requiredOnly(environment));

        ComposeCli cli = null;
        String skipped = null;
        if (!TrustedProjects.isProjectTrusted(project)) {
            skipped = "Docker Compose is not run in untrusted projects";
        } else {
            Optional<Path> docker = LocalFiles.findExecutable("docker", environment);
            if (docker.isPresent()) {
                cli = new ComposeCli(docker.get(), COMPOSE_TIMEOUT);
            } else {
                skipped = "the docker command was not found";
            }
        }
        AnalysisRunner.Outcome outcome = AnalysisRunner.run(context, LocalFiles::read, cli, skipped, indicator::isCanceled);
        indicator.checkCanceled();
        List<Diagnostic> diagnostics = new ArrayList<>(unsavedFiles(outcome.files()));
        diagnostics.addAll(outcome.analysis().diagnostics());
        return new Result(context, useIdeEnvironment, Matrix.of(outcome.analysis()), diagnostics);
    }

    private static List<Diagnostic> unsavedFiles(Set<Path> files) {
        return ApplicationManager.getApplication().runReadAction((Computable<List<Diagnostic>>) () -> files.stream().sorted()
                .filter(path -> {
                    VirtualFile file = LocalFileSystem.getInstance().findFileByNioFile(path);
                    return file != null && FileDocumentManager.getInstance().isFileModified(file);
                })
                .map(path -> Diagnostic.warning(Diagnostic.Code.UNSUPPORTED,
                        "Unsaved changes are not included; save the file and refresh", new SourceLocation(path.toString(), 1)))
                .toList());
    }

    private void show(Result analysed) {
        result = analysed;
        tableModel.setMatrix(analysed.matrix());
        sizeStatusColumn();
        applyFilters();
        explainSelection();
        updateInputsLabel(analysed);

        diagnosticsModel.clear();
        for (Diagnostic d : analysed.diagnostics()) {
            diagnosticsModel.addElement(new Explanation.Line(
                    d.severity() + (d.location() == null ? "" : " · " + d.location()) + " · " + d.message(), d.location()));
        }
        List<Matrix.Cell> declared = analysed.matrix().rows().stream()
                .flatMap(row -> row.cells().stream()).filter(cell -> cell.variable() != null).toList();
        long verified = declared.stream().filter(cell -> cell.variable().verified()).count();
        summaryLabel.setText(verified + " of " + declared.size() + " values verified by Docker Compose");
        summaryLabel.setIcon(verified == declared.size() ? null : AllIcons.General.Warning);
        table.getEmptyText().setText(analysed.matrix().rows().isEmpty()
                ? "No environment variables found" : "No variables match the current search and filters");
    }

    /** Always states which inputs were used, because they decide the result. */
    private void updateInputsLabel(@Nullable Result shown) {
        if (shown == null) {
            inputsLabel.setText(composeFile == null ? "" : composeFile.getFileName().toString());
            return;
        }
        ResolutionContext context = shown.context();
        inputsLabel.setText(names(context.composeFiles()) + "  ·  Interpolation: "
                + (context.interpolationFiles().isEmpty() ? "default .env" : names(context.interpolationFiles()))
                + (shown.usedIdeEnvironment() ? " + IntelliJ's environment" : ""));
    }

    private static String names(List<Path> files) {
        return String.join(" + ", files.stream().map(file -> file.getFileName().toString()).toList());
    }

    private void applyFilters() {
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        Set<Matrix.Status> statuses = new HashSet<>();
        if (differentFilter.isSelected()) {
            statuses.add(Matrix.Status.DIFFERENT);
        }
        if (unknownFilter.isSelected()) {
            statuses.add(Matrix.Status.UNKNOWN);
        }
        boolean missing = missingFilter.isSelected();
        tableModel.setFilter(row -> {
            // Search names only, never values, so a search cannot confirm a secret.
            if (!row.name().toLowerCase(Locale.ROOT).contains(query)) {
                return false;
            }
            return statuses.isEmpty() && !missing
                    || statuses.contains(row.status(tableModel.masked(row)))
                    || missing && row.missingSomewhere();
        }, !query.isEmpty());
        sorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends MatrixTableModel, ? extends Integer> entry) {
                return tableModel.visible(entry.getIdentifier());
            }
        });
        // Rows that stay visible can still change, such as the count in a group's heading.
        table.repaint();
    }

    void setGrouped(boolean grouped) {
        settings.setGrouped(grouped);
        sorter.setSortKeys(null);
        tableModel.setGrouped(grouped);
        sizeStatusColumn();
        applyFilters();
        explainSelection();
    }

    /** Group summaries need more room than a single status. */
    private void sizeStatusColumn() {
        table.getColumnModel().getColumn(table.convertColumnIndexToView(tableModel.getColumnCount() - 1))
                .setPreferredWidth(JBUI.scale(tableModel.grouped() ? 220 : 75));
    }

    /** A search opens every group, so there is nothing to open or close until it is cleared. */
    private boolean canFold() {
        return tableModel.grouped() && !tableModel.searching();
    }

    void expandAll() {
        tableModel.expandAll();
        applyFilters();
    }

    void collapseAll() {
        tableModel.collapseAll();
        applyFilters();
    }

    private void toggle(VariableGroup group) {
        if (canFold()) {
            tableModel.toggle(group);
            applyFilters();
        }
    }

    /** Opens or closes a group by a click on its arrow or a double-click elsewhere, as in IntelliJ's trees. */
    private boolean clickedHeading(MouseEvent e) {
        int row = table.rowAtPoint(e.getPoint());
        int column = table.columnAtPoint(e.getPoint());
        VariableGroup group = row < 0 || column < 0 ? null : tableModel.heading(table.convertRowIndexToModel(row));
        if (group == null) {
            return false;
        }
        boolean onArrow = table.convertColumnIndexToModel(column) == 0
                && e.getX() - table.getCellRect(row, column, false).x <= JBUI.scale(20);
        if (e.getButton() == MouseEvent.BUTTON1 && (onArrow || e.getClickCount() == 2)) {
            toggle(group);
        }
        return true;
    }

    /** Enter opens or closes the selected group. On a variable it keeps its usual meaning. */
    private void toggleGroupsWithEnter() {
        KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
        InputMap keys = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        Object usualKey = keys.get(enter);
        Action usual = usualKey == null ? null : table.getActionMap().get(usualKey);
        keys.put(enter, TOGGLE_GROUP);
        table.getActionMap().put(TOGGLE_GROUP, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                VariableGroup group = selectedHeading();
                if (group != null) {
                    toggle(group);
                } else if (usual != null) {
                    usual.actionPerformed(e);
                }
            }
        });
    }

    private @Nullable VariableGroup selectedHeading() {
        int row = table.getSelectedRow();
        return row < 0 || row >= table.getRowCount() ? null : tableModel.heading(table.convertRowIndexToModel(row));
    }

    private @Nullable Matrix.Cell selectedCell() {
        int row = table.getSelectedRow();
        int column = table.getSelectedColumn();
        return row < 0 || column < 0 || row >= table.getRowCount() || column >= table.getColumnCount() ? null
                : tableModel.cellAt(table.convertRowIndexToModel(row), table.convertColumnIndexToModel(column));
    }

    private void explainSelection() {
        explanationModel.clear();
        VariableGroup group = selectedHeading();
        if (group != null) {
            explanationModel.addElement(new Explanation.Line(
                    group.rows().size() + " variables with names starting with " + group.prefix(), null));
            explanationModel.addElement(new Explanation.Line(tableModel.summary(group), null));
            explanationModel.addElement(new Explanation.Line(
                    "Grouped by name only. Docker Compose does not treat them as related", null));
            return;
        }
        Matrix.Cell cell = selectedCell();
        if (cell != null) {
            Matrix.Row row = tableModel.row(table.convertRowIndexToModel(table.getSelectedRow()));
            Explanation.of(row, cell, revealed.contains(row.name())).forEach(explanationModel::addElement);
        }
    }

    private void navigate(@Nullable SourceLocation location) {
        if (location == null) {
            return;
        }
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(location.path()));
        if (file != null) {
            new OpenFileDescriptor(project, file, location.line() - 1, 0).navigate(true);
        }
    }

    private void chooseComposeFile() {
        VirtualFile chosen = chooseFile();
        if (chosen != null) {
            composeFile = chosen.toNioPath();
            settings.setComposeFile(composeFile);
            interpolationFiles.clear();
            revealed.clear();
            tableModel.expandAll();
            refresh();
        }
    }

    private void chooseInterpolationFile() {
        VirtualFile chosen = chooseFile();
        if (chosen != null) {
            List<Path> files = new ArrayList<>(interpolationFiles);
            files.add(chosen.toNioPath());
            setInterpolationFiles(files);
        }
    }

    private @Nullable VirtualFile chooseFile() {
        VirtualFile start = composeFile == null ? ProjectUtil.guessProjectDir(project)
                : LocalFileSystem.getInstance().findFileByNioFile(composeFile);
        VirtualFile chosen = FileChooser.chooseFile(chooserDescriptor(), project, start);
        return chosen != null && chosen.isInLocalFileSystem() ? chosen : null;
    }

    /** Env files are often hidden and have no fixed extension. The native macOS dialog ignores the hidden files option. */
    static FileChooserDescriptor chooserDescriptor() {
        FileChooserDescriptor descriptor = FileChooserDescriptorFactory.singleFile().withShowHiddenFiles(true)
                // IntelliJ's dialog can also browse containers, but only local files are supported.
                .withFileFilter(VirtualFile::isInLocalFileSystem);
        descriptor.setForcedToUseIdeaFileChooser(true);
        return descriptor;
    }

    void setInterpolationFiles(List<Path> files) {
        List<Path> copy = List.copyOf(files);
        interpolationFiles.clear();
        interpolationFiles.addAll(copy);
        refresh();
    }

    void setIncludeOverride(boolean include) {
        settings.setIncludeOverride(include);
        refresh();
    }

    void setUseIdeEnvironment(boolean use) {
        settings.setUseIdeEnvironment(use);
        refresh();
    }

    void copy() {
        int[] selected = table.getSelectedRows();
        // A heading stands for its group, so a closed group is not silently left out. A variable is copied once.
        Set<Matrix.Row> rows = new LinkedHashSet<>();
        for (int i = 0; i < (selected.length > 0 ? selected.length : table.getRowCount()); i++) {
            rows.addAll(tableModel.matchingRows(table.convertRowIndexToModel(selected.length > 0 ? selected[i] : i)));
        }
        if (!rows.isEmpty()) {
            CopyPasteManager.getInstance().setContents(
                    new StringSelection(MatrixReport.markdown(tableModel.services(), List.copyOf(rows))));
        }
    }

    void toggleReveal() {
        for (int viewRow : table.getSelectedRows()) {
            Matrix.Row row = tableModel.row(table.convertRowIndexToModel(viewRow));
            // A heading is skipped: revealing must name each variable, not a group that may be closed.
            if (row != null && row.sensitive() && !revealed.remove(row.name())) {
                revealed.add(row.name());
            }
        }
        // A revealed row shows its real status, so it can start or stop matching a filter.
        applyFilters();
        table.repaint();
        explainSelection();
    }

    @TestOnly
    JBTable table() {
        return table;
    }

    @TestOnly
    SearchTextField search() {
        return search;
    }

    @TestOnly
    JBCheckBox differentFilter() {
        return differentFilter;
    }

    @TestOnly
    JBCheckBox missingFilter() {
        return missingFilter;
    }

    @TestOnly
    JBList<Explanation.Line> diagnosticsList() {
        return diagnosticsList;
    }

    @TestOnly
    Result result() {
        return result;
    }

    @TestOnly
    String inputs() {
        return inputsLabel.getText();
    }

    @TestOnly
    List<Explanation.Line> explanation() {
        return java.util.Collections.list(explanationModel.elements());
    }

    @Override
    public void dispose() {
        disposed = true;
        revealed.clear();
        explanationModel.clear();
    }
}
