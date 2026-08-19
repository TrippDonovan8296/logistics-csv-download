package dev.infrai.logistics;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.infrai.logistics.InfraiStorageClient.InfraiException;
import dev.infrai.logistics.ShipmentExportService.DeliveryException;
import dev.infrai.logistics.ShipmentExportService.ExportReceipt;
import dev.infrai.logistics.ShipmentExportService.ExportRequest;
import dev.infrai.logistics.ShipmentExportService.ProofOfDelivery;
import dev.infrai.logistics.ShipmentExportService.Shipment;
import dev.infrai.logistics.ShipmentExportService.ShipmentEvent;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

public final class LogisticsExportServer {
    public static void main(String[] args) throws Exception {
        ExportConfig config = ExportConfig.fromEnvironment();
        ShipmentExportService service = new ShipmentExportService(new InfraiStorageClient(config.apiKey()), config.bucket());
        service.initializeStorage();
        HttpServer server = HttpServer.create(new InetSocketAddress(config.port()), 0);
        server.createContext("/exports", exchange -> handle(exchange, service));
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("Logistics export service listening on http://localhost:" + config.port());
    }

    private static void handle(HttpExchange exchange, ShipmentExportService service) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) { send(exchange, 405, Map.of("error", "POST required")); return; }
        try {
            ExportRequest request = request(Json.parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            ExportReceipt receipt = service.export(request);
            send(exchange, 201, Map.of("report_id", receipt.reportId(), "download_url", receipt.downloadUrl(),
                    "shipment_count", receipt.shipmentCount(), "csv_sha256", receipt.csvSha256()));
        } catch (InfraiException e) {
            int status = e.status() >= 400 && e.status() < 500 ? e.status() : 502;
            send(exchange, status, Map.of("error", e.error()));
        } catch (IllegalArgumentException e) {
            send(exchange, 400, Map.of("error", e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            send(exchange, 503, Map.of("error", "Export interrupted"));
        }
    }

    @SuppressWarnings("unchecked")
    private static ExportRequest request(Object decoded) {
        Map<String, Object> root = map(decoded, "request");
        List<Shipment> shipments = new ArrayList<>();
        for (Object item : list(root.get("shipments"), "shipments")) {
            Map<String, Object> source = map(item, "shipment");
            List<ShipmentEvent> events = new ArrayList<>();
            for (Object rawEvent : list(source.get("events"), "events")) {
                Map<String, Object> event = map(rawEvent, "event");
                events.add(new ShipmentEvent(string(event, "code"), Instant.parse(string(event, "occurred_at"))));
            }
            ProofOfDelivery pod = source.get("proof_of_delivery") == null ? null : pod(map(source.get("proof_of_delivery"), "proof_of_delivery"));
            DeliveryException exception = source.get("exception") == null ? null : exception(map(source.get("exception"), "exception"));
            shipments.add(new Shipment(string(source, "shipment_id"), List.copyOf(events), pod, exception));
        }
        return new ExportRequest(string(root, "report_id"), List.copyOf(shipments));
    }

    private static ProofOfDelivery pod(Map<String, Object> value) {
        return new ProofOfDelivery(string(value, "object_key"), string(value, "sha256"));
    }
    private static DeliveryException exception(Map<String, Object> value) {
        Object resolved = value.get("resolved");
        if (!(resolved instanceof Boolean flag)) throw new IllegalArgumentException("resolved must be boolean");
        return new DeliveryException(string(value, "reason"), string(value, "severity"), flag);
    }
    private static Map<String, Object> map(Object value, String name) {
        if (!(value instanceof Map<?, ?> raw)) throw new IllegalArgumentException(name + " must be an object");
        return (Map<String, Object>) raw;
    }
    private static List<Object> list(Object value, String name) {
        if (!(value instanceof List<?> raw)) throw new IllegalArgumentException(name + " must be an array");
        return (List<Object>) raw;
    }
    private static String string(Map<String, Object> value, String name) {
        Object field = value.get(name);
        if (!(field instanceof String text) || text.isBlank()) throw new IllegalArgumentException(name + " must be a non-empty string");
        return text;
    }
    private static void send(HttpExchange exchange, int status, Map<String, Object> body) throws IOException {
        byte[] bytes = Json.stringify(new LinkedHashMap<>(body)).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
