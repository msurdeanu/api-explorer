package org.apiexplorer.openapi;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.domain.OAuthLogin.Flow;
import org.snakeyaml.engine.v2.api.LoadSettings;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLFactory;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads Swagger 2.0 and OpenAPI 3.x documents, as JSON or YAML. It does not validate them: what it cannot understand is
 * left out, because many documents in use are not quite right.
 */
public class OpenApiParser {

    private static final List<String> METHODS = List.of("get", "post", "put", "patch", "delete", "head", "options", "trace");
    private static final String DEFAULT_SERVER = "http://localhost:8080";
    private static final String JSON = "application/json";
    /** By the name of the style in the version 3 or of the format in the version 2. Any other has a comma. */
    private static final Map<String, String> SEPARATORS = Map.of("ssv", " ", "spaceDelimited", " ", "tsv", "\t", "pipes", "|", "pipeDelimited", "|");
    private static final SecurityScheme DEFAULT_SCHEME = new SecurityScheme("Authorization", SecurityScheme.Kind.BEARER, Place.HEADER, "",
        "The document does not say how to sign in, so a token is sent to every endpoint.");

    private final ObjectMapper jsonMapper = JsonMapper.builder().build();
    private final ObjectMapper yamlMapper = YAMLMapper.builder(YAMLFactory.builder()
        // The limit of 3 MB is too small for the documents of large APIs
        .loadSettings(LoadSettings.builder().setCodePointLimit(Integer.MAX_VALUE).build())
        .build()).build();

    /**
     * Reads a document.
     *
     * @param location the web address it came from, which the servers may be relative to, or null for a file
     */
    public ApiDocument parse(String source, String content, URI location) {
        final var root = read(content);
        if (!root.path("paths").isObject() || !root.has("openapi") && !root.has("swagger")) {
            throw new ApiException("This is not a Swagger or OpenAPI document: it has no version or no paths.");
        }
        final var schemas = new Schemas(root);
        final var schemes = readSecuritySchemes(root, schemas, location);
        final var info = root.path("info");
        final var title = Schemas.text(info, "title");
        return new ApiDocument(source, title.isEmpty() ? source : title, Schemas.text(info, "version"), readServers(root, location),
            new Reader(root, schemas, schemes).readOperations(), schemes, schemas);
    }

    public static boolean isJson(String content) {
        return clean(content).startsWith("{");
    }

    private static String clean(String content) {
        return content.replace("\uFEFF", "").strip();
    }

    private JsonNode read(String content) {
        final var text = clean(content);
        try {
            return (text.startsWith("{") ? jsonMapper : yamlMapper).readTree(text);
        } catch (JacksonException exception) {
            throw new ApiException("The document is neither JSON nor YAML: " + exception.getOriginalMessage(), exception);
        }
    }

    private static List<String> readServers(JsonNode root, URI location) {
        final var servers = new LinkedHashSet<String>();
        if (root.has("swagger")) {
            final var host = Schemas.text(root, "host");
            final var base = Schemas.text(root, "basePath");
            final var schemes = root.path("schemes").isArray() ? texts(root.path("schemes")) : List.of("");
            for (final var scheme : schemes) {
                final var prefix = scheme.isEmpty() ? "//" : scheme + "://";
                servers.add(absolute(host.isEmpty() ? base : prefix + host + base, location));
            }
        } else {
            for (final var server : root.path("servers").values()) {
                var url = Schemas.text(server, "url");
                for (final var variable : server.path("variables").properties()) {
                    url = url.replace("{" + variable.getKey() + "}", Schemas.text(variable.getValue(), "default"));
                }
                servers.add(absolute(url, location));
            }
        }
        if (servers.isEmpty()) {
            servers.add(absolute("", location));
        }
        return List.copyOf(servers);
    }

    private static String absolute(String server, URI location) {
        var result = server;
        try {
            final var base = location == null ? URI.create(DEFAULT_SERVER) : location;
            // An empty address would be the document itself
            result = base.resolve(server.isEmpty() ? "/" : server).toString();
        } catch (IllegalArgumentException ignored) {
            // The user may correct it in the window
        }
        return result.endsWith("/") ? result.substring(0, result.length() - 1) : result;
    }

