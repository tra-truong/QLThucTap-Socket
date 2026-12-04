package vn.quanlythuctap.server.controller;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import vn.quanlythuctap.api.AppTypes.*;
import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.server.model.InternshipStore.Account;
import vn.quanlythuctap.server.model.Passwords;
import vn.quanlythuctap.server.model.WorkflowStore;

/**
 * Bộ quản lý phiên đăng nhập và thao tác cốt lõi hồ sơ thực tập thuần Java (không dùng RMI/HTTP).
 */
public final class InternshipController {
    private record Login(long accountId, Instant expiresAt) {}

    private final WorkflowStore store;
    private final ConcurrentHashMap<String, Login> sessions = new ConcurrentHashMap<>();
    private final String absentAccountHash = Passwords.encode(UUID.randomUUID().toString().toCharArray());

    public InternshipController(WorkflowStore store) { this.store = store; }

    public Session login(String username, char[] password) throws SQLException, BusinessException {
        try {
            String user = field(username, "Tên đăng nhập", 100, true);
            if (password == null || password.length == 0) {
                throw new BusinessException("Thông tin đăng nhập không hợp lệ.");
            }
            Account account = store.byUsername(user);
            boolean match = Passwords.matches(password, account == null ? absentAccountHash : account.hash());
            if (account == null || account.role().isBlank() || !match) {
                throw new BusinessException("Thông tin đăng nhập không hợp lệ.");
            }
            Instant now = Instant.now();
            sessions.entrySet().removeIf(e -> !e.getValue().expiresAt.isAfter(now));
            String token = UUID.randomUUID().toString();
            sessions.put(token, new Login(account.id(), now.plus(Duration.ofHours(2))));
            return new Session(token, account.id(), account.name(), account.role(), account.student(), account.facultyHead());
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
    }

    public void logout(String token) {
        if (token != null) sessions.remove(token);
    }

    public Session currentSession(String token) throws SQLException, BusinessException {
        Account account = account(token);
        return new Session(token, account.id(), account.name(), account.role(), account.student(), account.facultyHead());
    }

    public void submit(String token, long roundId, long organisationId, String position, String description)
            throws SQLException, BusinessException {
        Account a = account(token);
        if (!a.student()) throw new BusinessException("Thao tác chỉ dành cho sinh viên.");
        if (roundId <= 0 || organisationId < 0) throw new BusinessException("Đợt hoặc đơn vị không hợp lệ.");
        store.submit(a.id(), roundId, organisationId, field(position, "Vị trí", 200, true),
                field(description, "Mô tả", 4000, false));
    }

    public void decide(String token, long dossierId, boolean approve, String reason)
            throws SQLException, BusinessException {
        Account a = account(token);
        if (!a.facultyHead()) throw new BusinessException("Thao tác chỉ dành cho Trưởng khoa.");
        store.decide(a.id(), dossierId, approve, field(reason, "Lý do", 1000, !approve));
    }

    private Account account(String token) throws BusinessException, SQLException {
        Login session = token == null ? null : sessions.get(token);
        if (session == null || !session.expiresAt.isAfter(Instant.now())) {
            logout(token);
            throw new BusinessException("Phiên đã hết hạn. Hãy đăng nhập lại.");
        }
        Account account = store.byId(session.accountId);
        if (account == null || account.role().isBlank()) {
            logout(token);
            throw new BusinessException("Tài khoản không còn quyền truy cập.");
        }
        return account;
    }

    private static String field(String raw, String label, int limit, boolean required) throws BusinessException {
        String value = raw == null ? "" : raw.strip();
        if ((required && value.isEmpty()) || value.length() > limit) {
            throw new BusinessException(label + " không hợp lệ (tối đa " + limit + " ký tự).");
        }
        return value;
    }
}
