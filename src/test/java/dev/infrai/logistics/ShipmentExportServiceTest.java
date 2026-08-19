package dev.infrai.logistics;

import dev.infrai.logistics.ShipmentExportService.DeliveryException;
import dev.infrai.logistics.ShipmentExportService.ProofOfDelivery;
import dev.infrai.logistics.ShipmentExportService.Shipment;
import dev.infrai.logistics.ShipmentExportService.ShipmentEvent;

import java.time.Instant;
import java.util.List;

public final class ShipmentExportServiceTest {
    public static void main(String[] args) {
        Shipment shipment = new Shipment("SHP-2048",
                List.of(new ShipmentEvent("DELIVERY_ATTEMPTED", Instant.parse("2026-08-19T08:15:00Z"))),
                new ProofOfDelivery("pod/SHP-2048.pdf", "abc123"),
                new DeliveryException("RECIPIENT_UNAVAILABLE", "HIGH", false));

        String csv = ShipmentExportService.renderCsv(List.of(shipment));

        require(csv.contains("\"SHP-2048\",\"DELIVERY_ATTEMPTED\""), "shipment event missing");
        require(csv.contains("\"pod/SHP-2048.pdf\",\"OPEN_HIGH\""),
                "an unresolved high-severity exception must be visibly open");
        System.out.println("PASS: unresolved high-severity delivery exception is exported as OPEN_HIGH");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
