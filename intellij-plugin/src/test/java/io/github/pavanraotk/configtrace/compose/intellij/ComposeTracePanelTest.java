package io.github.pavanraotk.configtrace.compose.intellij;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.InlineBanner;
import com.intellij.util.ui.UIUtil;
import io.github.pavanraotk.configtrace.compose.core.masking.SensitiveNames;
import io.github.pavanraotk.configtrace.compose.core.report.Explanation;
import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.KeyStroke;
import javax.swing.SortOrder;

/** Drives the tool window end to end against the installed Docker Compose, using synthetic files. */
public class ComposeTracePanelTest extends BasePlatformTestCase {

    private static final String SECRET = "synthetic-test-password";

    private Path dir;
    private ComposeTracePanel panel;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = FileUtil.createTempDirectory("compose", null).toPath().toRealPath();
        VfsRootAccess.allowRootAccess(getTestRootDisposable(), dir.toString());
        try (var files = Files.list(Path.of(System.getProperty("configtrace.fixtures"), "two-service"))) {
            for (Path file : files.toList()) {
                Files.copy(file, dir.resolve(file.getFileName()));
            }
        }
        Map<String, String> ide = new HashMap<>(System.getenv());
        ide.put("DB_HOST", "from-ide");
        panel = new ComposeTracePanel(getProject(), dir.resolve("compose.yaml"), () -> ide);
        Disposer.register(getTestRootDisposable(), panel);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            // Settings are stored per project, and light tests share one.
            new TraceSettings(getProject()).setUseIdeEnvironment(false);
            new TraceSettings(getProject()).setIncludeOverride(true);
            new TraceSettings(getProject()).setGrouped(false);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private void analyse(Runnable action) {
        var before = panel.result();
        action.run();
        PlatformTestUtil.waitWithEventsDispatching(
                "Analysis did not finish", () -> panel.result() != null && panel.result() != before, 20);
    }

    public void testShowsEveryServiceAndVerifiesValues() {
        analyse(panel::refresh);
        assertEquals(List.of("Variable", "api", "worker", "Status"), columns());
        assertEquals("DEBUG", cell("LOG_LEVEL", 1));
        assertEquals("INFO", cell("LOG_LEVEL", 2));
        assertEquals("Absent", cell("APP_PORT", 2));
        assertTrue(panel.result().matrix().rows().stream().flatMap(r -> r.cells().stream())
                .allMatch(c -> c.variable() == null || c.variable().verified()));
    }

    public void testIdeEnvironmentIsUsedOnlyAfterOptIn() {
        analyse(panel::refresh);
        assertEquals("postgres", cell("DB_HOST", 1));
        assertFalse(panel.inputs(), panel.inputs().contains("IntelliJ"));

        analyse(() -> panel.setUseIdeEnvironment(true));
        assertEquals("from-ide", cell("DB_HOST", 1));
        assertTrue(variable("DB_HOST").verified());
        assertTrue(panel.inputs(), panel.inputs().contains("IntelliJ's environment"));

        analyse(() -> panel.setUseIdeEnvironment(false));
        assertEquals("postgres", cell("DB_HOST", 1));
    }

    public void testOverrideFileIsMergedByDefaultAndCanBeExcluded() throws IOException {
        Files.writeString(dir.resolve("compose.override.yaml"), "services: {api: {environment: {LOG_LEVEL: TRACE}}}");
        analyse(panel::refresh);
        assertEquals("TRACE", cell("LOG_LEVEL", 1));
        assertTrue(variable("LOG_LEVEL").verified());
        assertTrue(panel.inputs(), panel.inputs().startsWith("compose.yaml + compose.override.yaml"));

        analyse(() -> panel.setIncludeOverride(false));
        assertEquals("DEBUG", cell("LOG_LEVEL", 1));
        assertTrue(panel.result().diagnostics().stream().anyMatch(d -> d.message().contains("is not included")));
    }

    public void testInterpolationFilesReplaceDotEnvInOrder() throws IOException {
        Path one = Files.writeString(dir.resolve("one.env"), "DB_HOST=one\n");
        Path two = Files.writeString(dir.resolve("two.env"), "DB_HOST=two\n");
        analyse(() -> panel.setInterpolationFiles(List.of(one, two)));
        assertEquals("two", cell("DB_HOST", 1));
        analyse(() -> panel.setInterpolationFiles(List.of()));
        assertEquals("postgres", cell("DB_HOST", 1));
    }

