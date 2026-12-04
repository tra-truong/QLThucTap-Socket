package vn.quanlythuctap.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Giao thức khung gói tin TCP Socket thuần thống nhất (QLTT v2 có requestId).
 * Hỗ trợ đầy đủ gói tin chuỗi (JSON) và gói tin tệp nhị phân hai chiều (upload / download).
 * Tuyệt đối không sử dụng HTTP/HTTPS, REST API hay RMI.
 */
public final class SocketProtocol {
    public static final int MAGIC = 0x514C5432; // "QLT2" (có requestId)

    public static final byte REQ_TEXT = 1;
    public static final byte REQ_FILE_UPLOAD = 2;
    public static final byte REQ_FILE_DOWNLOAD = 3;
    public static final byte REQ_BYE = 4;

    public static final byte RES_TEXT = 1;
    public static final byte RES_FILE = 2;

    public static final int MAX_REQUEST_ID_BYTES = 64;
    public static final int MAX_COMMAND_BYTES = 128;
    public static final int MAX_TOKEN_BYTES = 256;
    public static final int MAX_FILENAME_BYTES = 512;
    public static final int MAX_TEXT_BYTES = 4 * 1024 * 1024;
    public static final int MAX_FILE_BYTES = 12 * 1024 * 1024;

    public static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public record RequestPacket(
            byte type,
            String requestId,
            String command,
            String token,
            String payloadJson,
            String fileName,
            byte[] fileBytes,
            long totalBytes) {
        public String typeName() {
            return switch (type) {
                case REQ_TEXT -> "CHUOI (TEXT)";
                case REQ_FILE_UPLOAD -> "GUI_FILE (UPLOAD)";
                case REQ_FILE_DOWNLOAD -> "TAI_FILE (DOWNLOAD)";
                case REQ_BYE -> "DONG_KET_NOI";
                default -> "KHAC(" + type + ")";
            };
        }
    }

    public record ResponsePacket(
            byte type,
            String requestId,
            boolean ok,
            int code,
            String message,
            String dataJson,
            String fileName,
            String contentType,
            byte[] fileBytes) {}

    private SocketProtocol() {}

    public static void writeRequest(DataOutputStream out, byte type, String requestId, String command,
                                    String token, String payloadJson, String fileName, byte[] fileBytes)
            throws IOException {
        out.writeInt(MAGIC);
        out.writeByte(type);
        if (type == REQ_BYE) {
            out.flush();
            return;
        }
        writeString(out, requestId == null ? "" : requestId, MAX_REQUEST_ID_BYTES);
        writeString(out, command == null ? "" : command, MAX_COMMAND_BYTES);
        writeString(out, token == null ? "" : token, MAX_TOKEN_BYTES);
        writeString(out, payloadJson == null ? "{}" : payloadJson, MAX_TEXT_BYTES);
        if (type == REQ_FILE_UPLOAD) {
            writeString(out, fileName == null ? "file.bin" : fileName, MAX_FILENAME_BYTES);
            byte[] bytes = fileBytes == null ? new byte[0] : fileBytes;
            if (bytes.length > MAX_FILE_BYTES) {
                throw new IOException("Tệp vượt quá giới hạn " + (MAX_FILE_BYTES / (1024 * 1024)) + " MB.");
            }
            out.writeInt(bytes.length);
            out.write(bytes);
        }
        out.flush();
    }

    public static RequestPacket readRequest(DataInputStream in) throws IOException {
        int magic;
        try {
            magic = in.readInt();
        } catch (EOFException eof) {
            return null;
        }
        if (magic != MAGIC) {
            throw new IOException("Sai chữ ký gói tin TCP (mong đợi QLT2).");
        }
        byte type = in.readByte();
        if (type == REQ_BYE) {
            return new RequestPacket(REQ_BYE, "", "BYE", "", "", "", null, 5);
        }
        String requestId = readString(in, MAX_REQUEST_ID_BYTES);
        String command = readString(in, MAX_COMMAND_BYTES);
        String token = readString(in, MAX_TOKEN_BYTES);
        String payloadJson = readString(in, MAX_TEXT_BYTES);
        String fileName = "";
        byte[] fileBytes = null;
        long total = 5L + byteLen(requestId) + byteLen(command) + byteLen(token) + byteLen(payloadJson);
        if (type == REQ_FILE_UPLOAD) {
            fileName = readString(in, MAX_FILENAME_BYTES);
            int fileLen = in.readInt();
            if (fileLen < 0 || fileLen > MAX_FILE_BYTES) {
                throw new IOException("Kích thước tệp không hợp lệ (" + fileLen + " bytes).");
            }
            fileBytes = in.readNBytes(fileLen);
            if (fileBytes.length != fileLen) {
                throw new EOFException("Dữ liệu tệp bị ngắt giữa chừng.");
            }
            total += byteLen(fileName) + 4L + fileLen;
        } else if (type != REQ_TEXT && type != REQ_FILE_DOWNLOAD) {
            throw new IOException("Loại gói tin TCP không hợp lệ: " + type);
        }
        return new RequestPacket(type, requestId, command, token, payloadJson, fileName, fileBytes, total);
    }

