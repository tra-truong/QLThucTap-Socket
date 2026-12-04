package vn.quanlythuctap.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.*;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import vn.quanlythuctap.api.GradeTypes.View;
import vn.quanlythuctap.server.socket.ServerContext;
import vn.quanlythuctap.server.socket.UnifiedSocketServer;

import vn.quanlythuctap.server.model.*;

/** Swing component integration test against a real TCP listener and isolated demo data. */
public final class GradeClientSmoke {
    private static int assertions;
    @FunctionalInterface private interface Condition { boolean test() throws Exception; }
    public static void main(String[] args) throws Exception {
        DemoStore store = new DemoStore();
        for (long student : new long[]{1, 3}) {
            DemoWorkflowScenario.practicing(store,student,11);
        }
        GradeService service = new GradeService(store, new GradeRepository(new ObjectMapper(), null, null, null));
        try (UnifiedSocketServer server = new UnifiedSocketServer("127.0.0.1", 0, ServerContext.withDemoStore(store), null)) {
            Object app = edt(() -> {
                Class<?> appType = Class.forName("vn.quanlythuctap.client.GradeClientMain");
                var constructor = appType.getDeclaredConstructor(String.class, int.class); constructor.setAccessible(true);
                JFrame frame = (JFrame) constructor.newInstance("127.0.0.1", server.port()); frame.setVisible(true); return frame;
            });
            try {
                edt(() -> {
                    ((JTextField) field(app, "username")).setText("demo_gv");
                    ((JPasswordField) field(app, "password")).setText("Demo@12345");
                    button(app, "login").doClick(); return null;
                });
                await(() -> edt(() -> current(app) != null && !busy(app)), "Đăng nhập và tải nhóm");
                check(edt(() -> ((DefaultTableModel) field(app, "model")).getRowCount()) == 2, "Bảng có đúng 2 SV được phân công");
                clickAsync(app, "configure");
                await(() -> edt(() -> dialog("Cấu hình thành phần (tổng trọng số 100%)") != null), "Mở cấu hình");
                edt(() -> { answer(dialog("Cấu hình thành phần (tổng trọng số 100%)"), JOptionPane.OK_OPTION); return null; });
                await(() -> edt(() -> current(app).sheet().revision() == 1 && !busy(app)), "Lưu cấu hình qua Socket");
                check(((Integer) edt(() -> current(app).sheet().components().size())) == 4,
                        "Bốn thành phần và trọng số mặc định");
                edt(() -> {
                    DefaultTableModel model = (DefaultTableModel) field(app, "model");
                    String[] scores = {"8", "7", "6", "9"};
                    for (int i = 0; i < 4; i++) { model.setValueAt(scores[i], 0, i + 2); model.setValueAt("0", 1, i + 2); }
                    model.setValueAt("Nhận xét kiểm thử", 0, 6); button(app, "save").doClick(); return null;
                });
                await(() -> edt(() -> current(app).sheet().revision() == 2 && !busy(app)), "Lưu nháp qua UI");
                check(edt(() -> ((DefaultTableModel) field(app, "model")).getValueAt(0, 7)).equals("7,60"), "UI hiển thị 7,60");
                check(edt(() -> ((DefaultTableModel) field(app, "model")).getValueAt(1, 7)).equals("0,00"), "UI giữ điểm 0");
                check(edt(() -> current(app).rows().get(0).comments()).equals("Nhận xét kiểm thử"), "Giữ nhận xét sau tải lại");
                clickAsync(app, "preview");
                await(() -> edt(() -> dialog("Xem trước") != null), "Hiển thị xem trước");
                edt(() -> {
                    JDialog preview = dialog("Xem trước");
                    check(text(preview).contains("7,60"), "Xem trước có tổng chính xác"); answer(preview, JOptionPane.OK_OPTION); return null;
                });
                await(() -> edt(() -> !busy(app)), "Đóng xem trước");
                clickAsync(app, "submit");
                await(() -> edt(() -> dialog("Xác nhận gửi duyệt") != null), "Mở xác nhận gửi");
                edt(() -> { answer(dialog("Xác nhận gửi duyệt"), JOptionPane.CANCEL_OPTION); return null; });
                await(() -> edt(() -> !busy(app)), "Hủy gửi");
                check(edt(() -> current(app).sheet().status()).equals("NHAP"), "Hủy xác nhận giữ nháp");
                clickAsync(app, "submit");
                await(() -> edt(() -> dialog("Xác nhận gửi duyệt") != null), "Mở lại xác nhận");
                edt(() -> { answer(dialog("Xác nhận gửi duyệt"), JOptionPane.OK_OPTION); return null; });
                await(() -> edt(() -> current(app).sheet().status().equals("CHO_XAC_NHAN_DON_VI") && !busy(app)), "Gửi duyệt qua UI");
                check(edt(() -> !button(app, "save").isEnabled() && !button(app, "configure").isEnabled() && !button(app, "submit").isEnabled()), "Khóa các nút sửa sau gửi");
                check(edt(() -> !((JTable) field(app, "table")).isCellEditable(0, 2)), "Khóa ô điểm sau gửi");
                edt(() -> { button(app, "logout").doClick(); return null; });
                await(() -> edt(() -> field(app, "session") == null && !busy(app)), "Đăng xuất");
                System.out.println("HAI Swing UI smoke OK: " + assertions + " assertions.");
            } finally { edt(() -> { for (Window window : Window.getWindows()) window.dispose(); return null; }); }
        }
    }
    private static Object field(Object target, String name) throws Exception { Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target); }
    private static View current(Object app) throws Exception { return (View) field(app, "view"); }
    private static boolean busy(Object app) throws Exception { return (boolean) field(app, "busy"); }
    private static JButton button(Object app, String name) throws Exception { return (JButton) field(app, name); }
    private static void clickAsync(Object app, String name) { SwingUtilities.invokeLater(() -> { try { button(app, name).doClick(); } catch (Exception e) { throw new RuntimeException(e); } }); }
    private static JDialog dialog(String title) { for (Window window : Window.getWindows()) if (window instanceof JDialog d && d.isVisible() && title.equals(d.getTitle())) return d; return null; }
    private static JOptionPane pane(Container parent) {
        for (Component c : parent.getComponents()) { if (c instanceof JOptionPane p) return p; if (c instanceof Container nested) { JOptionPane result = pane(nested); if (result != null) return result; } } return null;
    }
    private static String text(Container parent) {
        StringBuilder result = new StringBuilder();
        for (Component c : parent.getComponents()) { if (c instanceof JTextArea area) result.append(area.getText()); if (c instanceof Container nested) result.append(text(nested)); } return result.toString();
    }
    private static void answer(JDialog dialog, int value) { JOptionPane pane = pane(dialog); if (pane == null) throw new AssertionError("Không tìm thấy hộp thoại"); pane.setValue(value); }
    private static <T> T edt(Callable<T> action) throws Exception { FutureTask<T> task = new FutureTask<>(action); SwingUtilities.invokeAndWait(task); return task.get(); }
    private static void await(Condition condition, String label) throws Exception { long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12); while (System.nanoTime() < deadline) { if (condition.test()) { assertions++; return; } Thread.sleep(50); } throw new AssertionError("Timeout: " + label); }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); assertions++; }
}