    public void testSecretsStayMaskedUntilRevealedAndAreNeverCopied() throws Exception {
        analyse(panel::refresh);
        assertEquals(SensitiveNames.MASK, cell("DB_PASSWORD", 1));
        select("DB_PASSWORD", 1);
        assertFalse(explanation().contains(SECRET));

        panel.toggleReveal();
        assertEquals(SECRET, cell("DB_PASSWORD", 1));
        assertTrue(explanation().contains(SECRET));
        assertEquals(SensitiveNames.MASK, panel.table().getValueAt(row("DB_PASSWORD"), 1));

        panel.copy();
        String copied = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
        assertTrue(copied, copied.contains("| DB_PASSWORD | " + SensitiveNames.MASK));
        assertFalse(copied.contains(SECRET));
        assertFalse(copied.contains("LOG_LEVEL"));
    }

    public void testSecretsPassedThroughAnotherVariableAreMaskedAndNeverCopied() throws Exception {
        Files.writeString(dir.resolve(".env"), "DB_PASSWORD=" + SECRET + "\nALIAS=${DB_PASSWORD}\n");
        Files.writeString(dir.resolve("compose.override.yaml"), "services: {api: {environment: {CONNECTION_VALUE: '${ALIAS}'}}}");
        analyse(panel::refresh);
        assertEquals(SensitiveNames.MASK, cell("CONNECTION_VALUE", 1));
        assertTrue(variable("CONNECTION_VALUE").verified());
        select("CONNECTION_VALUE", 1);
        assertFalse(explanation().contains(SECRET));
        panel.copy();
        String copied = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
        assertTrue(copied, copied.contains("| CONNECTION_VALUE | " + SensitiveNames.MASK));
        assertFalse(copied.contains(SECRET));
    }

    public void testSearchMatchesNamesOnlyAndFiltersByStatus() {
        analyse(panel::refresh);
        panel.search().setText("postgres");
        assertEquals(0, panel.table().getRowCount());
        panel.search().setText("db_");
        assertEquals(2, panel.table().getRowCount());
        panel.search().setText("");
        panel.differentFilter().doClick();
        assertEquals(3, panel.table().getRowCount());
    }

    public void testRevealedRowShowsItsRealStatus() throws IOException {
        Files.writeString(dir.resolve("compose.override.yaml"), "services: {api: {environment: {DB_PASSWORD: other}}}");
        analyse(panel::refresh);
        assertEquals("Masked", cell("DB_PASSWORD", 3));
        select("DB_PASSWORD", 1);
        panel.toggleReveal();
        assertEquals("Different", cell("DB_PASSWORD", 3));

        panel.differentFilter().doClick();
        select("DB_PASSWORD", 1);
        panel.toggleReveal();
        assertEquals("A masked row must not reveal that its values differ", 3, panel.table().getRowCount());
        panel.differentFilter().doClick();
        assertEquals("Masked", cell("DB_PASSWORD", 3));
    }

    public void testMissingFilterIncludesAbsentVariables() {
        analyse(panel::refresh);
        panel.missingFilter().doClick();
        assertEquals(2, panel.table().getRowCount());
        assertEquals("Absent", cell("APP_PORT", 2));
        assertEquals("Absent", cell("DB_HOST", 2));
        panel.differentFilter().doClick();
        assertEquals("Filters add up", 3, panel.table().getRowCount());
    }

    public void testGroupingIsOptionalAndKeepsColumnsAndValues() {
        analyse(panel::refresh);
        assertEquals(List.of("APP_PORT", "DB_HOST", "DB_PASSWORD", "LOG_LEVEL"), names());
        panel.setGrouped(true);
        assertEquals(List.of("APP_PORT", "DB_* (2)", "DB_HOST", "DB_PASSWORD", "LOG_LEVEL"), names());
        assertEquals(List.of("Variable", "api", "worker", "Status"), columns());
        assertEquals("", cell("DB_* (2)", 1));
        var widths = panel.table().getColumnModel();
        assertTrue("Summaries need room", widths.getColumn(3).getPreferredWidth() > widths.getColumn(1).getPreferredWidth());
        assertEquals("postgres", cell("DB_HOST", 1));
        select("LOG_LEVEL", 1);
        assertTrue(explanation(), explanation().contains("Winner: compose.yaml:8"));
        panel.setGrouped(false);
        assertEquals(List.of("APP_PORT", "DB_HOST", "DB_PASSWORD", "LOG_LEVEL"), names());
    }