    private static List<SecurityScheme> readSecuritySchemes(JsonNode root, Schemas schemas, URI location) {
        final var definitions = root.has("swagger") ? root.path("securityDefinitions") : root.path("components").path("securitySchemes");
        final var schemes = definitions.properties().stream()
            .map(definition -> readSecurityScheme(definition.getKey(), schemas.resolve(definition.getValue()), location))
            .toList();
        return schemes.isEmpty() ? List.of(DEFAULT_SCHEME) : schemes;
    }

    private static SecurityScheme readSecurityScheme(String name, JsonNode definition, URI location) {
        final var type = Schemas.text(definition, "type");
        final var basic = "basic".equals(type) || "basic".equalsIgnoreCase(Schemas.text(definition, "scheme"));
        final var kind = "apiKey".equals(type) ? SecurityScheme.Kind.API_KEY : basic ? SecurityScheme.Kind.BASIC : SecurityScheme.Kind.BEARER;
        final var place = switch (Schemas.text(definition, "in")) {
            case "query" -> Place.QUERY;
            case "cookie" -> Place.COOKIE;
            default -> Place.HEADER;
        };
        return new SecurityScheme(name, kind, place, Schemas.text(definition, "name"), Schemas.text(definition, "description"),
            readLogins(definition, location));
    }

    private static List<OAuthLogin> readLogins(JsonNode definition, URI location) {
        final var discovery = Schemas.text(definition, "openIdConnectUrl");
        if (!discovery.isEmpty()) {
            final var address = resolve(discovery, location);
            return List.of(createLogin(Flow.BROWSER, address, "", ""), createLogin(Flow.CLIENT_CREDENTIALS, address, "", ""));
        }
        // The version 2 has a single flow, in the definition itself
        final var flows = definition.has("flow") ? Map.of(Schemas.text(definition, "flow"), definition).entrySet() : definition.path("flows").properties();
        return flows.stream().map(entry -> {
            final var flow = switch (entry.getKey()) {
                case "clientCredentials", "application" -> Flow.CLIENT_CREDENTIALS;
                case "password" -> Flow.PASSWORD;
                // The implicit flow is no longer recommended, and the servers which have it usually have the other one too
                default -> Flow.BROWSER;
            };
            return createLogin(flow, resolve(Schemas.text(entry.getValue(), "tokenUrl"), location),
                resolve(Schemas.text(entry.getValue(), "authorizationUrl"), location), String.join(" ", entry.getValue().path("scopes").propertyNames()));
        }).toList();
    }

    private static OAuthLogin createLogin(Flow flow, String tokenUrl, String authorizationUrl, String scopes) {
        return new OAuthLogin(flow, tokenUrl, authorizationUrl, "", "", "", "", "", scopes);
    }

    private static String resolve(String address, URI location) {
        try {
            return address.isEmpty() || location == null ? address : location.resolve(address).toString();
        } catch (IllegalArgumentException ignored) {
            // The user may correct it in the window
            return address;
        }
    }

    private static List<String> texts(JsonNode array) {
        return array.values().stream().map(value -> value.asString("")).toList();
    }

    /**
     * Reads the endpoints of one document.
     */
    private record Reader(JsonNode root, Schemas schemas, List<SecurityScheme> schemes) {

        private List<Operation> readOperations() {
            final var operations = new ArrayList<Operation>();
            for (final var path : root.path("paths").properties()) {
                final var item = schemas.resolve(path.getValue());
                for (final var method : METHODS) {
                    if (item.path(method).isObject()) {
                        operations.add(readOperation(method, path.getKey(), item, item.path(method)));
                    }
                }
            }
            return operations;
        }

        private Operation readOperation(String method, String path, JsonNode item, JsonNode node) {
            final var declared = readDeclaredParameters(item, node);
            final var parameters = declared.stream().flatMap(this::readParameter).toList();
            final var tag = node.path("tags").path(0).asString("");
            final var produces = produces(node);
            return new Operation(method.toUpperCase(Locale.ROOT), path, Schemas.text(node, "operationId"), tag.isEmpty() ? "default" : tag,
                Schemas.text(node, "summary"), Schemas.text(node, "description"), node.path("deprecated").asBoolean(false),
                parameters, chooseBody(readBodies(node, declared)), produces, readSecurity(node));
        }

