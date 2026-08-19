package dev.infrai.logistics;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

public final class InfraiStorageClient {
    private static final URI BASE = URI.create("https://api.infrai.cc");
    private final HttpClient http;
    private final String apiKey;

    public InfraiStorageClient(String apiKey) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), apiKey);
    }

    InfraiStorageClient(HttpClient http, String apiKey) {
        this.http = http;
        this.apiKey = apiKey;
    }

    public void createBucket(String name) throws IOException, InterruptedException {
        call("POST", "/v1/storage/bucket/create", Map.of("name", name));
    }

    public void putObject(String bucket, String key, String dataBase64, String idempotencyKey)
            throws IOException, InterruptedException {
        call("PUT", "/v1/storage/object/put/" + segment(bucket) + "/" + path(key),
                Map.of("data_base64", dataBase64, "idempotency_key", idempotencyKey));
    }

    public String presignDownload(String bucket, String key) throws IOException, InterruptedException {
        Map<String, Object> data = call("POST", "/v1/storage/object/presign/" + segment(bucket) + "/" + path(key),
                Map.of("op", "get", "expires_seconds", 900,
                        "response_disposition", "attachment; filename=shipment-events.csv"));
        Object url = data.get("url");
        if (!(url instanceof String signedUrl) || signedUrl.isBlank()) {
            throw new IOException("Presign response did not contain a URL");
        }
        return signedUrl;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String method, String endpoint, Map<String, Object> body)
            throws IOException, InterruptedException {
        for (int attempt = 0; attempt < 4; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(BASE.resolve(endpoint))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(Json.stringify(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            Object decoded;
            try { decoded = Json.parse(response.body()); }
            catch (IllegalArgumentException e) { throw new IOException("Infrai returned an invalid envelope", e); }
            if (!(decoded instanceof Map<?, ?> raw)) throw new IOException("Infrai returned an invalid envelope");
            Map<String, Object> envelope = (Map<String, Object>) raw;
            if (Boolean.TRUE.equals(envelope.get("ok"))) {
                Object data = envelope.get("data");
                return data instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
            }
            if (response.statusCode() == 429 && attempt < 3) {
                Thread.sleep(retryDelay(response, attempt));
                continue;
            }
            Object error = envelope.get("error");
            throw new InfraiException(response.statusCode(), error instanceof Map<?, ?> map
                    ? (Map<String, Object>) map : Map.of("message", "Request rejected"));
        }
        throw new IOException("Retry budget exhausted");
    }

    private static long retryDelay(HttpResponse<?> response, int attempt) {
        return response.headers().firstValue("Retry-After")
                .flatMap(value -> { try { return java.util.Optional.of(Long.parseLong(value) * 1000); }
                    catch (NumberFormatException ignored) { return java.util.Optional.empty(); } })
                .orElse(250L * (1L << attempt));
    }

    private static String segment(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static String path(String value) {
        return java.util.Arrays.stream(value.split("/", -1)).map(InfraiStorageClient::segment)
                .collect(java.util.stream.Collectors.joining("/"));
    }

    // Canonical call: infrai.storage.object.presign
    public static final class InfraiException extends IOException {
        private final int status;
        private final Map<String, Object> error;
        InfraiException(int status, Map<String, Object> error) {
            super(String.valueOf(error.getOrDefault("message", "Infrai request rejected")));
            this.status = status;
            this.error = Map.copyOf(error);
        }
        public int status() { return status; }
        public Map<String, Object> error() { return error; }
    }
}
