import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Simulates people using one of the two apps: every user has a connection of their own, their own
 * address, signs in, looks around, sometimes pays, and waits between actions. For the demo bank
 * each also holds a live-updates socket, as the web app does.
 *
 * Only for a throwaway copy on your own computer. It refuses any other target.
 *
 *   java LoadTest.java app=atm|cashflow target=backend:8081 users=10000 ramp=100 hold=180
 *
 * Seed the accounts first (seed.sql beside this file, and in cashflow-platform/loadtest).
 */
public class LoadTest {

    static final String PASSWORD = "load-test-passphrase-1";

    static String app, host;
    static int port, users, offset, ramp, hold, thinkMin, thinkMax;
    static long endAt;
    static volatile boolean stopping;

    static final AtomicInteger active = new AtomicInteger();
    static final AtomicInteger signedIn = new AtomicInteger();
    static final AtomicInteger failedToSignIn = new AtomicInteger();
    static final AtomicInteger sockets = new AtomicInteger();
    static final AtomicInteger socketsDropped = new AtomicInteger();
    static final LongAdder events = new LongAdder();
    static final Map<String, Stats> stats = new ConcurrentHashMap<>();
    static final Map<String, LongAdder> errors = new ConcurrentHashMap<>();
    static final Stats window = new Stats();
    static final AtomicLong windowErrors = new AtomicLong();

    /** Latencies in milliseconds, one counter per millisecond up to a minute. */
    static final class Stats {
        final AtomicLongArray buckets = new AtomicLongArray(60_001);
        final LongAdder count = new LongAdder();
        final LongAdder failed = new LongAdder();

        void add(long millis, boolean ok) {
            buckets.incrementAndGet((int) Math.min(millis, 60_000));
            count.increment();
            if (!ok) {
                failed.increment();
            }
        }

        long percentile(double p) {
            long total = 0;
            for (int i = 0; i < buckets.length(); i++) {
                total += buckets.get(i);
            }
            long wanted = (long) Math.ceil(total * p);
            long seen = 0;
            for (int i = 0; i < buckets.length(); i++) {
                seen += buckets.get(i);
                if (seen >= wanted && seen > 0) {
                    return i;
                }
            }
            return 0;
        }

        void clear() {
            for (int i = 0; i < buckets.length(); i++) {
                buckets.set(i, 0);
            }
            count.reset();
            failed.reset();
        }
    }

    record Response(int status, String body) {}

    /** One browser: a kept-alive connection, an address and, once signed in, a token. */
    static final class Client {
        final String address;
        String token;
        private Socket socket;
        private InputStream in;
        private OutputStream out;

        Client(int number) {
            // 198.18.0.0/15 is set aside for benchmarks, so it is never mistaken for a trusted proxy
            address = "198." + (18 + number / 65_536) + "." + (number / 256 % 256) + "." + (number % 256);
        }