    public static void writeTextResponse(DataOutputStream out, String requestId, boolean ok, int code,
                                         String message, String dataJson) throws IOException {
        out.writeInt(MAGIC);
        out.writeByte(RES_TEXT);
        writeString(out, requestId == null ? "" : requestId, MAX_REQUEST_ID_BYTES);
        out.writeBoolean(ok);
        out.writeInt(code);
        writeString(out, message == null ? "" : message, 8192);
        writeString(out, dataJson == null ? "null" : dataJson, MAX_TEXT_BYTES);
        out.flush();
    }

    public static void writeFileResponse(DataOutputStream out, String requestId, boolean ok, int code,
                                         String message, String fileName, String contentType, byte[] fileBytes)
            throws IOException {
        out.writeInt(MAGIC);
        out.writeByte(RES_FILE);
        writeString(out, requestId == null ? "" : requestId, MAX_REQUEST_ID_BYTES);
        out.writeBoolean(ok);
        out.writeInt(code);
        writeString(out, message == null ? "" : message, 8192);
        writeString(out, fileName == null ? "download.bin" : fileName, MAX_FILENAME_BYTES);
        writeString(out, contentType == null ? "application/octet-stream" : contentType, 256);
        byte[] bytes = fileBytes == null ? new byte[0] : fileBytes;
        if (bytes.length > MAX_FILE_BYTES) {
            throw new IOException("Tệp phản hồi vượt quá giới hạn.");
        }
        out.writeInt(bytes.length);
        out.write(bytes);
        out.flush();
    }

    public static ResponsePacket readResponse(DataInputStream in) throws IOException {
        int magic = in.readInt();
        if (magic != MAGIC) {
            throw new IOException("Phản hồi TCP không đúng định dạng giao thức QLT2.");
        }
        byte type = in.readByte();
        String requestId = readString(in, MAX_REQUEST_ID_BYTES);
        boolean ok = in.readBoolean();
        int code = in.readInt();
        String message = readString(in, 8192);
        if (type == RES_TEXT) {
            String dataJson = readString(in, MAX_TEXT_BYTES);
            return new ResponsePacket(RES_TEXT, requestId, ok, code, message, dataJson, "", "", null);
        }
        if (type == RES_FILE) {
            String fileName = readString(in, MAX_FILENAME_BYTES);
            String contentType = readString(in, 256);
            int fileLen = in.readInt();
            if (fileLen < 0 || fileLen > MAX_FILE_BYTES) {
                throw new IOException("Kích thước tệp phản hồi không hợp lệ.");
            }
            byte[] bytes = in.readNBytes(fileLen);
            if (bytes.length != fileLen) {
                throw new EOFException("Tệp tải về bị ngắt giữa chừng.");
            }
            return new ResponsePacket(RES_FILE, requestId, ok, code, message, "", fileName, contentType, bytes);
        }
        throw new IOException("Loại gói tin phản hồi không hợp lệ: " + type);
    }

    private static void writeString(DataOutputStream out, String value, int maxBytes) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) {
            throw new IOException("Chuỗi gói tin vượt quá giới hạn " + maxBytes + " bytes.");
        }
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in, int maxBytes) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > maxBytes) {
            throw new IOException("Độ dài chuỗi gói tin không hợp lệ: " + len);
        }
        if (len == 0) return "";
        byte[] bytes = in.readNBytes(len);
        if (bytes.length != len) {
            throw new EOFException("Gói tin chuỗi bị ngắt giữa chừng.");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static int byteLen(String s) {
        return 4 + (s == null ? 0 : s.getBytes(StandardCharsets.UTF_8).length);
    }
}
