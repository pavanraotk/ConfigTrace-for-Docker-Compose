package io.github.pavanraotk.configtrace.compose.intellij;

import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import io.github.pavanraotk.configtrace.compose.core.report.VariableGroup;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import javax.swing.table.AbstractTableModel;
import org.jetbrains.annotations.Nullable;

/** Columns: Variable, one per service, Status. In the grouped view, each group has a heading row above its variables. */
final class MatrixTableModel extends AbstractTableModel {

    /**
     * @param group null for a variable outside any group
     * @param row   null for a group's heading
     */
    private record Entry(@Nullable VariableGroup group, @Nullable Matrix.Row row) {}

    private final Set<String> revealed;
    /** Prefixes of closed groups. Kept when the files are analysed again. */
    private final Set<String> collapsed = new HashSet<>();
    private Matrix matrix = new Matrix(List.of(), List.of());
    private List<Entry> entries = List.of();
    private boolean grouped;
    private Predicate<Matrix.Row> filter = row -> true;
    private boolean searching;

    /** @param revealed names of the sensitive variables shown in plain text, updated by the panel */
    MatrixTableModel(Set<String> revealed) {
        this.revealed = revealed;
    }

    void setMatrix(Matrix matrix) {
        this.matrix = matrix;
        rebuild();
        fireTableStructureChanged();
    }

    boolean grouped() {
        return grouped;
    }

    void setGrouped(boolean grouped) {
        this.grouped = grouped;
        rebuild();
        fireTableDataChanged();
    }

    private void rebuild() {
        entries = new ArrayList<>();
        if (!grouped) {
            matrix.rows().forEach(row -> entries.add(new Entry(null, row)));
            return;
        }
        for (VariableGroup group : VariableGroup.of(matrix.rows())) {
            VariableGroup shown = group.prefix() == null ? null : group;
            if (shown != null) {
                entries.add(new Entry(shown, null));
            }
            group.rows().forEach(row -> entries.add(new Entry(shown, row)));
        }
    }

    /** @param searching opens every group, so a match is never hidden in a closed one */
    void setFilter(Predicate<Matrix.Row> filter, boolean searching) {
        this.filter = filter;
        this.searching = searching;
    }

    boolean searching() {
        return searching;
    }

    /** Returns true if the row passes the filter and is not inside a closed group. */
    boolean visible(int modelRow) {
        Entry entry = entries.get(modelRow);
        if (entry.row() == null) {
            return entry.group().rows().stream().anyMatch(filter);
        }
        return filter.test(entry.row()) && (entry.group() == null || expanded(entry.group()));
    }

    boolean expanded(VariableGroup group) {
        return searching || !collapsed.contains(group.prefix());
    }

    void toggle(VariableGroup group) {
        if (!collapsed.remove(group.prefix())) {
            collapsed.add(group.prefix());
        }
    }

    void expandAll() {
        collapsed.clear();
    }

    void collapseAll() {
        entries.stream().filter(entry -> entry.row() == null).forEach(entry -> collapsed.add(entry.group().prefix()));
    }

    List<String> services() {
        return matrix.services();
    }

    /** Returns the group this row is the heading of, or null for a variable. */
    @Nullable VariableGroup heading(int modelRow) {
        Entry entry = entries.get(modelRow);
        return entry.row() == null ? entry.group() : null;
    }

    boolean insideGroup(int modelRow) {
        Entry entry = entries.get(modelRow);
        return entry.row() != null && entry.group() != null;
    }

    /** Returns the variable, or null for a group's heading. */
    @Nullable Matrix.Row row(int modelRow) {
        return entries.get(modelRow).row();
    }

    /** Returns the row itself, or for a heading its group's variables, if they pass the filter. Closed groups count too. */
    List<Matrix.Row> matchingRows(int modelRow) {
        Entry entry = entries.get(modelRow);
        return (entry.row() == null ? entry.group().rows() : List.of(entry.row())).stream().filter(filter).toList();
    }

    boolean masked(Matrix.Row row) {
        return row.sensitive() && !revealed.contains(row.name());
    }

    String summary(VariableGroup group) {
        return group.summary(this::masked);
    }

    boolean isStatusColumn(int column) {
        return column == getColumnCount() - 1;
    }

    /** Returns the cell, or null for headings and for the Variable and Status columns. */
    @Nullable Matrix.Cell cellAt(int modelRow, int column) {
        Matrix.Row row = row(modelRow);
        return row == null || column == 0 || isStatusColumn(column) ? null : row.cells().get(column - 1);
    }

    @Override
    public int getRowCount() {
        return entries.size();
    }

    @Override
    public int getColumnCount() {
        return matrix.services().size() + 2;
    }

    @Override
    public String getColumnName(int column) {
        if (column == 0) {
            return "Variable";
        }
        return isStatusColumn(column) ? "Status" : matrix.services().get(column - 1);
    }

    /** Returns masked text, used for sorting and accessibility. The renderer handles revealed values. */
    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        VariableGroup group = heading(rowIndex);
        if (group != null) {
            return columnIndex == 0 ? headingText(group) : isStatusColumn(columnIndex) ? summary(group) : "";
        }
        Matrix.Row row = row(rowIndex);
        if (columnIndex == 0) {
            return row.name();
        }
        return isStatusColumn(columnIndex) ? row.status().label() : cellAt(rowIndex, columnIndex).text(row.sensitive());
    }

    private String headingText(VariableGroup group) {
        long matching = group.rows().stream().filter(filter).count();
        int all = group.rows().size();
        return group.label() + " (" + (matching == all ? "" : matching + " of ") + all + ")";
    }
}