        /**
         * Those of the path come first, unless the endpoint has its own with the same name.
         */
        private List<JsonNode> readDeclaredParameters(JsonNode item, JsonNode node) {
            final var declared = new LinkedHashMap<String, JsonNode>();
            Stream.of(item, node).flatMap(owner -> owner.path("parameters").values().stream()).map(schemas::resolve)
                .forEach(parameter -> declared.put(Schemas.text(parameter, "in") + ":" + Schemas.text(parameter, "name"), parameter));
            return List.copyOf(declared.values());
        }

        private Stream<Parameter> readParameter(JsonNode node) {
            final var place = switch (Schemas.text(node, "in")) {
                case "path" -> Place.PATH;
                case "query" -> Place.QUERY;
                case "header" -> Place.HEADER;
                case "cookie" -> Place.COOKIE;
                default -> null;
            };
            if (place == null) {
                return Stream.empty();
            }
            final var name = Schemas.text(node, "name");
            final var inContent = node.path("content").values().stream().findFirst();
            // In Swagger 2.0 the parameter itself is its schema
            final var schema = inContent.map(content -> content.path("schema")).orElse(node.has("schema") ? node.path("schema") : node);
            final var flat = schemas.flatten(schema);
            if (place == Place.QUERY && inContent.isEmpty() && flat.path("properties").isObject()) {
                return readObjectParameter(name, node, flat);
            }
            final var required = place == Place.PATH || node.path("required").asBoolean(false);
            return Stream.of(createParameter(name, place, required, node, schema, separator(node, place)));
        }

        /**
         * An object in the query, such as the {@code Pageable} of Spring, is sent as a parameter for each of its properties.
         */
        private Stream<Parameter> readObjectParameter(String name, JsonNode node, JsonNode flat) {
            final var deep = "deepObject".equals(Schemas.text(node, "style"));
            final var required = node.path("required").asBoolean(false) ? schemas.required(flat) : Set.of();
            return flat.path("properties").properties().stream().map(property -> createParameter(
                deep ? name + "[" + property.getKey() + "]" : property.getKey(), Place.QUERY, required.contains(property.getKey()),
                schemas.resolve(property.getValue()), property.getValue(), ""));
        }

        private Parameter createParameter(String name, Place place, boolean required, JsonNode owner, JsonNode schema, String separator) {
            final var flat = schemas.flatten(schema);
            final var items = schemas.flatten(flat.path("items"));
            final var list = "array".equals(schemas.type(flat));
            final var example = readExample(owner, flat);
            final var description = Schemas.text(owner, "description");
            return new Parameter(name, place, kind(flat, items), schemas.describe(schema), required,
                description.isEmpty() ? Schemas.text(flat, "description") : description,
                texts((list ? items : flat).path("enum")), exampleText(example), separator);
        }

        private JsonNode readExample(JsonNode owner, JsonNode flat) {
            final var own = schemas.example(owner);
            if (!own.isMissingNode()) {
                return own;
            }
            return firstExample(owner).orElseGet(() -> schemas.example(flat));
        }

        /**
         * The first of the named examples, which the version 3 of OpenAPI has.
         */
        private Optional<JsonNode> firstExample(JsonNode owner) {
            return owner.path("examples").properties().stream().findFirst()
                .map(example -> schemas.resolve(example.getValue()).path("value")).filter(value -> !value.isMissingNode());
        }

        private ValueKind kind(JsonNode flat, JsonNode items) {
            return switch (schemas.type(flat)) {
                case "array" -> isFile(items) ? ValueKind.FILE_LIST : "object".equals(schemas.type(items)) ? ValueKind.JSON : ValueKind.LIST;
                case "object" -> ValueKind.JSON;
                default -> isFile(flat) ? ValueKind.FILE : ValueKind.SINGLE;
            };
        }

        private boolean isFile(JsonNode flat) {
            final var type = schemas.type(flat);
            return "file".equals(type) || "string".equals(type) && ("binary".equals(Schemas.text(flat, "format")) || flat.has("contentMediaType"));
        }

        private static String exampleText(JsonNode example) {
            if (example.isArray() && example.values().stream().allMatch(JsonNode::isValueNode)) {
                return String.join(", ", texts(example));
            }
            return example.isContainer() ? example.toString() : example.asString("");
        }

