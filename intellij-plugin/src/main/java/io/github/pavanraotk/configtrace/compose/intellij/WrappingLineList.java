package io.github.pavanraotk.configtrace.compose.intellij;

import com.intellij.ui.components.JBList;
import com.intellij.util.ui.JBUI;
import io.github.pavanraotk.configtrace.compose.core.report.Explanation;
import java.awt.Component;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.ListCellRenderer;
import javax.swing.ListModel;

/** A list whose lines wrap to its width, so long explanations never need sideways scrolling. */
final class WrappingLineList extends JBList<Explanation.Line> {

    WrappingLineList(ListModel<Explanation.Line> model) {
        super(model);
        setCellRenderer(new WrappingRenderer());
        setExpandableItemsEnabled(false);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                // Swing caches row heights. Changing the fixed height is the supported way to drop that cache.
                setFixedCellHeight(1);
                setFixedCellHeight(-1);
            }
        });
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    /** A text area never interprets its content as HTML, which matters because values come from project files. */
    private static final class WrappingRenderer extends JTextArea implements ListCellRenderer<Explanation.Line> {

        WrappingRenderer() {
            setLineWrap(true);
            setWrapStyleWord(true);
            setBorder(JBUI.Borders.empty(2, 6));
        }

        @Override
        public Component getListCellRendererComponent(
                JList<? extends Explanation.Line> list, Explanation.Line line, int index, boolean selected, boolean hasFocus) {
            setFont(list.getFont());
            setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            setText(line.text().replaceAll("\\R", " "));
            getAccessibleContext().setAccessibleName(getText());
            // The preferred height of a wrapping text area depends on its current width.
            setSize(list.getWidth() > 0 ? list.getWidth() : Short.MAX_VALUE, Short.MAX_VALUE);
            return this;
        }
    }
}