        void connect() throws IOException {
            close();
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), 10_000);
            socket.setSoTimeout(30_000);
            socket.setTcpNoDelay(true);
            in = new BufferedInputStream(socket.getInputStream(), 1024);
            out = socket.getOutputStream();
        }

        void close() {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // closing anyway
                }
                socket = null;
            }
        }

        Response call(String name, String method, String path, String body, String... headers) {
            long start = System.nanoTime();
            Response response;
            String failure = null;
            try {
                response = send(method, path, body, headers);
                if (response.status() >= 300) {
                    failure = "HTTP " + response.status();
                }
            } catch (IOException e) {
                close();
                response = new Response(0, "");
                failure = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            }
            record(name, (System.nanoTime() - start) / 1_000_000, failure);
            return response;
        }

        private Response send(String method, String path, String body, String... headers) throws IOException {
            boolean reused = socket != null;
            if (!reused) {
                connect();
            }
            try {
                return exchange(method, path, body, headers);
            } catch (EOFException | java.net.SocketException e) {
                if (!reused) {
                    throw e;
                }
                // The server closed an idle connection; a browser opens another and carries on
                connect();
                return exchange(method, path, body, headers);
            }
        }

        private Response exchange(String method, String path, String body, String... headers) throws IOException {
            byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            StringBuilder head = new StringBuilder(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                    .append("Host: ").append(host).append("\r\nX-Forwarded-For: ").append(address)
                    .append("\r\nX-Requested-With: XMLHttpRequest\r\n");
            if (token != null) {
                head.append("Authorization: Bearer ").append(token).append("\r\n");
            }
            for (String header : headers) {
                head.append(header).append("\r\n");
            }
            if (body != null) {
                head.append("Content-Type: application/json\r\n");
            }
            if (body != null || !"GET".equals(method)) {
                head.append("Content-Length: ").append(payload.length).append("\r\n");
            }
            head.append("\r\n");
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            message.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            message.write(payload);
            out.write(message.toByteArray());

            String status = line(in);
            int code = Integer.parseInt(status.substring(9, 12));
            int length = -1;
            boolean chunked = false;
            boolean closing = false;
            for (String header = line(in); !header.isEmpty(); header = line(in)) {
                String lower = header.toLowerCase();
                if (lower.startsWith("content-length:")) {
                    length = Integer.parseInt(lower.substring(15).trim());
                } else if (lower.startsWith("transfer-encoding:") && lower.contains("chunked")) {
                    chunked = true;
                } else if (lower.startsWith("connection:") && lower.contains("close")) {
                    closing = true;
                }
            }
            byte[] answer;
            if (chunked) {
                ByteArrayOutputStream chunks = new ByteArrayOutputStream();
                for (int size = Integer.parseInt(line(in).trim(), 16); size > 0;
                        size = Integer.parseInt(line(in).trim(), 16)) {
                    chunks.write(exactly(in, size));
                    line(in);
                }
                line(in);
                answer = chunks.toByteArray();
            } else if (length >= 0) {
                answer = exactly(in, length);
            } else if (code == 204 || code == 304 || code == 101) {
                answer = new byte[0];
            } else {
                answer = in.readAllBytes();
                closing = true;
            }
            if (closing) {
                close();
            }
            return new Response(code, new String(answer, StandardCharsets.UTF_8));
        }
    }

    static String line(InputStream in) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0) {
                throw new EOFException("connection closed");
            }
            if (c != '\r') {
                text.append((char) c);
            }
        }
        return text.toString();
    }

    static byte[] exactly(InputStream in, int length) throws IOException {
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) {
            throw new EOFException("connection closed");
        }
        return bytes;
    }

    /** The demo bank's live updates: STOMP over a WebSocket. */
    static final class Live {
        private final Socket socket = new Socket();
        private InputStream in;
        private OutputStream out;
        private volatile boolean open;
        private long lastBeat = System.nanoTime();

        boolean open(Client client) {
            long start = System.nanoTime();
            try {
                socket.connect(new InetSocketAddress(host, port), 10_000);
                socket.setSoTimeout(30_000);
                in = new BufferedInputStream(socket.getInputStream(), 512);
                out = socket.getOutputStream();
                byte[] key = new byte[16];
                ThreadLocalRandom.current().nextBytes(key);
                out.write(("GET /ws HTTP/1.1\r\nHost: " + host + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                        + "Sec-WebSocket-Key: " + Base64.getEncoder().encodeToString(key)
                        + "\r\nSec-WebSocket-Version: 13\r\nOrigin: http://localhost:5173\r\nX-Forwarded-For: "
                        + client.address + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
                String status = line(in);
                while (!line(in).isEmpty()) {
                    // headers of the upgrade
                }
                if (!status.contains("101")) {
                    throw new IOException("upgrade refused: " + status);
                }
                frame(1, "CONNECT\naccept-version:1.2\nheart-beat:25000,25000\nAuthorization:Bearer "
                        + client.token + "\n\n\0");
                String connected = read();
                if (connected == null || !connected.startsWith("CONNECTED")) {
                    throw new IOException("not connected");
                }
                frame(1, "SUBSCRIBE\nid:s0\ndestination:/user/queue/events\n\n\0");
                frame(1, "SUBSCRIBE\nid:s1\ndestination:/topic/prices\n\n\0");
                socket.setSoTimeout(0);
                open = true;
                sockets.incrementAndGet();
                record("live updates connect", (System.nanoTime() - start) / 1_000_000, null);
                Thread.ofVirtual().start(this::listen);
                return true;
            } catch (IOException e) {
                record("live updates connect", (System.nanoTime() - start) / 1_000_000,
                        e.getClass().getSimpleName() + ": " + e.getMessage());
                close();
                return false;
            }
        }

        private void listen() {
            try {
                for (String message = read(); message != null; message = read()) {
                    if (message.startsWith("MESSAGE")) {
                        events.increment();
                    }
                }
            } catch (IOException ignored) {
                // reported below
            }
            if (open && !stopping) {
                socketsDropped.incrementAndGet();
            }
            if (open) {
                open = false;
                sockets.decrementAndGet();
            }
        }

        private String read() throws IOException {
            while (true) {
                int first = in.read();
                if (first < 0) {
                    return null;
                }
                int length = in.read() & 0x7f;
                if (length == 126) {
                    length = (in.read() << 8) | in.read();
                } else if (length == 127) {
                    byte[] bytes = exactly(in, 8);
                    length = ((bytes[5] & 0xff) << 16) | ((bytes[6] & 0xff) << 8) | (bytes[7] & 0xff);
                }
                byte[] data = exactly(in, length);
                switch (first & 0x0f) {
                    case 8 -> {
                        return null;
                    }
                    case 9 -> frame(10, new String(data, StandardCharsets.UTF_8));
                    case 1 -> {
                        return new String(data, StandardCharsets.UTF_8);
                    }
                    default -> {
                        // pongs and the rest
                    }
                }
            }
        }

        private synchronized void frame(int opcode, String text) throws IOException {
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            byte[] mask = new byte[4];
            ThreadLocalRandom.current().nextBytes(mask);
            ByteArrayOutputStream frame = new ByteArrayOutputStream(data.length + 8);
            frame.write(0x80 | opcode);
            if (data.length < 126) {
                frame.write(0x80 | data.length);
            } else {
                frame.write(0x80 | 126);
                frame.write(data.length >> 8);
                frame.write(data.length & 0xff);
            }
            frame.write(mask);
            for (int i = 0; i < data.length; i++) {
                frame.write(data[i] ^ mask[i % 4]);
            }
            out.write(frame.toByteArray());
        }

        void beat() {
            if (open && System.nanoTime() - lastBeat > 15_000_000_000L) {
                lastBeat = System.nanoTime();
                try {
                    frame(1, "\n");
                } catch (IOException ignored) {
                    // the listener notices
                }
            }
        }

        void close() {
            open = false;
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }

    static void record(String name, long millis, String failure) {
        stats.computeIfAbsent(name, n -> new Stats()).add(millis, failure == null);
        window.add(millis, failure == null);
        if (failure != null) {
            windowErrors.incrementAndGet();
            errors.computeIfAbsent(name + " -> " + failure, n -> new LongAdder()).increment();
        }
    }

    static final Pattern TOKEN = Pattern.compile("\"(?:token|accessToken)\":\"([^\"]+)\"");

    static String first(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    static List<String> all(Pattern pattern, String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }

    static boolean think(Live live) throws InterruptedException {
        long pause = ThreadLocalRandom.current().nextLong(thinkMin * 1000L, thinkMax * 1000L + 1);
        Thread.sleep(Math.max(0, Math.min(pause, endAt - System.currentTimeMillis())));
        if (live != null) {
            live.beat();
        }
        return System.currentTimeMillis() < endAt;
    }

    static void bankUser(int number) throws InterruptedException {
        Client client = new Client(number);
        String username = "load" + String.format("%07d", number + 1);
        Live live = null;
        try {
            client.call("precheck", "POST", "/api/auth/precheck", "{\"username\":\"" + username + "\"}");
            Response login = client.call("sign in", "POST", "/api/auth/login",
                    "{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}");
            client.token = first(TOKEN, login.body());
            if (login.status() != 200 || client.token == null) {
                failedToSignIn.incrementAndGet();
                return;
            }
            signedIn.incrementAndGet();
            client.call("config", "GET", "/api/config", null);
            client.call("price", "GET", "/api/prices/eth", null);
            client.call("balances", "GET", "/api/dashboard/metrics", null);
            client.call("limits", "GET", "/api/prices/velocity", null);
            client.call("history", "GET", "/api/transactions?page=0&size=10", null);
            live = new Live();
            live.open(client);
            while (think(live)) {
                int choice = ThreadLocalRandom.current().nextInt(100);
                if (choice < 38) {
                    client.call("balances", "GET", "/api/dashboard/metrics", null);
                } else if (choice < 60) {
                    client.call("history", "GET", "/api/transactions?page=0&size=10", null);
                } else if (choice < 72) {
                    client.call("limits", "GET", "/api/prices/velocity", null);
                } else if (choice < 80) {
                    client.call("activity", "GET", "/api/audit/events?page=0&size=20", null);
                } else if (choice < 87) {
                    client.call("price", "GET", "/api/prices/eth", null);
                } else if (choice < 92) {
                    client.call("schedules", "GET", "/api/schedules", null);
                } else {
                    String body = "{\"amount\":0.01,\"currency\":\"USD\"}";
                    String kind = "withdraw";
                    if (choice >= 97) {
                        int other = ThreadLocalRandom.current().nextInt(users) + offset;
                        if (other == number) {
                            other = number == 0 ? 1 : number - 1;
                        }
                        kind = "transfer";
                        body = "{\"amount\":0.01,\"currency\":\"USD\",\"recipient\":\"load"
                                + String.format("%07d", other + 1) + "\"}";
                    }
                    client.call(kind, "POST", "/api/payments/" + kind, body, "Idempotency-Key: " + UUID.randomUUID());
                }
            }
        } finally {
            if (live != null) {
                live.close();
            }
            client.close();
        }
    }

    static final Pattern ID = Pattern.compile("\"id\":(\\d+)");
    static final Pattern CODE = Pattern.compile("\"devCode\":\"(\\d{6})\"");
    static final Pattern PAY_TOKEN = Pattern.compile("/pay/([A-Za-z0-9_-]+)\"");

    static void businessUser(int number) throws InterruptedException {
        Client client = new Client(number);
        String phone = Long.toString(7_000_000_001L + number);
        try {
            Response asked = client.call("ask for code", "POST", "/api/auth/code", "{\"phone\":\"" + phone + "\"}");
            String code = first(CODE, asked.body());
            Response verified = code == null ? null : client.call("sign in", "POST", "/api/auth/verify",
                    "{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}");
            client.token = verified == null ? null : first(TOKEN, verified.body());
            if (client.token == null) {
                failedToSignIn.incrementAndGet();
                return;
            }
            signedIn.incrementAndGet();
            String business = first(ID, client.call("my businesses", "GET", "/api/businesses", null).body());
            if (business == null) {
                return;
            }
            String base = "/api/businesses/" + business;
            client.call("dashboard", "GET", base + "/dashboard", null);
            List<String> invoices = all(ID, client.call("invoices", "GET", base + "/invoices", null).body());
            String payToken = null;
            while (think(null)) {
                int choice = ThreadLocalRandom.current().nextInt(100);
                String invoice = invoices.isEmpty() ? null
                        : invoices.get(ThreadLocalRandom.current().nextInt(invoices.size()));
                if (choice < 35) {
                    client.call("dashboard", "GET", base + "/dashboard", null);
                } else if (choice < 60) {
                    client.call("invoices", "GET", base + "/invoices", null);
                } else if (choice < 75 && invoice != null) {
                    String detail = client.call("one invoice", "GET", base + "/invoices/" + invoice, null).body();
                    String found = first(PAY_TOKEN, detail);
                    payToken = found == null ? payToken : found;
                } else if (choice < 85) {
                    client.call("buyers", "GET", base + "/buyers", null);
                } else if (choice < 93) {
                    client.call("reminders due", "GET", base + "/reminders/due", null);
                } else if (choice < 97 && invoice != null) {
                    client.call("record payment", "POST", base + "/invoices/" + invoice + "/payments",
                            "{\"amount\":1.00,\"receivedOn\":\"" + LocalDate.now().minusDays(1)
                                    + "\",\"method\":\"UPI\"}",
                            "Idempotency-Key: " + UUID.randomUUID());
                } else if (payToken != null) {
                    // A buyer opening the link; not signed in
                    String token = client.token;
                    client.token = null;
                    client.call("payment page", "GET", "/api/public/pay/" + payToken, null);
                    client.token = token;
                }
            }
        } finally {
            client.close();
        }
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> options = new TreeMap<>(Map.of("app", "atm", "target", "backend:8081", "users", "100",
                "offset", "0", "ramp", "20", "hold", "30", "think", "5-15"));
        for (String arg : args) {
            String[] pair = arg.split("=", 2);
            options.put(pair[0], pair[1]);
        }
        app = options.get("app");
        host = options.get("target").split(":")[0];
        port = Integer.parseInt(options.get("target").split(":")[1]);
        if (!List.of("backend", "web", "localhost", "127.0.0.1").contains(host)) {
            System.err.println("Only a copy on this computer may be load tested, not " + host);
            System.exit(2);
        }
        users = Integer.parseInt(options.get("users"));
        offset = Integer.parseInt(options.get("offset"));
        ramp = Integer.parseInt(options.get("ramp"));
        hold = Integer.parseInt(options.get("hold"));
        thinkMin = Integer.parseInt(options.get("think").split("-")[0]);
        thinkMax = Integer.parseInt(options.get("think").split("-")[1]);

        long started = System.currentTimeMillis();
        endAt = started + (ramp + hold) * 1000L;
        System.out.printf("%s: %d users arriving over %d s, then %d s, pauses %d-%d s%n",
                app, users, ramp, hold, thinkMin, thinkMax);

        List<Thread> threads = new ArrayList<>(users);
        Thread reporter = Thread.ofPlatform().daemon().start(() -> {
            try {
                while (true) {
                    Thread.sleep(15_000);
                    System.out.printf("t=%4ds users=%6d in=%6d refused=%5d live=%6d req/s=%6.0f failed=%6d p95=%5dms%n",
                            (System.currentTimeMillis() - started) / 1000, active.get(), signedIn.get(),
                            failedToSignIn.get(), sockets.get(), window.count.sum() / 15.0,
                            windowErrors.getAndSet(0), window.percentile(0.95));
                    window.clear();
                }
            } catch (InterruptedException ignored) {
                // done
            }
        });
        for (int i = 0; i < users; i++) {
            int number = offset + i;
            long arriveAt = started + (long) i * ramp * 1000L / users;
            long wait = arriveAt - System.currentTimeMillis();
            if (wait > 0) {
                Thread.sleep(wait);
            }
            threads.add(Thread.ofVirtual().start(() -> {
                active.incrementAndGet();
                try {
                    if (app.equals("atm")) {
                        bankUser(number);
                    } else {
                        businessUser(number);
                    }
                } catch (InterruptedException ignored) {
                    // stopping
                } catch (RuntimeException e) {
                    errors.computeIfAbsent("generator -> " + e, n -> new LongAdder()).increment();
                } finally {
                    active.decrementAndGet();
                }
            }));
        }
        Thread.sleep(Math.max(0, endAt - System.currentTimeMillis()));
        stopping = true;
        for (Thread thread : threads) {
            thread.join(40_000);
        }
        reporter.interrupt();

        long seconds = (System.currentTimeMillis() - started) / 1000;
        Stats total = new Stats();
        System.out.printf("%n%-22s %9s %7s %7s %7s %7s%n", "request", "count", "failed", "p50", "p95", "p99");
        new TreeMap<>(stats).forEach((name, s) -> {
            System.out.printf("%-22s %9d %7d %6dms %6dms %6dms%n", name, s.count.sum(), s.failed.sum(),
                    s.percentile(0.5), s.percentile(0.95), s.percentile(0.99));
            for (int i = 0; i < s.buckets.length(); i++) {
                total.buckets.addAndGet(i, s.buckets.get(i));
            }
            total.count.add(s.count.sum());
            total.failed.add(s.failed.sum());
        });
        errors.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().sum(), a.getValue().sum())).limit(12)
                .forEach(e -> System.out.println("  " + e.getValue().sum() + " x " + e.getKey()));

        double failedShare = total.count.sum() == 0 ? 1 : (double) total.failed.sum() / total.count.sum();
        double signedShare = (double) signedIn.get() / users;
        boolean passed = failedShare < 0.01 && signedShare >= 0.99 && total.percentile(0.95) <= 2000
                && total.percentile(0.99) <= 5000 && socketsDropped.get() < users / 100 + 1;
        System.out.printf("RESULT %s users=%d signedIn=%d requests=%d req/s=%.0f failed=%d (%.2f%%) "
                        + "p50=%dms p95=%dms p99=%dms socketsDropped=%d events=%d%n",
                passed ? "PASS" : "FAIL", users, signedIn.get(), total.count.sum(),
                (double) total.count.sum() / seconds, total.failed.sum(), failedShare * 100,
                total.percentile(0.5), total.percentile(0.95), total.percentile(0.99),
                socketsDropped.get(), events.sum());
        System.exit(passed ? 0 : 1);
    }
}
