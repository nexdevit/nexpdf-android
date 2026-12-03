package com.nexdevit.nexpdf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * {@link NexPdfSyncClient} with the real engine (host-built libnexpdf_jni over libnexpdf_ffi) against a
 * running NexPDF WebViewer server: WebSocket and SSE clients, annotation and page changes, presence.
 * Run by {@code scripts/sync-e2e.sh android}, which builds the libraries, starts the server and sets
 * {@code NEXPDF_SYNC_E2E_URL}.
 */
public final class NexPdfSyncE2ETest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
    }

    private static void until(String what, Callable<Boolean> cond) throws Exception {
        for (int i = 0; i < 1000; i++) {
            if (cond.call()) return;
            Thread.sleep(20);
        }
        throw new AssertionError("timed out waiting for " + what);
    }

    static final class Client {
        final long doc;
        final NexPdfSyncClient sync;

        Client(String url, String id, NexPdfSyncClient.Transport transport) throws Exception {
            NexPdfSyncClient.Options probe = new NexPdfSyncClient.Options(url);
            probe.clientId = id + "-dl";
            NexPdfSyncClient dl = new NexPdfSyncClient(new NexPdfSyncClient.Engine() {
                @Override public void setClientId(String c) {}
                @Override public String exportLocalJson(long s) { return "{\"changes\":[]}"; }
                @Override public String applyJson(String j) { return "{}"; }
            }, probe, null);
            byte[] pdf = dl.downloadDocument();
            doc = NexPdfJni.openBytes(pdf);
            check(doc != 0, "open: " + NexPdfJni.lastError());
            NexPdfSyncClient.Options o = new NexPdfSyncClient.Options(url);
            o.clientId = id;
            o.name = id;
            o.since = dl.seq();
            o.flushIntervalMs = 0;
            o.reconnectDelayMs = 200;
            o.transport = transport;
            sync = new NexPdfSyncClient(NexPdfSyncJni.engine(doc), o, new NexPdfSyncClient.Listener() {
                @Override public void onError(Throwable e) { System.err.println("sync " + id + ": " + e); }
            });
            sync.connect();
            check(sync.awaitOnline(20_000), id + " online");
        }

        int pages() {
            synchronized (sync.lock) {
                return NexPdfJni.pageCount(doc);
            }
        }

        long rotation(int page) {
            synchronized (sync.lock) {
                return SyncJson.num(SyncJson.parseObject(NexPdfJni.pageViewJson(doc, page)).get("rotation"), -1);
            }
        }

        boolean hasAnnotation(int page, String contents) {
            synchronized (sync.lock) {
                String json = NexPdfJni.annotationsJson(doc, page);
                for (Object o : SyncJson.arr(SyncJson.parse(json))) {
                    if (contents.equals(SyncJson.obj(o).get("contents"))) return true;
                }
                return false;
            }
        }

        List<String> state() {
            synchronized (sync.lock) {
                List<String> out = new ArrayList<>();
                for (Object o : SyncJson.arr(SyncJson.parseObject(NexPdfSyncJni.snapshotJson(doc)).get("changes"))) {
                    Map<String, Object> c = SyncJson.obj(o);
                    Map<String, Object> v = SyncJson.obj(c.get("version"));
                    out.add(c.get("id") + " " + v.get("lamport") + "@" + v.get("client") + " " + c.get("deleted") + " " + c.get("hash"));
                }
                Collections.sort(out);
                return out;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        String url = System.getenv("NEXPDF_SYNC_E2E_URL");
        if (url == null || url.isEmpty()) {
            System.out.println("NexPdfSyncE2ETest: skipped (set NEXPDF_SYNC_E2E_URL; scripts/sync-e2e.sh android)");
            return;
        }
        String license = System.getenv("NEXPDF_SYNC_E2E_LICENSE");
        if (license != null) {
            String key = new String(Files.readAllBytes(Paths.get(license)), StandardCharsets.UTF_8);
            check(NexPdfJni.licenseActivate(key, "server", "nexpdf-webviewer") >= 1, "license: " + NexPdfJni.lastError());
        }
        Client alice = new Client(url, "alice-jvm", NexPdfSyncClient.Transport.AUTO);
        Client bob = new Client(url, "bob-jvm", NexPdfSyncClient.Transport.WEBSOCKET);
        check(alice.sync.transport() == NexPdfSyncClient.Transport.WEBSOCKET, "AUTO picks the socket");
        check(bob.sync.transport() == NexPdfSyncClient.Transport.WEBSOCKET, "socket");
        int pages0 = alice.pages();

        // Alice annotates, rotates page 0 and adds a page; Bob gets all three over his socket.
        synchronized (alice.sync.lock) {
            check(NexPdfJni.addAnnotation(alice.doc, 0, "Square", "#FF0000", 1, "from android", 50, 50, 150, 120), "annotate");
            check(NexPdfJni.rotatePage(alice.doc, 0, 90), "rotate");
            check(NexPdfJni.addBlankPage(alice.doc), "add page");
        }
        String pushed = alice.sync.flush();
        check(pushed != null && SyncJson.arr(SyncJson.parseObject(pushed).get("errors")).isEmpty(), "push: " + pushed);
        until("Bob has Alice's edits", () -> bob.pages() == pages0 + 1 && bob.rotation(0) == 90 && bob.hasAnnotation(0, "from android"));

        // Bob deletes the new page; Alice follows.
        synchronized (bob.sync.lock) {
            check(NexPdfJni.deletePage(bob.doc, pages0), "delete page");
        }
        bob.sync.flush();
        until("Alice lost the page", () -> alice.pages() == pages0);

        // Presence over the socket.
        bob.sync.setPresence(0, new double[] {10, 20});
        until("Alice sees Bob", () -> alice.sync.peers().stream().anyMatch(p -> p.client.equals("bob-jvm") && p.cursor != null && p.cursor[1] == 20));

        // An SSE client catches up and pushes over POST.
        Client carol = new Client(url, "carol-jvm", NexPdfSyncClient.Transport.SSE);
        check(carol.sync.transport() == NexPdfSyncClient.Transport.SSE, "SSE");
        until("Carol caught up", () -> carol.pages() == pages0 && carol.rotation(0) == 90 && carol.hasAnnotation(0, "from android"));
        synchronized (carol.sync.lock) {
            check(NexPdfJni.rotatePage(carol.doc, 0, 180), "rotate");
        }
        carol.sync.flush();
        until("the rotation reached the socket clients", () -> alice.rotation(0) == 270 && bob.rotation(0) == 270);

        check(alice.state().equals(bob.state()), "alice = bob:\n" + alice.state() + "\n" + bob.state());
        check(alice.state().equals(carol.state()), "alice = carol:\n" + alice.state() + "\n" + carol.state());
        for (Client c : new Client[] {alice, bob, carol}) {
            c.sync.close();
            NexPdfJni.free(c.doc);
        }
        System.out.println("NexPdfSyncE2ETest: all passed");
        System.exit(0);
    }
}
