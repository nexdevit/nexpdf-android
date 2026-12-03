package com.nexdevit.nexpdf;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * A minimal RFC 6455 WebSocket client for {@link NexPdfSyncClient} (text messages; pings are
 * answered, fragments joined). {@code ws://} and {@code wss://} (TLS with host name checking).
 * No dependency beyond the Java / Android standard library.
 */
final class NexPdfSyncSocket implements Closeable {
    static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_MESSAGE = 64 * 1024 * 1024;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final SecureRandom random = new SecureRandom();
    /** Serialises frames; {@link #close()} only tries it, so a blocked writer cannot hold up closing. */
    private final ReentrantLock sending = new ReentrantLock();
    private final String protocol;
    private volatile boolean closed;

    private NexPdfSyncSocket(Socket socket, InputStream in, String protocol) throws IOException {
        this.socket = socket;
        this.in = in;
        this.out = socket.getOutputStream();
        this.protocol = protocol;
    }

    /** The subprotocol the server chose (or null). */
    String protocol() {
        return protocol;
    }

    /**
     * Opens {@code url} ({@code ws(s)://host[:port]/path?query}) and performs the opening handshake,
     * offering {@code protocol}. Throws with the HTTP status when the server does not switch.
     * {@code connectTimeoutMs} bounds the TCP connect, the TLS handshake and the HTTP upgrade each;
     * {@code readTimeoutMs} applies to reads once the connection is open.
     */
    static NexPdfSyncSocket open(String url, Map<String, String> headers, String protocol, int connectTimeoutMs, int readTimeoutMs) throws IOException {
        URI u = URI.create(url);
        boolean tls = "wss".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme());
        String host = u.getHost();
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        Socket raw = new Socket();
        Socket s = raw;
        try {
            raw.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            // Without this a server that accepts the TCP connection but never answers the TLS or
            // HTTP handshake would block the stream thread forever.
            raw.setSoTimeout(connectTimeoutMs);
            if (tls) {
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, port, true);
                s = ssl;
                SSLParameters p = ssl.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(p);
                ssl.setSoTimeout(connectTimeoutMs);
                ssl.startHandshake();
            }
        } catch (IOException | RuntimeException | Error e) {
            closeQuietly(s);
            if (s != raw) closeQuietly(raw);
            throw e;
        }
        try {
            s.setTcpNoDelay(true);
            byte[] nonce = new byte[16];
            new SecureRandom().nextBytes(nonce);
            String key = base64(nonce);
            String path = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath()) + (u.getRawQuery() != null ? "?" + u.getRawQuery() : "");
            boolean defaultPort = u.getPort() < 0 || u.getPort() == (tls ? 443 : 80);
            StringBuilder req = new StringBuilder()
                .append("GET ").append(path).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append(defaultPort ? "" : ":" + port).append("\r\n")
                .append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
                .append("Sec-WebSocket-Key: ").append(key).append("\r\n")
                .append("Sec-WebSocket-Version: 13\r\n");
            if (protocol != null) req.append("Sec-WebSocket-Protocol: ").append(protocol).append("\r\n");
            for (Map.Entry<String, String> h : headers.entrySet()) {
                if (h.getValue() != null) req.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
            }
            req.append("\r\n");
            OutputStream o = s.getOutputStream();
            o.write(req.toString().getBytes(StandardCharsets.UTF_8));
            o.flush();

            InputStream in = new BufferedInputStream(s.getInputStream());
            String status = readLine(in);
            String[] parts = status.split(" ");
            int code = parts.length > 1 ? parseInt(parts[1]) : 0;
            String accept = null;
            String chosen = null;
            for (String line; !(line = readLine(in)).isEmpty(); ) {
                int c = line.indexOf(':');
                if (c < 0) continue;
                String name = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
                String value = line.substring(c + 1).trim();
                if (name.equals("sec-websocket-accept")) accept = value;
                else if (name.equals("sec-websocket-protocol")) chosen = value;
            }
            if (code != 101) throw new HttpStatusException(code);
            if (!acceptKey(key).equals(accept)) throw new IOException("sync socket: bad Sec-WebSocket-Accept");
            s.setSoTimeout(readTimeoutMs);
            return new NexPdfSyncSocket(s, in, chosen);
        } catch (IOException | RuntimeException | Error e) {
            closeQuietly(s);
            throw e;
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException | RuntimeException ignored) {
            // nothing to do
        }
    }

    /** The handshake was answered with another status (401, 403, 404, …). */
    static final class HttpStatusException extends IOException {
        final int status;

        HttpStatusException(int status) {
            super("sync socket: HTTP " + status);
            this.status = status;
        }
    }

    /** {@code Sec-WebSocket-Accept} for a {@code Sec-WebSocket-Key}. */
    static String acceptKey(String key) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            return base64(sha1.digest((key + GUID).getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Sends one text message (masked, as clients must). */
    void sendText(String text) throws IOException {
        send(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private void send(int opcode, byte[] payload) throws IOException {
        sending.lock();
        try {
            writeFrame(opcode, payload);
        } finally {
            sending.unlock();
        }
    }

    private void writeFrame(int opcode, byte[] payload) throws IOException {
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        ByteArrayOutputStream f = new ByteArrayOutputStream(payload.length + 14);
        f.write(0x80 | opcode);
        int n = payload.length;
        if (n < 126) {
            f.write(0x80 | n);
        } else if (n <= 0xFFFF) {
            f.write(0x80 | 126);
            f.write(n >>> 8);
            f.write(n);
        } else {
            f.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) f.write((int) ((long) n >>> (8 * i)));
        }
        f.write(mask, 0, 4);
        for (int i = 0; i < n; i++) f.write(payload[i] ^ mask[i % 4]);
        out.write(f.toByteArray());
        out.flush();
    }

    /** The next text message, or null when the server closed the connection. */
    String readText() throws IOException {
        ByteArrayOutputStream msg = null;
        for (;;) {
            int b0 = readByte();
            int b1 = readByte();
            boolean fin = (b0 & 0x80) != 0;
            int opcode = b0 & 0x0F;
            if ((b0 & 0x70) != 0) throw new IOException("sync socket: reserved bits set");
            long len = b1 & 0x7F;
            if (len == 126) {
                len = ((long) readByte() << 8) | readByte();
            } else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) len = (len << 8) | readByte();
            }
            if (len > MAX_MESSAGE || len < 0) throw new IOException("sync socket: message too large");
            byte[] mask = null;
            if ((b1 & 0x80) != 0) {
                mask = new byte[4];
                readFully(mask);
            }
            byte[] payload = new byte[(int) len];
            readFully(payload);
            if (mask != null) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
            switch (opcode) {
                case 0x9: // ping
                    send(0xA, payload);
                    break;
                case 0xA: // pong
                    break;
                case 0x8: { // close: answer it, then we are done
                    byte[] code = payload.length >= 2 ? new byte[] {payload[0], payload[1]} : new byte[0];
                    try {
                        if (!closed) send(0x8, code);
                    } catch (IOException ignored) {
                        // the peer may already be gone
                    }
                    closed = true;
                    socket.close();
                    return null;
                }
                case 0x1:
                case 0x2:
                    if (msg != null) throw new IOException("sync socket: new message inside a fragmented one");
                    if (fin) return new String(payload, StandardCharsets.UTF_8);
                    msg = new ByteArrayOutputStream();
                    msg.write(payload, 0, payload.length);
                    break;
                case 0x0:
                    if (msg == null) throw new IOException("sync socket: continuation without a message");
                    if (msg.size() + payload.length > MAX_MESSAGE) throw new IOException("sync socket: message too large");
                    msg.write(payload, 0, payload.length);
                    if (fin) return new String(msg.toByteArray(), StandardCharsets.UTF_8);
                    break;
                default:
                    throw new IOException("sync socket: unknown opcode " + opcode);
            }
        }
    }

    /**
     * Sends a close frame (best effort) and closes the connection. Idempotent and never throws. It
     * does network I/O: call it off the Android main thread ({@link NexPdfSyncClient#close()} does).
     * The close frame is skipped when another thread is in the middle of writing a frame.
     */
    @Override
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        try {
            if (sending.tryLock()) {
                try {
                    writeFrame(0x8, new byte[] {0x03, (byte) 0xE8}); // 1000 normal closure
                } finally {
                    sending.unlock();
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // already gone
        } finally {
            closeQuietly(socket);
        }
    }

    private int readByte() throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("sync socket closed");
        return b;
    }

    private void readFully(byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new EOFException("sync socket closed");
            off += n;
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new EOFException("sync socket: connection closed during the handshake");
            if (b.size() > 8192) throw new IOException("sync socket: handshake line too long");
            if (c != '\r') b.write(c);
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String base64(byte[] data) {
        final char[] t = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
        StringBuilder out = new StringBuilder((data.length + 2) / 3 * 4);
        for (int i = 0; i < data.length; i += 3) {
            int n = (data[i] & 0xFF) << 16;
            int len = Math.min(3, data.length - i);
            if (len > 1) n |= (data[i + 1] & 0xFF) << 8;
            if (len > 2) n |= data[i + 2] & 0xFF;
            for (int j = 0; j < 4; j++) out.append(j <= len ? t[(n >>> (18 - 6 * j)) & 63] : '=');
        }
        return out.toString();
    }
}
