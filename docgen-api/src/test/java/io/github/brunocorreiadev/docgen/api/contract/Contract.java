package io.github.brunocorreiadev.docgen.api.contract;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.dialect.Dialects;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * {@code docs/api/openapi.yaml}, read for the conformance tests (D-33): its operations, and its
 * schemas as JSON Schema 2020-12 validators (OpenAPI 3.1 dialect, formats asserted).
 */
final class Contract {

  /** The server prefix of every path ({@code servers[0].url}). */
  static final String PREFIX = "/api/v1";

  // The document is registered under this IRI, so the $refs inside it resolve without a network.
  private static final String DOCUMENT = "https://docgen.local/contract/openapi.json";
  private static final String INLINE = "https://docgen.local/contract/inline.json";
  private static final Set<String> METHODS =
      Set.of("get", "put", "post", "delete", "patch", "head", "options");

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final JsonNode document;
  private final SchemaRegistry schemas;

  private Contract(JsonNode document) {
    this.document = document;
    String json = JSON.writeValueAsString(document);
    this.schemas =
        SchemaRegistry.withDefaultDialect(
            Dialects.getOpenApi31(),
            builder ->
                builder
                    .schemas(Map.of(DOCUMENT, json))
                    .schemaRegistryConfig(
                        SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));
  }

  static Contract load() {
    Path file = repositoryRoot().resolve("docs/api/openapi.yaml");
    return new Contract(YAMLMapper.builder().build().readTree(file.toFile()));
  }

  /** The repository root, from the module directory Maven runs the tests in. */
  static Path repositoryRoot() {
    Path root = Path.of("").toAbsolutePath().getParent();
    if (root == null || !Files.isRegularFile(root.resolve("docs/api/openapi.yaml"))) {
      throw new IllegalStateException("tests must run from the docgen-api module");
    }
    return root;
  }

  JsonNode document() {
    return document;
  }

  String version() {
    return document.get("info").get("version").asString();
  }

  /**
   * The operations as {@code "GET /api/v1/tasks/{taskId}"}.
   *
   * @param planned true for the operations marked {@code x-status: planned} only, false for the
   *     others: the ones the server must serve
   */
  Set<String> operations(boolean planned) {
    Set<String> operations = new TreeSet<>();
    document
        .get("paths")
        .properties()
        .forEach(path ->
            path.getValue()
                .properties()
                .forEach(operation -> {
                  if (METHODS.contains(operation.getKey())
                      && isPlanned(operation.getValue()) == planned) {
                    operations.add(
                        operation.getKey().toUpperCase(Locale.ROOT) + " " + PREFIX + path.getKey());
                  }
                }));
    return operations;
  }

  private static boolean isPlanned(JsonNode operation) {
    return "planned".equals(operation.path("x-status").asString(null));
  }

  /** The operation object for a method and a path as the contract writes it. */
  JsonNode operation(String method, String path) {
    JsonNode operation = document.get("paths").path(path).path(method.toLowerCase(Locale.ROOT));
    if (operation.isMissingNode()) {
      throw new AssertionError("No " + method + " " + path + " in the contract");
    }
    return operation;
  }

  /**
   * The response object an operation declares for {@code status}, with a {@code $ref} to {@code
   * components/responses} followed; empty when the operation does not list the status.
   */
  Optional<JsonNode> response(String method, String path, int status) {
    JsonNode response = operation(method, path).get("responses").path(String.valueOf(status));
    return response.isMissingNode() ? Optional.empty() : Optional.of(resolve(response));
  }

  /** Follows a local {@code $ref} ({@code #/...}) once, or returns the node. */
  JsonNode resolve(JsonNode node) {
    JsonNode ref = node.get("$ref");
    if (ref == null) {
      return node;
    }
    JsonNode target = document.at(ref.asString().substring(1));
    if (target.isMissingNode()) {
      throw new AssertionError("Dangling $ref " + ref.asString());
    }
    return target;
  }

  /** A validator for a schema written anywhere in the contract (inline or a {@code $ref}). */
  Schema schema(JsonNode schema) {
    return schemas.getSchema(SchemaLocation.of(INLINE), absolute(schema.deepCopy()));
  }

  /** A validator for {@code #/components/schemas/<name>}. */
  Schema component(String name) {
    if (document.at("/components/schemas/" + name).isMissingNode()) {
      throw new AssertionError("No schema " + name + " in the contract");
    }
    return schema(JSON.createObjectNode().put("$ref", "#/components/schemas/" + name));
  }

  /** The errors of {@code instance} against {@code schema}, one readable line each. */
  static List<String> errors(Schema schema, JsonNode instance) {
    List<String> errors = new ArrayList<>();
    for (Error error : schema.validate(instance)) {
      errors.add(error.getInstanceLocation() + ": " + error.getMessage());
    }
    return errors;
  }

  /**
   * Makes the local {@code $ref}s of a schema copied out of the document point into it, so they
   * still resolve once the schema stands on its own.
   */
  private static JsonNode absolute(JsonNode node) {
    if (node instanceof ObjectNode object) {
      JsonNode ref = object.get("$ref");
      if (ref != null && ref.isString() && ref.asString().startsWith("#/")) {
        object.put("$ref", DOCUMENT + ref.asString());
      }
      object.properties().forEach(property -> absolute(property.getValue()));
    } else if (node.isArray()) {
      node.forEach(Contract::absolute);
    }
    return node;
  }
}
