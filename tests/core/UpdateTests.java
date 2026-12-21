// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.*;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Actual HTTP transport and filesystem staging tests; no real credentials or GitHub writes. */
public final class UpdateTests {
    private static int passed;
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
        passed++; System.out.println("PASS update: " + name);
    }
    private interface Throwing { void run() throws Exception; }
    private static void rejects(Class<? extends Exception> type, Throwing action, String name) throws Exception {
        try { action.run(); } catch (Exception error) { check(type.isInstance(error), name); return; }
        throw new AssertionError("Expected failure: " + name);
    }
    private static String manifest() {
        var text = new StringBuilder("schema=1\nfeature=" + ReleaseManifest.FEATURE
                + "\nversion=0.1.2.test\nrevision=" + "a".repeat(40) + "\ndirectory=releases/0.1.2.test\nfiles=3\n");
        String[] paths = {"p2.index", "content.jar", "artifacts.jar"};
        for (int i=0; i<paths.length; i++) text.append("file.").append(i).append(".path=").append(paths[i])
                .append("\nfile.").append(i).append(".size=3\nfile.").append(i).append(".sha256=")
                .append(UpdateStager.sha256("abc".getBytes(StandardCharsets.UTF_8))).append('\n');
        return text.toString();
    }
    /** Failed new-version downloads must never disturb the previous verified site. */
    private static void verifyInterruptedUpdateRecovery(Path cache, UpdateStager stager,
            ReleaseManifest previous, Path previousReady) throws Exception {
        byte[] oldBytes = "abc".getBytes(StandardCharsets.UTF_8);
        byte[] newBytes = "def".getBytes(StandardCharsets.UTF_8);
        var candidate = ReleaseManifest.parse(manifest()
                .replace("0.1.2.test", "0.1.3.test")
                .replace("a".repeat(40), "b".repeat(40))
                .replace(UpdateStager.sha256(oldBytes), UpdateStager.sha256(newBytes)));

        var calls = new AtomicInteger();
        rejects(IOException.class, () -> stager.stage(candidate, cache, file -> {
            if (calls.incrementAndGet() == 2) throw new IOException("Synthetic connection loss");
            return newBytes;
        }, () -> false, text -> {}), "connection loss after first verified artifact");
        check(calls.get() == 2, "connection loss exercised a partially written candidate");
        verifyPriorSite(cache, previous, previousReady, oldBytes);

        calls.set(0);
        rejects(InterruptedException.class, () -> stager.stage(candidate, cache, file -> {
            if (calls.incrementAndGet() == 2) throw new InterruptedException("Synthetic interrupted fetch");
            return newBytes;
        }, () -> false, text -> {}), "interrupted fetch after first verified artifact");
        check(calls.get() == 2, "interrupted fetch exercised a partially written candidate");
        verifyPriorSite(cache, previous, previousReady, oldBytes);

        calls.set(0);
        rejects(InterruptedIOException.class, () -> stager.stage(candidate, cache, file -> {
            calls.incrementAndGet();
            return newBytes;
        }, () -> calls.get() == 1, text -> {}), "cancel between artifacts");
        check(calls.get() == 1, "cancelled update did not fetch remaining artifacts");
        verifyPriorSite(cache, previous, previousReady, oldBytes);

        calls.set(0);
        rejects(InterruptedIOException.class, () -> stager.stage(candidate, cache, file -> {
            calls.incrementAndGet();
            return newBytes;
        }, () -> calls.get() == candidate.artifacts().size(), text -> {}),
                "cancel after final verified artifact before promotion");
        check(calls.get() == candidate.artifacts().size(), "all candidate files fetched before final cancellation");
        verifyPriorSite(cache, previous, previousReady, oldBytes);

        calls.set(0);
        rejects(IOException.class, () -> stager.stage(candidate, cache, file -> {
            return calls.incrementAndGet() == candidate.artifacts().size() ? oldBytes : newBytes;
        }, () -> false, text -> {}), "same-size corruption in last artifact blocks promotion");
        check(calls.get() == candidate.artifacts().size(), "late integrity failure exercised all fetches");
        verifyPriorSite(cache, previous, previousReady, oldBytes);

        calls.set(0);
        var recovered = stager.stage(candidate, cache, file -> {
            calls.incrementAndGet();
            return newBytes;
        }, () -> false, text -> {});
        check(!recovered.equals(previousReady) && recovered.getFileName().toString().startsWith("ready-0.1.3.test-")
                && calls.get() == candidate.artifacts().size(),
                "successful retry stages complete new version in a separate ready directory");
        for (var file : candidate.artifacts())
            check(Arrays.equals(Files.readAllBytes(recovered.resolve(file.path())), newBytes),
                    "retried candidate preserves verified bytes: " + file.path());
        for (var file : previous.artifacts())
            check(Arrays.equals(Files.readAllBytes(previousReady.resolve(file.path())), oldBytes),
                    "prior verified site remains available: " + file.path());
        try (var files = Files.list(cache)) {
            check(Set.copyOf(files.toList()).equals(Set.of(previousReady, recovered)),
                    "only prior and successfully retried ready sites remain");
        }
    }

    private static void verifyPriorSite(Path cache, ReleaseManifest release, Path ready, byte[] expected)
            throws IOException {
        try (var files = Files.list(cache)) {
            check(files.toList().equals(List.of(ready)),
                    "failed update leaves only the prior verified site; no partial candidate");
        }
        for (var artifact : release.artifacts())
            check(Arrays.equals(Files.readAllBytes(ready.resolve(artifact.path())), expected),
                    "prior verified artifact unchanged: " + artifact.path());
    }

    public static void main(String[] args) throws Exception {
        String valid = manifest();
        var release = ReleaseManifest.parse(valid);
        check(release.version().equals("0.1.2.test") && release.artifacts().size()==3, "valid immutable manifest");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("schema=1", "schema=2")), "unknown schema rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid + "schema=1\n"), "duplicate manifest key rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid + "sch" + "\\u0065ma=1\n"), "escaped duplicate key rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("file.0.path=p2.index", "file.0.path=plugins/CON.jar")), "reserved Windows device filename rejected");
        String aliases = valid.replace("files=3", "files=5") +
                "file.3.path=plugins/Bundle.jar\nfile.3.size=3\nfile.3.sha256=" +
                UpdateStager.sha256("abc".getBytes(StandardCharsets.UTF_8)) +
                "\nfile.4.path=plugins/bundle.jar\nfile.4.size=3\nfile.4.sha256=" +
                UpdateStager.sha256("abc".getBytes(StandardCharsets.UTF_8)) + "\n";
        rejects(IOException.class, () -> ReleaseManifest.parse(aliases), "case-alias update members rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace(ReleaseManifest.FEATURE, "another.feature")), "foreign feature rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("revision=" + "a".repeat(40), "revision=main")), "floating revision rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("version=0.1.2.test", "version=../bad")), "invalid version rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("file.0.path=p2.index", "file.0.path=../p2.index")), "path traversal rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("file.0.path=p2.index", "file.0.path=/p2.index")), "absolute path rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("file.0.path=p2.index", "file.0.path=tools/run.exe")), "executable payload rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("file.1.path=content.jar", "file.1.path=p2.index")), "duplicate file rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("file.1.size=3", "file.1.size=9999999999")), "oversize payload rejected");
        rejects(IOException.class, () -> ReleaseManifest.parse(valid.replace("files=3", "files=999")), "file count bounded");
        rejects(IOException.class, () -> ReleaseManifest.parse("x".repeat(65537)), "manifest size bounded");
        Path cache = Files.createTempDirectory("zew update space Ω-").toRealPath();
        try {
            var stager = new UpdateStager();
            var progress = new AtomicInteger();
            var ready = stager.stage(release, cache, file -> "abc".getBytes(StandardCharsets.UTF_8), () -> false, text -> progress.incrementAndGet());
            check(Files.readString(ready.resolve("content.jar")).equals("abc") && progress.get()==3, "verified staging with progress");
            rejects(IOException.class, () -> stager.stage(release, cache, file -> "xyz".getBytes(StandardCharsets.UTF_8), () -> false, text -> {}), "tampered bytes rejected");
            rejects(IOException.class, () -> stager.stage(release, cache, file -> new byte[0], () -> false, text -> {}), "truncated file rejected");
            rejects(InterruptedIOException.class, () -> stager.stage(release, cache, file -> new byte[0], () -> true, text -> {}), "staging cancellation");
            try (var files = Files.list(cache)) { check(files.count()==1, "partial staging removed; verified release preserved"); }
            // Directory symlinks may require additional privileges on Windows.
            Path link = cache.resolve("cache-link");
            boolean linked = false;
            try {
                Files.createSymbolicLink(link, ready);
                linked = true;
            } catch (UnsupportedOperationException | IOException unavailable) {
                System.out.println("SKIP update cache symlink fixture: " + unavailable);
            }
            if (linked) {
                try {
                    rejects(IOException.class, () -> stager.stage(release, link,
                            file -> new byte[0], () -> false, text -> {}),
                            "symbolic-link cache rejected");
                    rejects(IOException.class, () -> stager.findVerified(release, link, () -> false),
                            "symbolic-link cache lookup rejected");
                } finally {
                    Files.deleteIfExists(link);
                }
            }
            verifyInterruptedUpdateRecovery(cache, stager, release, ready);
            check(stager.findVerified(release, cache, () -> false).orElseThrow().equals(ready),
                    "reuse verified previous site without downloading");
            Files.writeString(ready.resolve("content.jar"), "xyz");
            check(stager.findVerified(release, cache, () -> false).isEmpty(),
                    "same-size corrupted retained site cannot be reused");
            Files.writeString(ready.resolve("content.jar"), "abc");
            Files.writeString(ready.resolve("extra.jar"), "abc");
            check(stager.findVerified(release, cache, () -> false).isEmpty(),
                    "unlisted retained site member prevents reuse");
            Files.delete(ready.resolve("extra.jar"));
            rejects(InterruptedIOException.class, () -> stager.findVerified(release, cache, () -> true),
                    "retained site verification is cancellable");
            check(stager.findVerified(release, cache, () -> false).orElseThrow().equals(ready),
                    "valid previous site remains usable after rejected cache content");
        } finally {
            try (var files=Files.walk(cache)) { for (var path:files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
        }
        var executor = Executors.newCachedThreadPool(r -> { var t=new Thread(r); t.setDaemon(true); return t; });
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var redirects = new AtomicInteger();
        var auth = new AtomicInteger();
        server.setExecutor(executor);
        server.createContext("/raw", exchange -> {
            if ("Bearer synthetic-test-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) auth.incrementAndGet();
            byte[] bytes="abc".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.createContext("/big", exchange -> { byte[] bytes=new byte[1024]; exchange.sendResponseHeaders(200,bytes.length); exchange.getResponseBody().write(bytes); exchange.close(); });
        server.createContext("/redirect", exchange -> { exchange.getResponseHeaders().add("Location","/target"); exchange.sendResponseHeaders(302,-1); exchange.close(); });
        server.createContext("/target", exchange -> { redirects.incrementAndGet(); exchange.sendResponseHeaders(200,-1); exchange.close(); });
        server.createContext("/private", exchange -> { exchange.sendResponseHeaders(401,-1); exchange.close(); });
        server.createContext("/missing", exchange -> { exchange.sendResponseHeaders(404,-1); exchange.close(); });
        server.createContext("/slow", exchange -> {
            try { Thread.sleep(2000); exchange.sendResponseHeaders(200,-1); } catch (Exception ignored) {} finally { exchange.close(); }
        });
        server.start();
        try {
            var http = new BoundedHttp();
            String base="http://127.0.0.1:"+server.getAddress().getPort();
            var raw=http.get(URI.create(base+"/raw"),"synthetic-test-token",3,Duration.ofSeconds(5),()->false);
            check(Arrays.equals(raw,"abc".getBytes(StandardCharsets.UTF_8)) && auth.get()==1,"raw bytes and private authorization header");
            rejects(IOException.class,()->http.get(URI.create(base+"/raw"),"synthetic-secret\ninvalid",100,Duration.ofSeconds(5),()->false),"malformed credential rejected before header construction");
            rejects(IOException.class,()->http.get(URI.create(base+"/big"),"",10,Duration.ofSeconds(5),()->false),"HTTP body size bounded");
            rejects(IOException.class,()->http.get(URI.create(base+"/redirect"),"synthetic-test-token",100,Duration.ofSeconds(5),()->false),"redirect rejected");
            check(redirects.get()==0,"credentials not forwarded to redirect destination");
            rejects(IOException.class,()->http.get(URI.create(base+"/private"),"",100,Duration.ofSeconds(5),()->false),"authentication failure surfaced");
            rejects(IOException.class,()->http.get(URI.create(base+"/missing"),"",100,Duration.ofSeconds(5),()->false),"unavailable channel surfaced");
            rejects(IOException.class,()->http.get(URI.create(base+"/slow"),"",100,Duration.ofMillis(200),()->false),"HTTP timeout bounded");
            rejects(InterruptedIOException.class,()->http.get(URI.create(base+"/slow"),"",100,Duration.ofSeconds(5),()->true),"HTTP cancellation before start");
            long start=System.nanoTime();
            rejects(InterruptedIOException.class,()->http.get(URI.create(base+"/slow"),"",100,Duration.ofSeconds(5),()->System.nanoTime()-start>200_000_000L),"HTTP cancellation during request");
        } finally { server.stop(0); executor.shutdownNow(); }
        System.out.println("Passed "+passed+" update checks.");
    }
}
