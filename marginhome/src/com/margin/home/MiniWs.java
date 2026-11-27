package com.margin.home;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** 极简 WebSocket 客户端：只支持我们需要的二进制帧 + 握手。 */
public class MiniWs implements Closeable {

    private Socket raw;
    private SSLSocket ssl;
    private InputStream in;
    private OutputStream out;
    private final SecureRandom random = new SecureRandom();

    public void connect(String host, int port, String path, Map<String, String> headers, int timeoutMs)
            throws IOException {
        raw = new Socket();
        raw.connect(new InetSocketAddress(host, port), timeoutMs);
        raw.setSoTimeout(timeoutMs);
        SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
        ssl = (SSLSocket) f.createSocket(raw, host, port, true);
        // 默认 SSLSocketFactory 只校验证书链、不校验主机名，中间人可用任意
        // 合法证书冒充目标域名。显式打开 HTTPS 端点校验（API 20+ 可用）。
        javax.net.ssl.SSLParameters params = ssl.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        ssl.setSSLParameters(params);
        ssl.startHandshake();
        in = ssl.getInputStream();
        out = ssl.getOutputStream();

        byte[] keyBytes = new byte[16];
        random.nextBytes(keyBytes);
        String key = android.util.Base64.encodeToString(keyBytes, android.util.Base64.NO_WRAP);

        StringBuilder req = new StringBuilder();
        req.append("GET ").append(path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(host).append("\r\n");
        req.append("Upgrade: websocket\r\n");
        req.append("Connection: Upgrade\r\n");
        req.append("Sec-WebSocket-Key: ").append(key).append("\r\n");
        req.append("Sec-WebSocket-Version: 13\r\n");
        for (Map.Entry<String, String> e : headers.entrySet()) {
            req.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
        }
        req.append("\r\n");
        out.write(req.toString().getBytes("UTF-8"));
        out.flush();

        String status = readLine();
        if (status == null || !status.contains("101")) {
            throw new IOException("ws handshake failed: " + status);
        }
        String line;
        while ((line = readLine()) != null && !line.isEmpty()) { /* skip headers */ }
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') bos.write(b);
        }
        if (b == -1 && bos.size() == 0) return null;
        return new String(bos.toByteArray(), "UTF-8");
    }

    public void sendBinary(byte[] payload) throws IOException {
        int len = payload.length;
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x82); // FIN + binary
        if (len < 126) {
            frame.write(0x80 | len);
        } else if (len <= 0xFFFF) {
            frame.write(0x80 | 126);
            frame.write((len >> 8) & 0xff);
            frame.write(len & 0xff);
        } else {
            frame.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) frame.write((int) ((((long) len) >> (8 * i)) & 0xff));
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        frame.write(mask);
        byte[] masked = new byte[len];
        for (int i = 0; i < len; i++) masked[i] = (byte) (payload[i] ^ mask[i % 4]);
        frame.write(masked);
        out.write(frame.toByteArray());
        out.flush();
    }

    /** 读一条完整消息；超时/关闭返回 null。 */
    public byte[] readMessage() {
        try {
            ByteArrayOutputStream acc = new ByteArrayOutputStream();
            while (true) {
                int b0 = in.read();
                if (b0 == -1) return null;
                int b1 = in.read();
                if (b1 == -1) return null;
                boolean fin = (b0 & 0x80) != 0;
                int opcode = b0 & 0x0f;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7f;
                if (len == 126) {
                    len = ((long) in.read() << 8) | in.read();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | in.read();
                }
                byte[] mask = new byte[4];
                if (masked) readFully(mask);
                byte[] data = new byte[(int) len];
                readFully(data);
                if (masked) for (int i = 0; i < data.length; i++) data[i] ^= mask[i % 4];

                if (opcode == 0x8) return null;          // close
                if (opcode == 0x9) { sendPong(data); continue; }
                if (opcode == 0xA) continue;             // pong
                acc.write(data);
                if (fin) return acc.toByteArray();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private void sendPong(byte[] data) {
        try {
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            frame.write(0x8A);
            frame.write(0x80 | data.length);
            byte[] mask = new byte[4];
            random.nextBytes(mask);
            frame.write(mask);
            for (int i = 0; i < data.length; i++) frame.write(data[i] ^ mask[i % 4]);
            out.write(frame.toByteArray());
            out.flush();
        } catch (Exception ignored) { }
    }

    private void readFully(byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new IOException("eof");
            off += n;
        }
    }

    @Override public void close() {
        try { if (ssl != null) ssl.close(); } catch (Exception ignored) { }
        try { if (raw != null) raw.close(); } catch (Exception ignored) { }
    }
}
