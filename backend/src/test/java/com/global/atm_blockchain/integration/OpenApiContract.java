package com.global.atm_blockchain.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Reads docs/openapi/integration-v1.yaml and checks real requests and answers against it. It knows only
 * the parts of OpenAPI that file uses (type, format, enum, pattern, length, items, properties, required,
 * additionalProperties, $ref), so that no validator library is needed. The same class is in the Cashflow
 * Platform's tests (cashflow/src/test/java/app/cashflow/bank/); keep the two alike.
 */
final class OpenApiContract {

    private final Map<String, Object> document;

    private OpenApiContract(Map<String, Object> document) {
        this.document = document;
    }

    /** The file is found from the module folder (tests run there) or from the repository root. */
    static OpenApiContract load() throws IOException {
        for (String candidate : List.of("../docs/openapi/integration-v1.yaml", "docs/openapi/integration-v1.yaml")) {
            Path file = Path.of(candidate);
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    return new OpenApiContract(new Yaml().load(in));
                }
            }
        }
        throw new IOException("docs/openapi/integration-v1.yaml not found");
    }

    // ---- what the file says exists --------------------------------------------------------------

    /** "GET /api/v1/x/{}" for each operation that has one of these tags; variable names do not matter. */
    Set<String> operations(Set<String> tags) {
        Set<String> found = new LinkedHashSet<>();
        for (Map.Entry<String, Object> path : map(document.get("paths")).entrySet()) {
            for (Map.Entry<String, Object> operation : map(path.getValue()).entrySet()) {
                if (operation.getValue() instanceof Map<?, ?> details) {
                    List<?> operationTags = details.get("tags") instanceof List<?> list ? list : List.of();
                    if (operationTags.stream().anyMatch(tags::contains)) {
                        found.add(operation.getKey().toUpperCase() + " " + normalise(path.getKey()));
                    }
                }
            }
        }
        return found;
    }

    static String normalise(String path) {
        return path.replaceAll("\\{[^/}]+}", "{}");
    }

    /** The documented answer for this status, or null if the file does not document that status. */
    Map<String, Object> answer(String method, String specPath, int status) {
        Map<String, Object> operation = map(map(map(document.get("paths")).get(specPath)).get(method.toLowerCase()));
        Object response = map(operation.get("responses")).get(String.valueOf(status));
        return response == null ? null : resolve(map(response));
    }

    /** Null where the answer has no body. */
    Map<String, Object> answerSchema(String method, String specPath, int status) {
        Map<String, Object> answer = answer(method, specPath, status);
        Map<String, Object> content = map(answer == null ? null : answer.get("content"));
        // application/json for answers, application/problem+json for errors
        Map<String, Object> body = map(content.isEmpty() ? null : content.values().iterator().next());
        return body.get("schema") == null ? null : map(body.get("schema"));
    }

    // ---- checking a value -----------------------------------------------------------------------

    List<String> validate(String schemaName, JsonNode value) {
        return validate(map(map(map(document.get("components")).get("schemas")).get(schemaName)), value, "$");
    }

    List<String> validate(Map<String, Object> schema, JsonNode value) {
        return validate(schema, value, "$");
    }

    private List<String> validate(Map<String, Object> raw, JsonNode value, String at) {
        Map<String, Object> schema = resolve(raw);
        List<String> problems = new ArrayList<>();
        Object type = schema.get("type");
        List<String> types = type instanceof List<?> list ? list.stream().map(Object::toString).toList()
                : type == null ? List.of() : List.of(type.toString());
        if (value == null || value.isNull() || value.isMissingNode()) {
            if (!types.isEmpty() && !types.contains("null")) {
                problems.add(at + ": is null, expected " + types);
            }
            return problems;
        }
        if (!types.isEmpty() && types.stream().noneMatch(t -> isType(t, value))) {
            problems.add(at + ": is " + value.getNodeType() + ", expected " + types);
            return problems;
        }
        if (schema.get("enum") instanceof List<?> allowed && !allowed.contains(value.asText())) {
            problems.add(at + ": " + value.asText() + " is not one of " + allowed);
        }
        if (value.isTextual()) {
            text(schema, value.asText(), at, problems);
        }
        if (value.isObject()) {
            object(schema, value, at, problems);
        }
        if (value.isArray()) {
            if (schema.get("minItems") instanceof Number min && value.size() < min.intValue()) {
                problems.add(at + ": needs at least " + min + " items");
            }
            if (schema.get("items") != null) {
                for (int i = 0; i < value.size(); i++) {
                    problems.addAll(validate(map(schema.get("items")), value.get(i), at + "[" + i + "]"));
                }
            }
        }
        return problems;
    }

    private void text(Map<String, Object> schema, String text, String at, List<String> problems) {
        if (schema.get("pattern") instanceof String pattern && !Pattern.compile(pattern).matcher(text).find()) {
            problems.add(at + ": does not match " + pattern);
        }
        if (schema.get("minLength") instanceof Number min && text.length() < min.intValue()) {
            problems.add(at + ": shorter than " + min);
        }
        if (schema.get("maxLength") instanceof Number max && text.length() > max.intValue()) {
            problems.add(at + ": longer than " + max);
        }
        try {
            switch (String.valueOf(schema.get("format"))) {
                case "uuid" -> UUID.fromString(text);
                case "date-time" -> Instant.parse(text);
                case "date" -> LocalDate.parse(text);
                default -> { }
            }
        } catch (RuntimeException e) {
            problems.add(at + ": is not a valid " + schema.get("format"));
        }
    }

    private void object(Map<String, Object> schema, JsonNode value, String at, List<String> problems) {
        Map<String, Object> properties = map(schema.get("properties"));
        if (schema.get("required") instanceof List<?> required) {
            for (Object name : required) {
                if (!value.has(name.toString())) {
                    problems.add(at + ": " + name + " is missing");
                }
            }
        }
        value.fieldNames().forEachRemaining(name -> {
            if (properties.containsKey(name)) {
                problems.addAll(validate(map(properties.get(name)), value.get(name), at + "." + name));
            } else if (Boolean.FALSE.equals(schema.get("additionalProperties"))) {
                problems.add(at + ": " + name + " is not allowed");
            }
        });
    }

    private static boolean isType(String type, JsonNode value) {
        return switch (type) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isTextual();
            case "integer" -> value.isIntegralNumber();
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "null" -> value.isNull();
            default -> false;
        };
    }

    // ---- plumbing -------------------------------------------------------------------------------

    private Map<String, Object> resolve(Map<String, Object> node) {
        Object ref = node.get("$ref");
        if (ref == null) {
            return node;
        }
        Object target = document;
        for (String part : ref.toString().substring(2).split("/")) {
            target = map(target).get(part);
        }
        return resolve(map(target));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }
}
