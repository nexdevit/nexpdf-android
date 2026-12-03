package com.nexdevit.nexpdf;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Real-time collaboration client for a NexPDF webviewer sync endpoint (WebSocket, or Server-Sent
 * Events + POST when the socket cannot be opened; protocol in crates/nexpdf-annot/SYNC.md). Same
 * behaviour as the web/Node/Swift NexPdfSync clients: remote changes are merged into the local
 * document (last writer wins per property), local changes are pushed every
 * {@link Options#flushIntervalMs}, the connection reconnects and resumes from the last sequence.
 *
 * <pre>
 * NexPdfSyncClient.Options o = new NexPdfSyncClient.Options("https://host/s/abc");
 * o.token = "nxt_…"; o.name = "Ana"; o.callbackExecutor = context.getMainExecutor();
 * NexPdfSyncClient sync = new NexPdfSyncClient(NexPdfSyncJni.engine(docHandle), o, listener);
 * sync.connect();
 * </pre>
 *
 * Engine calls run on the client's own threads while holding {@link #lock}; synchronize the app's own
 * edits of the same document on that lock. {@link #flush}, {@link #setPresence} and
 * {@link #downloadDocument} do network I/O: call them off the Android main thread. {@link #close()}
 * may be called from any thread, the main thread included: it waits for an engine call in progress,
 * detaches the engine (so the document can be freed as soon as it returns) and closes the
 * connection on a background thread.
 *
 * <p>Cleartext {@code http://} URLs (which would carry the bearer token unencrypted) are refused
 * unless the host is loopback or {@link Options#allowCleartext} is set.
 */
public final class NexPdfSyncClient {
    /** The document operations the client needs (see {@link NexPdfSyncJni#engine(long)}). */
    public interface Engine {
        void setClientId(String clientId);
        String exportLocalJson(long sinceVersion);
        String applyJson(String changesJson);
    }

    public enum Status { CONNECTING, ONLINE, OFFLINE, CLOSED }

    /** {@code AUTO}: WebSocket, else SSE + POST (proxies that do not pass upgrades). */
    public enum Transport { AUTO, WEBSOCKET, SSE }

    /** Someone else connected to the same document. */
    public static final class Peer {
        public final String client, name, color, user;
        public final long page;
        /** Cursor in PDF points, or null. */
        public final double[] cursor;

        Peer(Map<String, Object> m) {
            client = SyncJson.str(m.get("client"), "");
            name = SyncJson.str(m.get("name"), "");
            color = SyncJson.str(m.get("color"), "");
            user = SyncJson.str(m.get("user"), "");
            page = SyncJson.num(m.get("page"), 0);
            Map<String, Object> c = SyncJson.obj(m.get("cursor"));
            cursor = c == null ? null : new double[] {SyncJson.dbl(c.get("x"), 0), SyncJson.dbl(c.get("y"), 0)};
        }
    }

    /** Callbacks (all optional). JSON arguments are the engine's / server's reports as text. */
    public interface Listener {
        default void onRemote(String applyReportJson, int changeCount) {}
        default void onPushed(String pushResultJson) {}
        default void onConflict(String conflictsJson) {}
        default void onPresence(List<Peer> peers) {}
        default void onStatus(Status status) {}
        /** The document was replaced on the server: download it again and {@link #attach} it. */
        default void onReload(long seq) {}
        default void onError(Throwable error) {}
    }

    public static final class Options {
        /** Base URL of the viewer session, e.g. {@code https://host/s/<session>}. */
        public final String url;
        public String clientId;
        public String name = "";
        public String color = "";
        /** Session token, sent as {@code Authorization: Bearer}. */
        public String token;
        /** Server sequence to resume from (0 = everything since the document was loaded). */
        public long since;
        /** Push interval; 0 = only on {@link #flush()}. */
        public long flushIntervalMs = 1000;
        public long reconnectDelayMs = 1000;
        public int connectTimeoutMs = 15000;
        public Transport transport = Transport.AUTO;
        /** Where listener callbacks run (e.g. the main executor); null = the client's thread. */
        public Executor callbackExecutor;
        /**
         * Allows an {@code http://} (and so {@code ws://}) URL to a host other than loopback. The
         * session token then travels unencrypted: only for trusted networks.
         */
        public boolean allowCleartext;

        public Options(String url) {
            this.url = url;
        }
    }

    /** Held during every engine call (and while {@link #close()} detaches the engine). */
    public final Object lock = new Object();
    private final Object flushLock = new Object();
    public final String clientId;

    private final Options opts;
    private final String base;
    private final Listener listener;
    /** Guarded by {@link #lock}; null once closed (until {@link #attach}). */
    private Engine engine;
    private volatile long seq;
    /** The last remote batch could not be applied: reconnect from {@link #seq} with back-off. */
    private volatile boolean applyFailed;
    private volatile long pushedClock;
    private volatile Status status = Status.CLOSED;
    private volatile List<Peer> peers = Collections.emptyList();
    private volatile boolean closed = true;
    private volatile HttpURLConnection stream;
    private volatile CountDownLatch online = new CountDownLatch(1);
    private Thread streamThread, flushThread;
    private volatile NexPdfSyncSocket socket;
    /** The transport of the current connection (null while not connected). */
    private volatile Transport connected;
    /** The socket never reached hello: {@code AUTO} stays on SSE. */
    private volatile boolean socketFailed;
    private final Map<Long, CompletableFuture<Map<String, Object>>> requests = new ConcurrentHashMap<>();
    private final AtomicLong nextRequest = new AtomicLong(1);

    public NexPdfSyncClient(Engine engine, Options options, Listener listener) {
        if (engine == null) throw new NullPointerException("engine");
        this.opts = options;
        this.base = options.url.replaceAll("/+$", "");
        checkTransportSecurity(base, options.allowCleartext);
        this.clientId = options.clientId != null && !options.clientId.isEmpty() ? options.clientId : UUID.randomUUID().toString();
        this.seq = options.since;
        this.listener = listener != null ? listener : new Listener() {};
        this.engine = engine;
        synchronized (lock) {
            engine.setClientId(clientId);
        }
    }

    public long seq() { return seq; }
    public long pushedClock() { return pushedClock; }
    public Status status() { return status; }
    public List<Peer> peers() { return peers; }
    /** {@code WEBSOCKET} or {@code SSE} while connected, else null. */
    public Transport transport() { return connected; }

    /** Refuses http:// to a non-loopback host unless the caller opted in. */
    static void checkTransportSecurity(String url, boolean allowCleartext) {
        java.net.URI u;
        try {
            u = java.net.URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("sync url: " + e.getMessage(), e);
        }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.ROOT);
        if (scheme.equals("https") || scheme.equals("wss")) return;
        if (!scheme.equals("http") && !scheme.equals("ws")) throw new IllegalArgumentException("sync url must be https:// (or http:// to loopback): " + url);
        if (allowCleartext || isLoopback(u.getHost())) return;
        throw new IllegalArgumentException("sync url is cleartext http:// to " + u.getHost()
            + ": the session token would travel unencrypted. Use https://, or set Options.allowCleartext.");
    }

    /** Literal loopback names only (no DNS lookup: the constructor may run on the main thread). */
    static boolean isLoopback(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(java.util.Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        return h.equals("localhost") || h.endsWith(".localhost") || h.equals("::1") || h.equals("0:0:0:0:0:0:0:1")
            || h.matches("127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
    }

    /** Opens the change stream in the background (reconnecting by itself). */
    public synchronized void connect() {
        if (!closed) return;
        synchronized (lock) {
            if (engine == null) throw new IllegalStateException("sync client closed: attach() a document before connecting again");
        }
        closed = false;
        online = new CountDownLatch(1);
        streamThread = new Thread(this::streamLoop, "nexpdf-sync-stream");
        streamThread.setDaemon(true);
        streamThread.start();
        if (opts.flushIntervalMs > 0) {
            flushThread = new Thread(this::flushLoop, "nexpdf-sync-flush");
            flushThread.setDaemon(true);
            flushThread.start();
        }
    }

    /** Waits until the server said hello; false on timeout or when the client closed. */
    public boolean awaitOnline(long timeoutMs) throws InterruptedException {
        return online.await(timeoutMs, TimeUnit.MILLISECONDS) && status == Status.ONLINE;
    }

    /**
     * Stops syncing (pending local edits stay in the document; {@link #flush()} first to send them).
     * Safe on any thread and idempotent; never throws. When it returns no engine call is running and
     * none will start, so the document may be freed. The network connection is closed on a
     * background thread (no network I/O on the caller's thread). To sync again, {@link #attach} a
     * document and {@link #connect()}.
     */
    public void close() {
        Thread st, ft;
        NexPdfSyncSocket s;
        HttpURLConnection c;
        synchronized (this) {
            closed = true;
            st = streamThread;
            ft = flushThread;
            streamThread = flushThread = null;
            s = socket;
            c = stream;
        }
        try {
            // Waits for an engine call in progress; every engine call checks under the lock.
            synchronized (lock) {
                engine = null;
            }
        } finally {
            Thread self = Thread.currentThread();
            try {
                if (st != null && st != self) st.interrupt();
                if (ft != null && ft != self) ft.interrupt();
            } catch (RuntimeException ignored) {
                // a security manager may refuse; the threads still see closed
            }
            if (s != null || c != null) closeInBackground(s, c);
            try {
                setStatus(Status.CLOSED);
            } catch (RuntimeException ignored) {
                // e.g. the callback executor was shut down
            }
            online.countDown();
        }
    }

    private static void closeInBackground(NexPdfSyncSocket s, HttpURLConnection c) {
        Runnable r = () -> {
            try {
                if (s != null) s.close();
            } catch (RuntimeException ignored) {
                // best effort
            }
            try {
                if (c != null) c.disconnect();
            } catch (RuntimeException ignored) {
                // best effort
            }
        };
        try {
            Thread t = new Thread(r, "nexpdf-sync-close");
            t.setDaemon(true);
            t.start();
        } catch (RuntimeException | OutOfMemoryError e) {
            // No thread: the stream thread notices closed on its next read timeout and closes itself.
        }
    }

    /** Switches to another document (e.g. reopened after {@link Listener#onReload}). */
    public void attach(Engine e) {
        if (e == null) throw new NullPointerException("engine");
        synchronized (lock) {
            engine = e;
            e.setClientId(clientId);
            pushedClock = 0;
        }
    }

    // ── stream ──

    private String streamQuery() {
        StringBuilder q = new StringBuilder("since=").append(seq).append("&client=").append(enc(clientId));
        if (!opts.name.isEmpty()) q.append("&name=").append(enc(opts.name));
        if (!opts.color.isEmpty()) q.append("&color=").append(enc(opts.color));
        return q.toString();
    }

    /** One WebSocket connection; returns whether the server said hello (-1: fatal refusal). */
    private int socketSession() {
        boolean hello = false;
        NexPdfSyncSocket s = null;
        try {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("X-Client", clientId);
            if (opts.token != null && !opts.token.isEmpty()) h.put("Authorization", "Bearer " + opts.token);
            String url = base.replaceFirst("^(?i)http", "ws") + "/api/sync/ws?" + streamQuery();
            s = NexPdfSyncSocket.open(url, h, "nexpdf-sync", opts.connectTimeoutMs, 90_000);
            socket = s;
            if (closed) return 0;
            for (String text; !closed && (text = s.readText()) != null; ) {
                Map<String, Object> m = SyncJson.parseObject(text);
                String event = SyncJson.str(m.get("event"), "");
                Map<String, Object> data = SyncJson.obj(m.get("data"));
                if (data == null) data = Collections.emptyMap();
                if (event.equals("pushed")) {
                    CompletableFuture<Map<String, Object>> f = requests.remove(SyncJson.num(data.get("id"), -1));
                    if (f != null) f.complete(data);
                    continue;
                }
                if (event.equals("hello")) {
                    hello = true;
                    connected = Transport.WEBSOCKET;
                    setStatus(Status.ONLINE);
                    online.countDown();
                }
                handle(event, data);
            }
        } catch (NexPdfSyncSocket.HttpStatusException e) {
            // Without AUTO's SSE fallback a refused token is final, as on the stream.
            if (opts.transport == Transport.WEBSOCKET && (e.status == 401 || e.status == 402 || e.status == 403 || e.status == 404)) {
                emitError(e);
                return -1;
            }
        } catch (Throwable e) {
            // Anything, Errors included: the loop reports OFFLINE and reconnects from seq.
            if (hello && !closed) emitError(e);
        } finally {
            if (s != null) s.close();
            socket = null;
            connected = null;
            IOException gone = new IOException("sync socket closed");
            for (Long id : requests.keySet()) {
                CompletableFuture<Map<String, Object>> f = requests.remove(id);
                if (f != null) f.completeExceptionally(gone);
            }
        }
        return hello ? 1 : 0;
    }

    private void streamLoop() {
        long delay = opts.reconnectDelayMs;
        while (!closed) {
            int outcome;
            try {
                setStatus(Status.CONNECTING);
                outcome = streamSession();
            } catch (Throwable t) {
                // An Error (or anything unexpected) must not end the thread with the status still
                // ONLINE: report it, go OFFLINE and reconnect from the last applied seq.
                outcome = 0;
                if (!closed) emitError(t);
            } finally {
                connected = null;
            }
            if (closed) return;
            if (outcome < 0) {
                close();
                return;
            }
            if (outcome == 2) continue;
            // A session that went online resets the back-off, unless it ended on a batch that could
            // not be applied (retrying that at once would loop).
            if (outcome == 1 && !applyFailed) delay = opts.reconnectDelayMs;
            applyFailed = false;
            setStatus(Status.OFFLINE);
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                return;
            }
            delay = Math.min(delay * 2, 30_000);
        }
    }

    /** One connection: 1 went online and ended, 0 failed, 2 switch to SSE now, -1 fatal refusal. */
    private int streamSession() throws IOException {
        if (opts.transport == Transport.WEBSOCKET || (opts.transport == Transport.AUTO && !socketFailed)) {
            int r = socketSession();
            if (closed) return 0;
            if (r < 0) return -1;
            if (r == 0 && opts.transport == Transport.AUTO) {
                // Upgrades blocked or refused (the SSE request will say why): use SSE.
                socketFailed = true;
                return 2;
            }
            return r;
        }
        try {
            HttpURLConnection c = open(base + "/api/sync/stream?" + streamQuery(), "GET");
            c.setRequestProperty("Accept", "text/event-stream");
            c.setReadTimeout(90_000); // the server sends a comment line at least every few seconds
            stream = c;
            if (closed) return 0;
            int code = c.getResponseCode();
            if (code != 200) {
                IOException e = new IOException("sync stream: HTTP " + code);
                if (code == 401 || code == 402 || code == 403 || code == 404) {
                    emitError(e);
                    return -1;
                }
                throw e;
            }
            SseParser parser = new SseParser((event, data) -> {
                if (event.equals("hello")) {
                    connected = Transport.SSE;
                    setStatus(Status.ONLINE);
                    online.countDown();
                }
                handleEvent(event, data);
            });
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (!closed && (line = r.readLine()) != null) parser.line(line);
            }
            return 1;
        } catch (IOException | RuntimeException e) {
            if (!closed) emitError(e);
            return 0;
        } finally {
            HttpURLConnection c = stream;
            stream = null;
            connected = null;
            if (c != null) {
                try {
                    c.disconnect();
                } catch (RuntimeException ignored) {
                    // best effort
                }
            }
        }
    }

    private void flushLoop() {
        while (!closed) {
            try {
                Thread.sleep(opts.flushIntervalMs);
            } catch (InterruptedException e) {
                return;
            }
            if (status != Status.ONLINE) continue;
            try {
                flush();
            } catch (Throwable e) {
                if (!closed) emitError(e);
            }
        }
    }

    /**
     * Handles one server event (public for custom transports and tests). Throws
     * {@link ApplyFailedException} when a batch of changes could not be applied: {@link #seq()} is
     * then not advanced, and the transport should reconnect from it (the built-in ones do).
     */
    public void handleEvent(String event, String data) {
        Map<String, Object> v;
        try {
            v = SyncJson.parseObject(data);
        } catch (RuntimeException e) {
            emitError(e);
            return;
        }
        handle(event, v);
    }

    private void handle(String event, Map<String, Object> v) {
        switch (event) {
            case "error":
                emitError(new IOException("sync server: " + SyncJson.str(v.get("error"), "error")));
                break;
            case "changes":
                applyRemote(v);
                break;
            case "presence": {
                List<Peer> list = new ArrayList<>();
                for (Object o : SyncJson.arr(v.get("peers"))) {
                    Map<String, Object> m = SyncJson.obj(o);
                    if (m != null && !clientId.equals(m.get("client"))) list.add(new Peer(m));
                }
                peers = Collections.unmodifiableList(list);
                final List<Peer> p = peers;
                emit(() -> listener.onPresence(p));
                break;
            }
            case "reload": {
                seq = Math.max(seq, SyncJson.num(v.get("seq"), 0));
                final long s = seq;
                emit(() -> listener.onReload(s));
                break;
            }
            case "hello": {
                long s = SyncJson.num(v.get("seq"), -1);
                // The server's log restarted below what we saw: catch up from the beginning.
                if (s >= 0 && s < seq) seq = 0;
                break;
            }
            default:
                break;
        }
    }

    /** A remote batch could not be merged; the client reconnects from the last applied seq. */
    public static final class ApplyFailedException extends IllegalStateException {
        ApplyFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Merges a batch from the server (skipping this client's own echoes) and advances {@link #seq()}.
     * On failure seq stays where it was and {@link ApplyFailedException} ends the connection, so the
     * batch is fetched again on reconnect instead of being skipped for good.
     */
    private void applyRemote(Map<String, Object> set) {
        List<Object> changes = new ArrayList<>();
        for (Object o : SyncJson.arr(set.get("changes"))) {
            Map<String, Object> c = SyncJson.obj(o);
            Map<String, Object> ver = c == null ? null : SyncJson.obj(c.get("version"));
            if (c != null && !(ver != null && clientId.equals(ver.get("client")))) changes.add(c);
        }
        if (!changes.isEmpty()) {
            String reportJson;
            try {
                Map<String, Object> filtered = new LinkedHashMap<>(set);
                filtered.put("changes", changes);
                String json = SyncJson.write(filtered);
                synchronized (lock) {
                    // Closed meanwhile: the document may be about to be freed; leave seq alone.
                    if (closed || engine == null) return;
                    reportJson = engine.applyJson(json);
                }
            } catch (RuntimeException | LinkageError e) {
                applyFailed = true;
                throw new ApplyFailedException("sync: remote changes up to seq " + set.get("seq") + " could not be applied: " + e.getMessage(), e);
            }
            try {
                Map<String, Object> report = SyncJson.parseObject(reportJson);
                List<Object> conflicts = SyncJson.arr(report.get("conflicts"));
                if (!conflicts.isEmpty()) {
                    final String cj = SyncJson.write(conflicts);
                    emit(() -> listener.onConflict(cj));
                }
                final int n = changes.size();
                emit(() -> listener.onRemote(reportJson, n));
            } catch (RuntimeException e) {
                // The batch is in the document; only its report is unreadable.
                emitError(e);
            }
        }
        Object s = set.get("seq");
        if (s instanceof Number) seq = Math.max(seq, ((Number) s).longValue());
    }

    // ── push, presence, document ──

    /** Pushes local changes made since the last push; returns the server's result JSON or null when there were none. */
    public String flush() throws IOException {
        // One push at a time; the document lock is held only while exporting, so remote changes
        // keep being applied while the push is on its way (the socket reply comes after them).
        synchronized (flushLock) {
            Map<String, Object> set;
            long clock;
            synchronized (lock) {
                if (engine == null) throw new IOException("sync client closed");
                set = SyncJson.parseObject(engine.exportLocalJson(pushedClock));
                clock = SyncJson.num(set.get("clock"), 0);
                if (SyncJson.arr(set.get("changes")).isEmpty()) {
                    pushedClock = Math.max(pushedClock, clock);
                    return null;
                }
            }
            String body;
            Map<String, Object> result;
            int code;
            NexPdfSyncSocket s = connected == Transport.WEBSOCKET ? socket : null;
            if (s != null) {
                long id = nextRequest.getAndIncrement();
                CompletableFuture<Map<String, Object>> reply = new CompletableFuture<>();
                requests.put(id, reply);
                Map<String, Object> msg = new LinkedHashMap<>();
                msg.put("type", "push");
                msg.put("id", id);
                msg.put("changes", set);
                try {
                    s.sendText(SyncJson.write(msg));
                    result = reply.get(120, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("sync push interrupted", e);
                } catch (ExecutionException | TimeoutException e) {
                    throw new IOException("sync push: " + (e.getCause() != null ? e.getCause().getMessage() : "no reply"), e);
                } finally {
                    requests.remove(id);
                }
                code = (int) SyncJson.num(result.get("status"), 200);
                body = SyncJson.write(result);
            } else {
                HttpURLConnection c = open(base + "/api/sync/push", "POST");
                body = readBody(send(c, SyncJson.write(set)));
                try {
                    result = SyncJson.parseObject(body);
                } catch (RuntimeException e) {
                    result = Collections.emptyMap();
                }
                code = c.getResponseCode();
            }
            if (code != 200 || !Boolean.TRUE.equals(result.get("ok"))) {
                throw new IOException(("sync push: HTTP " + code + " " + SyncJson.str(result.get("error"), "")).trim());
            }
            pushedClock = Math.max(pushedClock, clock);
            List<Object> conflicts = SyncJson.arr(result.get("conflicts"));
            if (!conflicts.isEmpty()) {
                final String cj = SyncJson.write(conflicts);
                emit(() -> listener.onConflict(cj));
            }
            emit(() -> listener.onPushed(body));
            return body;
        }
    }

    /** Shares where this person is: page index and a cursor in PDF points (null = no cursor). */
    public void setPresence(long page, double[] cursor) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("client", clientId);
        m.put("name", opts.name);
        m.put("color", opts.color);
        m.put("page", page);
        Map<String, Object> xy = null;
        if (cursor != null) {
            xy = new LinkedHashMap<>();
            xy.put("x", cursor[0]);
            xy.put("y", cursor[1]);
        }
        m.put("cursor", xy);
        NexPdfSyncSocket s = connected == Transport.WEBSOCKET ? socket : null;
        if (s != null) {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("type", "presence");
            msg.putAll(m);
            s.sendText(SyncJson.write(msg));
            return;
        }
        HttpURLConnection c = open(base + "/api/sync/presence", "POST");
        readBody(send(c, SyncJson.write(m)));
        if (c.getResponseCode() != 200) throw new IOException("sync presence: HTTP " + c.getResponseCode());
    }

    /** The server's current PDF (a fresh starting copy, or after {@link Listener#onReload}); updates {@link #seq()}. */
    public byte[] downloadDocument() throws IOException {
        HttpURLConnection c = open(base + "/api/sync/document", "GET");
        int code = c.getResponseCode();
        if (code != 200) {
            readBody(c);
            throw new IOException("sync document: HTTP " + code);
        }
        String s = c.getHeaderField("X-Sync-Seq");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        if (s != null) {
            try {
                seq = Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                // keep the current seq
            }
        }
        return out.toByteArray();
    }

    // ── plumbing ──

    private HttpURLConnection open(String url, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(opts.connectTimeoutMs);
        c.setReadTimeout(60_000);
        c.setUseCaches(false);
        c.setRequestProperty("X-Client", clientId);
        if (opts.token != null && !opts.token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + opts.token);
        return c;
    }

    private static HttpURLConnection send(HttpURLConnection c, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setFixedLengthStreamingMode(b.length);
        try (OutputStream o = c.getOutputStream()) {
            o.write(b);
        }
        return c;
    }

    private static String readBody(HttpURLConnection c) throws IOException {
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream i = in) {
            byte[] buf = new byte[8192];
            for (int n; (n = i.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void setStatus(Status s) {
        if (s == status) return;
        status = s;
        emit(() -> listener.onStatus(s));
    }

    private void emitError(Throwable e) {
        emit(() -> listener.onError(e));
    }

    private void emit(Runnable r) {
        Runnable safe = () -> {
            try {
                r.run();
            } catch (RuntimeException e) {
                // a failing listener must not stop syncing
            }
        };
        Executor ex = opts.callbackExecutor;
        if (ex != null) ex.execute(safe);
        else safe.run();
    }

    /** Server-Sent Events line parser (lines without their terminators). */
    public static final class SseParser {
        public interface Handler {
            void onEvent(String event, String data);
        }

        private final Handler handler;
        private String event = "";
        private StringBuilder data;

        public SseParser(Handler handler) {
            this.handler = handler;
        }

        public void line(String line) {
            if (line.isEmpty()) {
                if (data != null) handler.onEvent(event.isEmpty() ? "message" : event, data.toString());
                event = "";
                data = null;
                return;
            }
            if (line.charAt(0) == ':') return;
            int colon = line.indexOf(':');
            String field = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) value = value.substring(1);
            if (field.equals("event")) {
                event = value;
            } else if (field.equals("data")) {
                if (data == null) data = new StringBuilder(value);
                else data.append('\n').append(value);
            }
        }
    }
}