    public void testGroupedViewIsRemembered() {
        panel.setGrouped(true);
        var reopened = new ComposeTracePanel(getProject(), dir.resolve("compose.yaml"), System::getenv);
        Disposer.register(getTestRootDisposable(), reopened);
        reopened.refresh();
        PlatformTestUtil.waitWithEventsDispatching("Analysis did not finish", () -> reopened.result() != null, 20);
        assertEquals("DB_* (2)", reopened.table().getValueAt(1, 0));
    }

    public void testClosedGroupStillShowsWhatItContains() {
        analyse(panel::refresh);
        panel.setGrouped(true);
        panel.collapseAll();
        assertEquals(List.of("APP_PORT", "DB_* (2)", "LOG_LEVEL"), names());
        assertEquals("1 different · 1 missing · 1 masked", cell("DB_* (2)", 3));
        select("DB_* (2)", 1);
        assertTrue(explanation(), explanation().contains("1 masked"));
        assertTrue(explanation(), explanation().contains("Grouped by name only"));

        analyse(panel::refresh);
        assertEquals("Refreshing keeps groups closed", List.of("APP_PORT", "DB_* (2)", "LOG_LEVEL"), names());
        panel.expandAll();
        assertEquals(5, panel.table().getRowCount());
    }

    public void testSearchOpensClosedGroupsAndFiltersKeepHeadings() {
        analyse(panel::refresh);
        panel.setGrouped(true);
        panel.collapseAll();
        panel.search().setText("HoSt");
        assertEquals(List.of("DB_* (1 of 2)", "DB_HOST"), names());
        assertEquals("The summary covers hidden variables too", "1 different · 1 missing · 1 masked", cell("DB_* (1 of 2)", 3));
        panel.search().setText("synthetic");
        assertEquals("Values are never searched", 0, panel.table().getRowCount());
        panel.search().setText("");
        assertEquals(List.of("APP_PORT", "DB_* (2)", "LOG_LEVEL"), names());

        panel.differentFilter().doClick();
        assertEquals(List.of("APP_PORT", "DB_* (1 of 2)", "LOG_LEVEL"), names());
        panel.search().setText("password");
        assertEquals("Search and filters apply together", 0, panel.table().getRowCount());
    }

    public void testHeadingsOpenWithTheMouseAndEnter() {
        analyse(panel::refresh);
        panel.setGrouped(true);
        click("DB_* (2)", 0, 1);
        assertEquals("A click on the arrow closes the group", 3, panel.table().getRowCount());
        click("DB_* (2)", 1, 1);
        assertEquals("A click elsewhere only selects", 3, panel.table().getRowCount());
        click("DB_* (2)", 1, 2);
        assertEquals(5, panel.table().getRowCount());

        select("DB_* (2)", 0);
        var key = panel.table().getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        panel.table().getActionMap().get(key).actionPerformed(new ActionEvent(panel.table(), ActionEvent.ACTION_PERFORMED, ""));
        assertEquals(3, panel.table().getRowCount());
    }

    public void testGroupedRowsStayMaskedAndCopyEachVariableOnce() throws Exception {
        analyse(panel::refresh);
        panel.setGrouped(true);
        select("DB_* (2)", 0);
        panel.toggleReveal();
        assertEquals("A heading never reveals its group", SensitiveNames.MASK, cell("DB_PASSWORD", 1));
        select("DB_PASSWORD", 1);
        panel.toggleReveal();
        assertEquals(SECRET, cell("DB_PASSWORD", 1));

        panel.table().clearSelection();
        for (Runnable fold : List.<Runnable>of(panel::expandAll, panel::collapseAll)) {
            fold.run();
            panel.copy();
            String copied = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
            assertEquals(copied, 6, copied.lines().count());
            assertTrue(copied, copied.contains("| DB_PASSWORD | " + SensitiveNames.MASK));
            assertFalse(copied, copied.contains(SECRET) || copied.contains("DB_*"));
        }
    }

    public void testSortingIsOnlyForTheFlatView() {
        analyse(panel::refresh);
        panel.table().getRowSorter().toggleSortOrder(0);
        panel.table().getRowSorter().toggleSortOrder(0);
        assertEquals(SortOrder.DESCENDING, panel.table().getRowSorter().getSortKeys().getFirst().getSortOrder());
        assertEquals("LOG_LEVEL", names().getFirst());
        panel.setGrouped(true);
        panel.table().getRowSorter().toggleSortOrder(0);
        assertEquals(List.of("APP_PORT", "DB_* (2)", "DB_HOST", "DB_PASSWORD", "LOG_LEVEL"), names());
    }

    public void testScopeNoticeIsAlwaysShown() {
        assertNotNull(UIUtil.findComponentOfType(panel, InlineBanner.class));
        assertTrue(ComposeTracePanel.SCOPE_NOTICE.contains("not evaluated"));
    }

