package dev.infrai.logistics;

public record ExportConfig(String apiKey, String bucket, int port) {
    public static ExportConfig fromEnvironment() {
        String key = required("INFRAI_API_KEY");
        String bucket = System.getenv().getOrDefault("EXPORT_BUCKET", "logistics-exports");
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        return new ExportConfig(key, bucket, port);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be set");
        }
        return value;
    }
}
