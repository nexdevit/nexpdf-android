package com.nexdevit.nexpdf;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Plain-JVM test of {@link NexPdfSyncClient} against a scripted SSE server and a stub engine (no native
 * library needed; merge rules are tested in Rust). Run: {@code java NexPdfSyncClientTest} after javac.
 */
public final class NexPdfSyncClientTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
    }

    private static void until(BooleanSupplier cond, String what) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(10);
        }
        throw new AssertionError("timed out waiting for " + what);
    }

    static final class StubEngine implements NexPdfSyncClient.Engine {
        volatile String clientId;
        final List<Map<String, Object>> applied = new CopyOnWriteArrayList<>();
        final List<Object> pending = new ArrayList<>();
        long clock;

        @Override public void setClientId(String id) { clientId = id; }

        @Override public synchronized String exportLocalJson(long since) {
            List<Object> out = new ArrayList<>();
            for (Object o : pending) {
                if (SyncJson.num(SyncJson.obj(SyncJson.obj(o).get("version")).get("lamport"), 0) > since) out.add(o);
            }
            Map<String, Object> set = new LinkedHashMap<>();
            set.put("format", "nexpdf-sync/1");
            set.put("client", clientId);
            set.put("clock", clock);
            set.put("changes", out);
            return SyncJson.write(set);
        }

        @Override public String applyJson(String json) {
            Map<String, Object> set = SyncJson.parseObject(json);
            applied.add(set);
            List<Object> ids = new ArrayList<>();
            List<Object> conflicts = new ArrayList<>();
            for (Object o : SyncJson.arr(set.get("changes"))) {
                Map<String, Object> c = SyncJson.obj(o);
                ids.add(c.get("id"));
                if (Boolean.TRUE.equals(SyncJson.obj(c.get("data")).get("conflict"))) conflicts.add(Collections.singletonMap("id", c.get("id")));
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("ok", true);
            r.put("applied", ids);
            r.put("conflicts", conflicts);
            return SyncJson.write(r);
        }

        synchronized void edit(String id) {
            clock++;
            pending.add(change(id, clientId, clock, false));
        }
    }

    static Map<String, Object> change(String id, String client, long lamport, boolean conflict) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("lamport", lamport);
        v.put("client", client);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("page", 0L);
        if (conflict) data.put("conflict", true);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", id);
        c.put("type", "annotation");
        c.put("version", v);
        c.put("deleted", false);
        c.put("data", data);
        return c;
    }

    /** Scripted server: each stream connection takes its events from a queue; "END" closes it. */
    static final class FakeServer {
        final HttpServer http;
        final List<BlockingQueue<String>> streams = new CopyOnWriteArrayList<>();
        final List<String> streamQueries = new CopyOnWriteArrayList<>();
        final List<String> authHeaders = new CopyOnWriteArrayList<>();
        final List<Map<String, Object>> pushes = new CopyOnWriteArrayList<>();
        final List<Map<String, Object>> presence = new CopyOnWriteArrayList<>();
        volatile int streamStatus = 200;
        volatile boolean failPush;

        FakeServer() throws IOException {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            http.createContext("/s/abc/api/sync/stream", this::stream);
            http.createContext("/s/abc/api/sync/push", ex -> {
                Map<String, Object> set = SyncJson.parseObject(body(ex));
                pushes.add(set);
                List<Object> ids = new ArrayList<>();
                for (Object o : SyncJson.arr(set.get("changes"))) ids.add(SyncJson.obj(o).get("id"));
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("ok", !failPush);
                r.put("seq", 10L + pushes.size());
                r.put("applied", ids);
                r.put("conflicts", new ArrayList<>());
                if (failPush) r.put("error", "boom");
                reply(ex, failPush ? 500 : 200, SyncJson.write(r));
            });
            http.createContext("/s/abc/api/sync/presence", ex -> {
                presence.add(SyncJson.parseObject(body(ex)));
                reply(ex, 200, "{\"ok\":true}");
            });
            http.createContext("/s/abc/api/sync/document", ex -> {
                ex.getResponseHeaders().add("X-Sync-Seq", "42");
                byte[] pdf = "%PDF-1.7 fake".getBytes(StandardCharsets.US_ASCII);
                ex.sendResponseHeaders(200, pdf.length);
                try (OutputStream o = ex.getResponseBody()) {
                    o.write(pdf);
                }
            });
            http.setExecutor(java.util.concurrent.Executors.newCachedThreadPool()); // streams block their thread
            http.start();
        }

        String url() {
            return "http://127.0.0.1:" + http.getAddress().getPort() + "/s/abc/";
        }

        void send(int stream, String event, String json) throws InterruptedException {
            until(() -> streams.size() > stream, "stream " + stream);
            streams.get(stream).add("event: " + event + "\r\ndata: " + json + "\r\n\r\n");
        }

        private void stream(HttpExchange ex) throws IOException {
            streamQueries.add(ex.getRequestURI().getRawQuery());
            authHeaders.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
            if (streamStatus != 200) {
                reply(ex, streamStatus, "no");
                return;
            }
            BlockingQueue<String> q = new LinkedBlockingQueue<>();
            ex.getResponseHeaders().add("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            streams.add(q);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(": hi\n\n".getBytes(StandardCharsets.UTF_8));
                o.flush();
                for (;;) {
                    String m = q.poll(5, TimeUnit.SECONDS);
                    if (m == null) m = ": ping\n\n";
                    if (m.equals("END")) return;
                    o.write(m.getBytes(StandardCharsets.UTF_8));
                    o.flush();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // client went away
            }
        }

        private static String body(HttpExchange ex) throws IOException {
            return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        }

        private static void reply(HttpExchange ex, int code, String s) throws IOException {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(code, b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        }
    }

    static void testJson() {
        Object v = SyncJson.parse(" {\"a\":[1,-2.5,true,null,\"x\\\"\\u00e9\\n\"],\"b\":{}} ");
        check(SyncJson.write(v).equals("{\"a\":[1,-2.5,true,null,\"x\\\"é\\n\"],\"b\":{}}"), "json round trip: " + SyncJson.write(v));
        check(SyncJson.num(SyncJson.parseObject("{\"n\":18446744073709}").get("n"), 0) == 18446744073709L, "large integer");
        boolean threw = false;
        try {
            SyncJson.parse("{\"a\":1,}");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "trailing comma rejected");
    }

    static void testSseParser() {
        List<String> got = new ArrayList<>();
        NexPdfSyncClient.SseParser p = new NexPdfSyncClient.SseParser((e, d) -> got.add(e + "|" + d));
        for (String l : new String[] {"event: changes", "data: {\"a\":1}", "", ": ping", "", "data: l1", "data:l2", "", "event:x"}) p.line(l);
        check(got.equals(List.of("changes|{\"a\":1}", "message|l1\nl2")), "sse events: " + got);
    }

    static void testStreamPresenceAndEchoes() throws Exception {
        FakeServer server = new FakeServer();
        StubEngine engine = new StubEngine();
        NexPdfSyncClient.Options o = new NexPdfSyncClient.Options(server.url());
        o.clientId = "me";
        o.name = "Me Too";
        o.token = "nxt_1";
        o.flushIntervalMs = 0;
        List<String> remote = new CopyOnWriteArrayList<>();
        List<String> conflicts = new CopyOnWriteArrayList<>();
        List<List<NexPdfSyncClient.Peer>> peers = new CopyOnWriteArrayList<>();
        NexPdfSyncClient sync = new NexPdfSyncClient(engine, o, new NexPdfSyncClient.Listener() {
            @Override public void onRemote(String report, int n) { remote.add(report); }
            @Override public void onConflict(String c) { conflicts.add(c); }
            @Override public void onPresence(List<NexPdfSyncClient.Peer> p) { peers.add(p); }
        });
        try {
            check("me".equals(engine.clientId), "client id set on the engine");
            sync.connect();
            server.send(0, "hello", "{\"seq\":3,\"clock\":2,\"client\":\"me\"}");
            check(sync.awaitOnline(5000), "online after hello");
            check(sync.transport() == NexPdfSyncClient.Transport.SSE, "falls back to SSE without a socket endpoint");
            check(server.streamQueries.get(0).equals("since=0&client=me&name=Me+Too"), "stream query: " + server.streamQueries.get(0));
            check(server.authHeaders.get(0).equals("Bearer nxt_1"), "bearer token");

            Map<String, Object> batch = new LinkedHashMap<>();
            batch.put("client", "bob");
            batch.put("seq", 5L);
            batch.put("changes", List.of(change("a1", "bob", 4, false), change("a2", "me", 3, false)));
            server.send(0, "changes", SyncJson.write(batch));
            until(() -> remote.size() == 1, "remote");
            List<Object> ids = new ArrayList<>();
            for (Object c : SyncJson.arr(engine.applied.get(0).get("changes"))) ids.add(SyncJson.obj(c).get("id"));
            check(ids.equals(List.of("a1")), "own changes are skipped: " + ids);
            until(() -> sync.seq() == 5, "seq 5");

            server.send(0, "changes", "{\"client\":\"me\",\"seq\":6,\"changes\":[" + SyncJson.write(change("a3", "me", 5, false)) + "]}");
            until(() -> sync.seq() == 6, "seq 6");
            check(engine.applied.size() == 1, "an echo applies nothing");

            server.send(0, "changes", "{\"client\":\"carol\",\"seq\":7,\"changes\":[" + SyncJson.write(change("a4", "carol", 9, true)) + "]}");
            until(() -> conflicts.size() == 1, "conflict");

            server.send(0, "presence", "{\"peers\":[{\"client\":\"me\"},{\"client\":\"bob\",\"name\":\"Bob\",\"page\":2,\"cursor\":{\"x\":1.5,\"y\":2}}]}");
            until(() -> peers.size() == 1, "presence");
            check(sync.peers().size() == 1 && sync.peers().get(0).client.equals("bob"), "peers exclude self");
            check(sync.peers().get(0).page == 2 && sync.peers().get(0).cursor[0] == 1.5, "peer page and cursor");

            sync.setPresence(4, new double[] {5, 6});
            check(SyncJson.write(server.presence.get(0)).equals("{\"client\":\"me\",\"name\":\"Me Too\",\"color\":\"\",\"page\":4,\"cursor\":{\"x\":5,\"y\":6}}"),
                "presence body: " + SyncJson.write(server.presence.get(0)));

            byte[] pdf = sync.downloadDocument();
            check(new String(pdf, StandardCharsets.US_ASCII).startsWith("%PDF") && sync.seq() == 42, "document download sets seq");
        } finally {
            sync.close();
            server.http.stop(0);
        }
        check(sync.status() == NexPdfSyncClient.Status.CLOSED, "closed");
    }

    static void testFlush() throws Exception {
        FakeServer server = new FakeServer();
        StubEngine engine = new StubEngine();
        NexPdfSyncClient.Options o = new NexPdfSyncClient.Options(server.url());
        o.clientId = "me";
        o.flushIntervalMs = 0;
        NexPdfSyncClient sync = new NexPdfSyncClient(engine, o, null);
        try {
            check(sync.flush() == null && server.pushes.isEmpty(), "nothing to push");
            engine.edit("x1");
            engine.edit("x2");
            String r = sync.flush();
            check(r != null && SyncJson.write(SyncJson.parseObject(r).get("applied")).equals("[\"x1\",\"x2\"]"), "pushed both: " + r);
            check(sync.pushedClock() == 2 && sync.flush() == null, "already pushed");
            engine.edit("x3");
            server.failPush = true;
            boolean threw = false;
            try {
                sync.flush();
            } catch (IOException e) {
                threw = e.getMessage().contains("HTTP 500") && e.getMessage().contains("boom");
            }
            check(threw && sync.pushedClock() == 2, "failed push is not counted");
            server.failPush = false;
            r = sync.flush();
            check(SyncJson.write(SyncJson.parseObject(r).get("applied")).equals("[\"x3\"]") && sync.pushedClock() == 3, "retry pushes x3");
        } finally {
            server.http.stop(0);
        }
    }

    static void testReconnectAndFatal() throws Exception {
        FakeServer server = new FakeServer();
        NexPdfSyncClient.Options o = new NexPdfSyncClient.Options(server.url());
        o.clientId = "me";
        o.flushIntervalMs = 0;
        o.reconnectDelayMs = 20;
        List<NexPdfSyncClient.Status> statuses = new CopyOnWriteArrayList<>();
        NexPdfSyncClient sync = new NexPdfSyncClient(new StubEngine(), o, new NexPdfSyncClient.Listener() {
            @Override public void onStatus(NexPdfSyncClient.Status s) { statuses.add(s); }
        });
        try {
            sync.connect();
            server.send(0, "hello", "{\"seq\":0}");
            check(sync.awaitOnline(5000), "online");
            server.send(0, "changes", "{\"client\":\"bob\",\"seq\":8,\"changes\":[]}");
            until(() -> sync.seq() == 8, "seq 8");
            server.streams.get(0).add("END");
            server.send(1, "hello", "{\"seq\":8}");
            until(() -> sync.status() == NexPdfSyncClient.Status.ONLINE && statuses.size() >= 5, "online again");
            check(server.streamQueries.get(1).startsWith("since=8&"), "resumes from seq: " + server.streamQueries.get(1));
            check(statuses.subList(0, 5).equals(List.of(NexPdfSyncClient.Status.CONNECTING, NexPdfSyncClient.Status.ONLINE,
                NexPdfSyncClient.Status.OFFLINE, NexPdfSyncClient.Status.CONNECTING, NexPdfSyncClient.Status.ONLINE)), "statuses: " + statuses);
            sync.close();

            server.streamStatus = 401;
            List<Throwable> errors = new CopyOnWriteArrayList<>();
            NexPdfSyncClient denied = new NexPdfSyncClient(new StubEngine(), o, new NexPdfSyncClient.Listener() {
                @Override public void onError(Throwable e) { errors.add(e); }
            });
            int before = server.streamQueries.size();
            denied.connect();
            check(!denied.awaitOnline(5000), "rejected token never goes online");
            check(denied.status() == NexPdfSyncClient.Status.CLOSED && errors.get(0).getMessage().contains("HTTP 401"), "401 closes the client");
            Thread.sleep(100);
            check(server.streamQueries.size() == before + 1, "a rejected token is not retried");
        } finally {
            sync.close();
            server.http.stop(0);
        }
    }

    static void testSocketHelpers() {
        // RFC 6455 section 1.3.
        check(NexPdfSyncSocket.acceptKey("dGhlIHNhbXBsZSBub25jZQ==").equals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo="), "accept key");
        check(NexPdfSyncSocket.base64(new byte[] {1, 2}).equals("AQI=") && NexPdfSyncSocket.base64(new byte[] {1}).equals("AQ=="), "base64 padding");
    }

    public static void main(String[] args) throws Exception {
        testJson();
        testSocketHelpers();
        testSseParser();
        testStreamPresenceAndEchoes();
        testFlush();
        testReconnectAndFatal();
        System.out.println("NexPdfSyncClientTest: all passed");
        System.exit(0); // the fake servers' idle pool threads would keep the JVM alive
    }
}