        private static String separator(JsonNode node, Place place) {
            final var style = Schemas.text(node, node.has("collectionFormat") ? "collectionFormat" : "style");
            // Only the version 3 has a schema in the parameter, and there a list in the query repeats the name by default
            final var inQuery = place == Place.QUERY && node.has("schema");
            final var byDefault = inQuery && (style.isEmpty() || "form".equals(style));
            final var repeated = "multi".equals(style) || inQuery && node.path("explode").asBoolean(byDefault);
            return repeated ? "" : SEPARATORS.getOrDefault(style, ",");
        }

        /**
         * JSON, or when the document does not have it, the first format it has, such as a form with a file.
         */
        private static BodyContent chooseBody(List<BodyContent> bodies) {
            final var ordered = Stream.of(bodies.stream().filter(body -> body.contentType().startsWith(JSON)), bodies.stream().filter(BodyContent::isJson),
                bodies.stream()).flatMap(some -> some);
            return ordered.findFirst().map(body -> "*/*".equals(body.contentType())
                ? new BodyContent(JSON, body.schema(), body.example(), body.fields()) : body).orElse(null);
        }

        private List<BodyContent> readBodies(JsonNode node, List<JsonNode> declared) {
            if (root.has("swagger")) {
                return readSwagger2Bodies(node, declared);
            }
            return schemas.resolve(node.path("requestBody")).path("content").properties().stream().map(content -> {
                final var media = content.getValue();
                final var example = media.has("example") ? media.path("example") : firstExample(media).orElse(media.path("example"));
                final var body = new BodyContent(content.getKey(), media.path("schema"), example, List.of());
                return body.isForm() ? new BodyContent(content.getKey(), media.path("schema"), example, readFields(media.path("schema"))) : body;
            }).toList();
        }

        private List<BodyContent> readSwagger2Bodies(JsonNode node, List<JsonNode> declared) {
            final var consumes = texts(node.has("consumes") ? node.path("consumes") : root.path("consumes"));
            final var fields = declared.stream().filter(parameter -> "formData".equals(Schemas.text(parameter, "in")))
                .map(parameter -> createParameter(Schemas.text(parameter, "name"), Place.FORM, parameter.path("required").asBoolean(false),
                    parameter, parameter, separator(parameter, Place.FORM)))
                .toList();
            final var body = declared.stream().filter(parameter -> "body".equals(Schemas.text(parameter, "in"))).findFirst();
            if (!fields.isEmpty()) {
                final var multipart = consumes.contains("multipart/form-data") || fields.stream().anyMatch(field -> field.kind() == ValueKind.FILE);
                final var type = multipart ? "multipart/form-data" : "application/x-www-form-urlencoded";
                return List.of(new BodyContent(type, root.path(""), root.path(""), fields));
            }
            return body.map(found -> (consumes.isEmpty() ? List.of(JSON) : consumes).stream()
                .map(type -> new BodyContent(type, found.path("schema"), root.path(""), List.of()))
                .toList()).orElse(List.of());
        }

        private List<Parameter> readFields(JsonNode schema) {
            final var flat = schemas.flatten(schema);
            final var required = schemas.required(flat);
            return flat.path("properties").properties().stream()
                .map(property -> createParameter(property.getKey(), Place.FORM, required.contains(property.getKey()),
                    schemas.resolve(property.getValue()), property.getValue(), ""))
                .toList();
        }

        /**
         * JSON, unless the document has only other formats, such as a file.
         */
        private String produces(JsonNode node) {
            final var declared = root.has("swagger")
                ? texts(node.has("produces") ? node.path("produces") : root.path("produces")).stream()
                : node.path("responses").values().stream().map(schemas::resolve).flatMap(response -> response.path("content").propertyNames().stream());
            final var types = declared.distinct().filter(type -> !"*/*".equals(type)).toList();
            final var json = types.stream().filter(type -> type.contains("json")).toList();
            return types.isEmpty() ? JSON : String.join(", ", json.isEmpty() ? types : json);
        }

        private Set<String> readSecurity(JsonNode node) {
            final var security = node.has("security") ? node.path("security") : root.path("security");
            if (security.isMissingNode()) {
                // Many documents forget to say it, so whatever the user has filled in is sent
                return schemes.stream().map(SecurityScheme::name).collect(Collectors.toUnmodifiableSet());
            }
            return security.values().stream().flatMap(requirement -> requirement.propertyNames().stream()).collect(Collectors.toUnmodifiableSet());
        }

    }

}
