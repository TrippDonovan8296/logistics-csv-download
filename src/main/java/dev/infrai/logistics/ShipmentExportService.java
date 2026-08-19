package dev.infrai.logistics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

public final class ShipmentExportService {
    private final InfraiStorageClient storage;
    private final String bucket;

    public ShipmentExportService(InfraiStorageClient storage, String bucket) {
        this.storage = storage;
        this.bucket = bucket;
    }

    public void initializeStorage() throws IOException, InterruptedException {
        storage.createBucket(bucket);
    }

    public ExportReceipt export(ExportRequest request) throws IOException, InterruptedException {
        String csv = renderCsv(request.shipments());
        String digest = sha256(csv);
        String key = "reports/" + request.reportId() + "/shipment-events.csv";
        storage.putObject(bucket, key, Base64.getEncoder().encodeToString(csv.getBytes(StandardCharsets.UTF_8)),
                "shipment-export-" + request.reportId() + "-" + digest);
        return new ExportReceipt(request.reportId(), storage.presignDownload(bucket, key),
                request.shipments().size(), digest);
    }

    static String renderCsv(List<Shipment> shipments) {
        StringBuilder csv = new StringBuilder("shipment_id,event_code,event_time,pod_key,exception_state\n");
        for (Shipment shipment : shipments) {
            String state = shipment.exception() == null ? "CLEAR"
                    : shipment.exception().resolved() ? "RESOLVED"
                    : "OPEN_" + shipment.exception().severity();
            for (ShipmentEvent event : shipment.events()) {
                csv.append(cell(shipment.shipmentId())).append(',')
                        .append(cell(event.code())).append(',').append(cell(event.occurredAt().toString())).append(',')
                        .append(cell(shipment.proofOfDelivery() == null ? "" : shipment.proofOfDelivery().objectKey())).append(',')
                        .append(cell(state)).append('\n');
            }
        }
        return csv.toString();
    }

    private static String cell(String value) { return "\"" + value.replace("\"", "\"\"") + "\""; }
    private static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public record ExportRequest(String reportId, List<Shipment> shipments) {}
    public record Shipment(String shipmentId, List<ShipmentEvent> events, ProofOfDelivery proofOfDelivery,
                           DeliveryException exception) {}
    public record ShipmentEvent(String code, Instant occurredAt) {}
    public record ProofOfDelivery(String objectKey, String sha256) {}
    public record DeliveryException(String reason, String severity, boolean resolved) {}
    public record ExportReceipt(String reportId, String downloadUrl, int shipmentCount, String csvSha256) {}
}
