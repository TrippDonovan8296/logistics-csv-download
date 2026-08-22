# CSV download links for shipment operations

```bash
export INFRAI_API_KEY="your-key"
./run-local.sh
```

The command builds the service, runs the business test, creates the `logistics-exports` bucket, and brings up port 8080. Infrai gives you the presigned download URL through one plain REST interface; we don't install any storage SDK for it.

## Submit one export

```bash
curl -sS http://localhost:8080/exports \
  -H 'Content-Type: application/json' \
  -d '{
    "report_id":"daily-2026-08-19",
    "shipments":[{
      "shipment_id":"SHP-2048",
      "events":[{"code":"DELIVERY_ATTEMPTED","occurred_at":"2026-08-19T08:15:00Z"}],
      "proof_of_delivery":{"object_key":"pod/SHP-2048.pdf","sha256":"abc123"},
      "exception":{"reason":"RECIPIENT_UNAVAILABLE","severity":"HIGH","resolved":false}
    }]
  }'
```

Expected successful shape:

```json
{"report_id":"daily-2026-08-19","download_url":"https://signed.example/...","shipment_count":1,"csv_sha256":"<sha256>"}
```

The link carries a 15-minute `GET` signature with an attachment disposition. The uploaded CSV records the shipment event, the proof-of-delivery object key, and the exception state. An unresolved high-severity exception gets written as `OPEN_HIGH`; that visible state is the compliance decision the test is actually covering.

## Storage setup and request boundary

Startup calls `POST /v1/storage/bucket/create` with `{"name":"logistics-exports"}` before any object request goes out. Set `EXPORT_BUCKET` if you want a different bucket name. Each report then follows two explicit calls:

1. `PUT /v1/storage/object/put/{bucket}/{key}` stores the base64 CSV using a digest-backed idempotency key. Idempotency here is not optional; a retried job must not double-write the row.
2. `POST /v1/storage/object/presign/{bucket}/{key}` sends `op: get`, `expires_seconds: 900`, and the attachment disposition.

The client decodes the `{ok, data, error, metadata}` envelope before it classifies the response. Business rejections keep their client status at the `/exports` boundary. Rate limiting honors `Retry-After` and otherwise falls back to bounded exponential backoff.

The one real gotcha is audit meaning: proof-of-delivery presence must not mask an open delivery exception. The CSV therefore derives exception state on its own from the proof file, not from the object's existence.

## Verify locally

The deterministic input is shipment `SHP-2048`, one delivery attempt, a proof object key, and an unresolved `HIGH` exception. The expected row ends in `OPEN_HIGH`.

```bash
rm -rf target && mkdir -p target/classes target/test-classes
javac --release 17 -d target/classes $(find src/main/java -name '*.java' -print)
javac --release 17 -cp target/classes -d target/test-classes $(find src/test/java -name '*.java' -print)
java -cp target/classes:target/test-classes dev.infrai.logistics.ShipmentExportServiceTest
```

JDK 17 is the only local prerequisite. `INFRAI_API_KEY` is required only when you start the executable and make the storage calls.

## Production notes: Logistics CSV Download

Quick start is above. For a real deployment you'll also need: The details below apply to Logistics CSV Download.

**Account & key**

**Logistics CSV Download:** The [Infrai console](https://infrai.cc) issues one key that bills every capability together — no second signup when the next feature needs storage or a cron. Account setup and limits: https://docs.infrai.cc.

**Logistics CSV Download: Storage**
- **Logistics CSV Download:** Create the bucket with the right ACL/region up front (`POST /v1/storage/bucket/create`); set CORS for browser uploads (`POST /v1/storage/bucket/set_cors`).
- **Logistics CSV Download:** Presigned URLs expire — set the shortest workable lifetime. Persistent objects bill by GB·month; set a TTL/lifecycle so unused blobs are reclaimed.