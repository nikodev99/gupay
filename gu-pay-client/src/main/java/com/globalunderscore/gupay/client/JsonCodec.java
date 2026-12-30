package com.globalunderscore.gupay.client;

/**
 * JSON of your application, so this library adds no dependency. With Jackson (2 or 3):
 * {@code JsonCodec codec = new JsonCodec() { write(o) -> mapper.writeValueAsString(o); read(s, t) -> mapper.readValue(s, t) }}.
 * The mapper must write and read {@link java.time.Instant} as ISO-8601 text.
 */
public interface JsonCodec {

    String write(Object value);

    <T> T read(String json, Class<T> type);
}
