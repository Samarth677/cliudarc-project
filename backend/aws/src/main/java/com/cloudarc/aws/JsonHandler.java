package com.cloudarc.aws;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Reads the event as JSON and writes the result as JSON, using the same mapper as the rest of the application. */
abstract class JsonHandler implements RequestStreamHandler {
    @Override
    public final void handleRequest(InputStream in, OutputStream out, Context context) throws IOException {
        out.write(Json.MAPPER.writeValueAsBytes(handle(Json.MAPPER.readTree(in))));
    }

    abstract Object handle(JsonNode event);
}
