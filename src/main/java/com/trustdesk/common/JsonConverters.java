package com.trustdesk.common;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** JPA converters for jsonb columns. The JDBC driver runs with stringtype=unspecified so text binds to jsonb. */
public final class JsonConverters {

    private JsonConverters() {}

    @Converter
    public static class StringListConverter implements AttributeConverter<List<String>, String> {
        @Override
        public String convertToDatabaseColumn(List<String> value) {
            return Json.write(value == null ? List.of() : value);
        }

        @Override
        public List<String> convertToEntityAttribute(String db) {
            return db == null ? List.of() : Json.stringList(db);
        }
    }

    @Converter
    public static class JsonNodeConverter implements AttributeConverter<JsonNode, String> {
        @Override
        public String convertToDatabaseColumn(JsonNode value) {
            return value == null ? null : Json.write(value);
        }

        @Override
        public JsonNode convertToEntityAttribute(String db) {
            return db == null ? null : Json.tree(db);
        }
    }
}
