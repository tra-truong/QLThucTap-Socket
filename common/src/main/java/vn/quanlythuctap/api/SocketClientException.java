package vn.quanlythuctap.api;

import java.io.IOException;

/** Lỗi nghiệp vụ hoặc phân quyền trả về qua gói tin TCP Socket. */
public final class SocketClientException extends IOException {
    private final int code;

    public SocketClientException(int code, String message) {
        super(message == null || message.isBlank() ? "Lỗi xử lý yêu cầu (" + code + ")." : message);
        this.code = code;
    }

    public int code() {
        return code;
    }
}
