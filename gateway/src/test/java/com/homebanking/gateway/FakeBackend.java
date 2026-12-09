package com.homebanking.gateway;

import io.netty.handler.codec.http.HttpHeaders;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Fake backend on Reactor Netty (D-002-02). Records every request it receives. */
final class FakeBackend implements AutoCloseable {

    record Received(String method, String uri, String path, String query, HttpHeaders headers, String body) {
        List<String> header(String name) {
            return headers.getAll(name);
        }
    }

    private final List<Received> requests = new CopyOnWriteArrayList<>();
    private final DisposableServer server;

    FakeBackend() {
        this.server = HttpServer.create().host("127.0.0.1").port(0)
                .handle((req, res) -> req.receive().aggregate().asString().defaultIfEmpty("").flatMap(body -> {
                    String uri = req.uri();
                    int q = uri.indexOf('?');
                    requests.add(new Received(req.method().name(), uri, q < 0 ? uri : uri.substring(0, q),
                            q < 0 ? null : uri.substring(q + 1), req.requestHeaders().copy(), body));
                    return res.status(201)
                            .header("Location", "/created/1")
                            .header("X-Correlation-Id", "backend-own-value")
                            .header("Content-Type", "application/json")
                            .sendString(Mono.just("{\"ok\":true}")).then();
                })).bindNow();
    }

    String url() {
        return "http://127.0.0.1:" + server.port();
    }

    List<Received> requests() {
        return requests;
    }

    void reset() {
        requests.clear();
    }

    @Override
    public void close() {
        server.disposeNow();
    }

    /** A URL on which nothing listens. */
    static String closedPortUrl() {
        try (var s = new java.net.ServerSocket(0)) {
            return "http://127.0.0.1:" + s.getLocalPort();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