    public void testLongDiagnosticsWrapToTheAvailableWidth() {
        analyse(panel::refresh);
        var list = panel.diagnosticsList();
        assertTrue(list.getScrollableTracksViewportWidth());
        list.setSize(4000, 400);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        int oneLine = list.getCellBounds(0, 0).height;
        list.setSize(300, 400);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertTrue(list.getCellBounds(0, 0).height >= 2 * oneLine);
        assertEquals(300, list.getCellBounds(0, 0).width);
        list.setSize(4000, 400);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(oneLine, list.getCellBounds(0, 0).height);
    }

    public void testToolWindowIconHasEveryVariant() {
        for (String variant : List.of("", "_dark", "@20x20", "@20x20_dark")) {
            assertNotNull(variant, getClass().getResource("/icons/composeTrace" + variant + ".svg"));
        }
    }

    public void testChooserShowsHiddenEnvFiles() throws IOException {
        Files.writeString(dir.resolve(".env.local"), "DB_HOST=local\n");
        var descriptor = ComposeTracePanel.chooserDescriptor();
        assertTrue(descriptor.isForcedToUseIdeaFileChooser());
        for (String name : List.of(".env", ".env.local", "compose.yaml")) {
            var file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.resolve(name));
            assertTrue(name, descriptor.isFileVisible(file, descriptor.isShowHiddenFiles()));
            assertTrue(name, descriptor.isFileSelectable(file));
        }
        assertFalse("Only local files are supported", descriptor.isFileSelectable(new LightVirtualFile("remote.env")));
    }

    public void testExplainsSelectionAndOpensTheWinningLine() {
        analyse(panel::refresh);
        select("LOG_LEVEL", 2);
        assertTrue(explanation(), explanation().contains("Winner: common.env:1"));

        select("APP_PORT", 1);
        assertTrue(explanation(), explanation().contains("cannot see this value"));
        click("APP_PORT", 1, 2);
        var editor = FileEditorManager.getInstance(getProject()).getSelectedTextEditor();
        assertNotNull(editor);
        assertEquals("api.env", FileDocumentManager.getInstance().getFile(editor.getDocument()).getName());
        assertEquals(1, editor.getCaretModel().getLogicalPosition().line);
    }

    public void testUnsavedChangesAreReported() {
        analyse(panel::refresh);
        var file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.resolve("api.env"));
        Document document = FileDocumentManager.getInstance().getDocument(file);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> document.insertString(0, "NEW=1\n"));
        try {
            analyse(panel::refresh);
            assertTrue(panel.result().diagnostics().stream().anyMatch(d -> d.message().startsWith("Unsaved changes")));
        } finally {
            WriteAction.run(() -> FileDocumentManager.getInstance().reloadFromDisk(document));
        }
    }

    // Helpers

    private List<String> columns() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < panel.table().getColumnCount(); i++) {
            names.add(panel.table().getColumnName(i));
        }
        return names;
    }

    private List<String> names() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < panel.table().getRowCount(); i++) {
            names.add(panel.table().getValueAt(i, 0).toString());
        }
        return names;
    }

    /** Clicks at the left edge of a cell. In a heading's first column, that is the arrow. */
    private void click(String name, int column, int count) {
        var bounds = panel.table().getCellRect(row(name), column, false);
        var click = new MouseEvent(panel.table(), MouseEvent.MOUSE_CLICKED, 0, 0, bounds.x + 1, bounds.y + 1, count, false, MouseEvent.BUTTON1);
        for (var listener : panel.table().getMouseListeners()) {
            listener.mouseClicked(click);
        }
    }

    private int row(String name) {
        for (int i = 0; i < panel.table().getRowCount(); i++) {
            if (name.equals(panel.table().getValueAt(i, 0))) {
                return i;
            }
        }
        throw new AssertionError("No row " + name);
    }

    /** Text exactly as rendered on screen. */
    private String cell(String name, int column) {
        return ((JLabel) panel.table().prepareRenderer(panel.table().getCellRenderer(row(name), column), row(name), column)).getText();
    }

    private io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable variable(String name) {
        return panel.result().matrix().rows().stream().filter(r -> r.name().equals(name)).findFirst()
                .map(Matrix.Row::cells).orElseThrow().getFirst().variable();
    }

    private void select(String name, int column) {
        panel.table().changeSelection(row(name), column, false, false);
    }

    private String explanation() {
        return String.join("\n", panel.explanation().stream().map(Explanation.Line::text).toList());
    }
}
