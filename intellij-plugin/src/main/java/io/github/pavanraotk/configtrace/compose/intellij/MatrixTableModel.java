package io.github.pavanraotk.configtrace.compose.intellij;

import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import java.util.List;
import javax.swing.table.AbstractTableModel;

/** Columns: Variable, one per service, Status. */
final class MatrixTableModel extends AbstractTableModel {

    private Matrix matrix = new Matrix(List.of(), List.of());

    void setMatrix(Matrix matrix) {
        this.matrix = matrix;
        fireTableStructureChanged();
    }

    List<String> services() {
        return matrix.services();
    }

    Matrix.Row row(int modelRow) {
        return matrix.rows().get(modelRow);
    }

    boolean isStatusColumn(int column) {
        return column == getColumnCount() - 1;
    }

    /** Returns the cell, or null for the Variable and Status columns. */
    Matrix.Cell cellAt(int modelRow, int column) {
        return column == 0 || isStatusColumn(column) ? null : row(modelRow).cells().get(column - 1);
    }

    @Override
    public int getRowCount() {
        return matrix.rows().size();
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
        Matrix.Row row = row(rowIndex);
        if (columnIndex == 0) {
            return row.name();
        }
        return isStatusColumn(columnIndex) ? row.status().label() : cellAt(rowIndex, columnIndex).text(row.sensitive());
    }
}
