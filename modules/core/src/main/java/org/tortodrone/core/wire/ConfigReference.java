package org.tortodrone.core.wire;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Stock ConfigReference: an interned config name plus its streamed argument map. */
public record ConfigReference(String name, Map<String, Object> arguments) {
    public ConfigReference {
        // Client argument maps can carry null values (empty optional choices). Map.copyOf
        // rejects them and would end the session during decoding; keep the frame and let
        // the request handler decide what an empty choice means.
        arguments = arguments == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    }
}
