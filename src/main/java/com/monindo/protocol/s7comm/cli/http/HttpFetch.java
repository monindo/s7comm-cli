package com.monindo.protocol.s7comm.cli.http;

import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The HTTP client of the {@code http} sources of {@code serve}: GET only, no redirect followed, TLS with the trust
 * store of the JDK, an answer read up to a limit, a time limit on the whole request. Thread-safe.
 */
public final class HttpFetch {

    private final HttpClient client;

    /**
     * Makes a client.
     *
     * @param connectTimeout the longest time to connect
     */
    public HttpFetch(Duration connectTimeout) {
        this.client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Objects.requireNonNull(connectTimeout, "connectTimeout")).build();
    }

    /**
     * What a request gave.
     *
     * @param status the HTTP status, or -1 when no answer came
     * @param body the body, at most the limit
     * @param overLimit the body was longer than the limit
     * @param timedOut the request took longer than its timeout
     * @param failure why no answer came, or an empty text
     */
    public record Answer(int status, byte[] body, boolean overLimit, boolean timedOut, String failure) {

        /** Copies the body. */
        public Answer {
            body = body.clone();
        }

        /**
         * The body, at most the limit.
         *
         * @return a copy of the body
         */
        @Override
        public byte[] body() {
            return body.clone();
        }

        /** The body as text. */
        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }

        /** Whether the status is 2xx and the body is complete. */
        public boolean ok() {
            return status >= 200 && status < 300 && !overLimit;
        }
    }

    /**
     * Sends one GET request. The timeout covers the whole request: the connection, the headers and the body.
     *
     * @param uri the address, http or https
     * @param timeout the longest time of the whole request
     * @param limit the most bytes of the body
     * @return the answer
     * @throws InterruptedException if the thread is interrupted; the request is then cancelled
     */
    public Answer get(URI uri, Duration timeout, int limit) throws InterruptedException {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(uri).GET().timeout(timeout)
                    .header("Accept", "application/json, text/plain;q=0.9, */*;q=0.1").build();
        } catch (IllegalArgumentException e) {
            return new Answer(-1, new byte[0], false, false, "not a valid address");
        }
        CompletableFuture<HttpResponse<Limited.Body>> future = client.sendAsync(request, info -> new Limited(limit));
        try {
            HttpResponse<Limited.Body> response = future.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            Limited.Body body = response.body();
            return new Answer(response.statusCode(), body.bytes(), body.overLimit(), false, "");
        } catch (TimeoutException e) {
            future.cancel(true);
            return new Answer(-1, new byte[0], false, true, "no complete answer in time");
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof HttpTimeoutException) {
                return new Answer(-1, new byte[0], false, true, "no answer in time");
            }
            return new Answer(-1, new byte[0], false, false, Text.oneLine(cause.getClass().getSimpleName()
                    + (cause.getMessage() == null ? "" : ": " + cause.getMessage())));
        }
    }

    /** Collects a body up to a limit; one byte more cancels the exchange. */
    private static final class Limited implements HttpResponse.BodySubscriber<Limited.Body> {

        /** A body, cut at the limit. */
        record Body(byte[] bytes, boolean overLimit) {
            Body {
                bytes = bytes.clone();
            }

            @Override
            public byte[] bytes() {
                return bytes.clone();
            }
        }

        private final int limit;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private final CompletableFuture<Body> result = new CompletableFuture<>();
        private final AtomicReference<Flow.Subscription> subscription = new AtomicReference<>();

        Limited(int limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<Body> getBody() {
            return result.minimalCompletionStage();
        }

        @Override
        public void onSubscribe(Flow.Subscription s) {
            subscription.set(s);
            s.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (result.isDone()) {
                return;
            }
            for (ByteBuffer b : items) {
                int room = limit - buffer.size();
                if (b.remaining() > room) {
                    byte[] part = new byte[room];
                    b.get(part);
                    buffer.write(part, 0, part.length);
                    result.complete(new Body(buffer.toByteArray(), true));
                    subscription.get().cancel();
                    return;
                }
                byte[] all = new byte[b.remaining()];
                b.get(all);
                buffer.write(all, 0, all.length);
            }
        }

        @Override
        public void onError(Throwable t) {
            result.completeExceptionally(t);
        }

        @Override
        public void onComplete() {
            result.complete(new Body(buffer.toByteArray(), false));
        }
    }
}
