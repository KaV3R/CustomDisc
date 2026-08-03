package hu.ricsi.customdiscs;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/**
 * Pici beepitett HTTP szerver, ami kiszolgalja a resource pack zip-et.
 * Igy nem kell kulso webhostot keresni a csomagnak.
 */
final class PackServer {

    private final Logger logger;
    private HttpServer server;
    private volatile byte[] payload = new byte[0];
    private volatile String sha1 = "";
    private int port;

    PackServer(Logger logger) {
        this.logger = logger;
    }

    void start(String bindAddress, int port) throws IOException {
        stop();
        this.port = port;
        server = HttpServer.create(new InetSocketAddress(bindAddress, port), 16);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "CustomDiscs-HTTP");
            thread.setDaemon(true);
            return thread;
        }));
        server.start();
        logger.info("Resource pack HTTP szerver elindult: " + bindAddress + ":" + port);
    }

    void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    boolean running() {
        return server != null;
    }

    int port() {
        return port;
    }

    void setPayload(byte[] data, String sha1) {
        this.payload = data == null ? new byte[0] : data;
        this.sha1 = sha1 == null ? "" : sha1;
    }

    /** A hash a query-ben van, hogy tartalomvaltozas eseten a kliens biztosan ujratoltse. */
    String url(String host) {
        return "http://" + host + ":" + port + "/CustomDiscs.zip?v=" + sha1;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            byte[] data = payload;
            String method = exchange.getRequestMethod();
            if (data.length == 0) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"CustomDiscs.zip\"");
            if ("HEAD".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            if (!"GET".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(data);
            }
        } finally {
            exchange.close();
        }
    }

    /** Sajat LAN IP - ezt hasznaljuk, ha a configban "auto" szerepel es nincs server-ip beallitva. */
    static String detectLocalAddress() {
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) {
                    continue;
                }
                for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                    if (address.isSiteLocalAddress() && address.getAddress().length == 4) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // marad a localhost
        }
        return "127.0.0.1";
    }
}
