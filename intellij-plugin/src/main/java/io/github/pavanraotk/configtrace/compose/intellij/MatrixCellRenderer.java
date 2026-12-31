package io.github.pavanraotk.configtrace.compose.intellij;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.UIUtil;
import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import java.awt.Component;
import java.awt.Font;
import java.util.Set;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;

/** Renders matrix cells. Every state has a text label, so colour is never the only signal. */
final class MatrixCellRenderer extends DefaultTableCellRenderer {

    private static final JBColor DIFFERENT = new JBColor(0xFFF1D6, 0x4A3F26);
    private static final JBColor WARNING = new JBColor(0xC7222D, 0xFF6B68);

    private final Set<String> revealed;

    MatrixCellRenderer(Set<String> revealed) {
        this.revealed = revealed;
        // Values come from project files: never let Swing interpret them as HTML.
        putClientProperty("html.disable", Boolean.TRUE);
    }

    @Override
    public Component getTableCellRendererComponent(
            JTable table, Object value, boolean isSelected, boolean hasFocus, int viewRow, int viewColumn) {
        super.getTableCellRendererComponent(table, value, isSelected, hasFocus, viewRow, viewColumn);
        MatrixTableModel model = (MatrixTableModel) table.getModel();
        int modelRow = table.convertRowIndexToModel(viewRow);
        Matrix.Row row = model.row(modelRow);
        Matrix.Cell cell = model.cellAt(modelRow, table.convertColumnIndexToModel(viewColumn));

        boolean masked = row.sensitive() && !revealed.contains(row.name());
        Matrix.Status status = row.status(masked);

        setFont(table.getFont());
        setToolTipText(null);
        if (!isSelected) {
            setForeground(table.getForeground());
            setBackground(status == Matrix.Status.DIFFERENT ? DIFFERENT : table.getBackground());
        }
        if (cell == null) {
            if (model.isStatusColumn(table.convertColumnIndexToModel(viewColumn))) {
                setText(status.label());
            }
            return this;
        }
        setText(cell.text(masked));
        if (cell.missing() || cell.unknown()) {
            setFont(table.getFont().deriveFont(Font.ITALIC));
            if (!isSelected) {
                setForeground(cell.unknown() ? WARNING : UIUtil.getContextHelpForeground());
            }
        }
        if (cell.variable() != null) {
            setToolTipText((cell.variable().verified() ? "Verified by Docker Compose" : "Not verified by Docker Compose")
                    + (cell.variable().winner() == null ? "" : " · " + cell.variable().winner().location()));
        }
        return this;
    }
}
