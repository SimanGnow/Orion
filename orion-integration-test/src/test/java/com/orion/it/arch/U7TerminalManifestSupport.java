package com.orion.it.arch;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

final class U7TerminalManifestSupport {

    static final String PUBLIC_API_MANIFEST = "/u7/terminal-public-api.txt";
    static final String RETIRED_TYPES_MANIFEST = "/u7/terminal-retired-types.txt";
    static final String PUBLIC_API_HEADER =
            "# source=3ba0e06; tool=javap -public; normalized=sorted-fqn-signature-no-path-no-compiled-from";

    private static final String U5_GUARD = "com.orion.it.arch.U5IntegrationRetirementGuardTest";
    private static final String DEPRECATED_GUARD =
            "com.orion.it.arch.DeprecatedManifestRetirementGuardTest";
    private static final String EVENT_BUS_GUARD = "com.orion.it.arch.EventBusRetirementGuardTest";

    private static final Set<String> EVENT_BUS_SOURCE_FILES = Set.of(
            "orion-event-core/src/main/java/com/orion/event/bus/EventBus.java",
            "orion-event-core/src/main/java/com/orion/event/bus/EventBusImplementation.java",
            "orion-event-core/src/main/java/com/orion/event/bus/TransportTargetMismatchException.java",
            "orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeEventBus.java");

    private static final Set<String> U7_RETIRED_TYPES = Set.of(
            "com.orion.eventbus.kafka.codec.GsonEventJsonCodec",
            "com.orion.eventbus.redis.codec.GsonEventJsonCodec");

    private static final Set<String> U7_RETIRED_SOURCE_FILES = Set.of(
            "orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/GsonEventJsonCodec.java",
            "orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/GsonEventJsonCodec.java");

    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules");

    private static final List<String> EVENT_CORE_API_PACKAGES = List.of(
            "com.orion.event.core.codec.",
            "com.orion.event.core.delivery.",
            "com.orion.event.core.domain.",
            "com.orion.event.core.metadata.",
            "com.orion.event.core.receive.",
            "com.orion.event.core.registry.");

    private U7TerminalManifestSupport() {
    }

    static Path findRepoRoot() {
        Path directory = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        while (directory != null && Files.isDirectory(directory)) {
            if (Files.isDirectory(directory.resolve("orion-core"))
                    && Files.isDirectory(directory.resolve("orion-api"))) {
                return directory;
            }
            directory = directory.getParent();
        }
        throw new IllegalStateException("Repository root not found");
    }

    static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + path, exception);
        }
    }

    static List<String> readManifest(String resource) {
        return readResourceLines(resource).stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .filter(line -> !line.startsWith("#"))
                .toList();
    }

    static String readManifestHeader(String resource) {
        return readResourceLines(resource).stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Manifest resource is empty: " + resource));
    }

    private static List<String> readResourceLines(String resource) {
        InputStream stream = U7TerminalManifestSupport.class.getResourceAsStream(resource);
        if (stream == null) {
            throw new IllegalStateException("Manifest resource not found: " + resource);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read manifest resource: " + resource, exception);
        }
    }

    static RetiredManifest readRetiredManifest() {
        Set<String> types = new LinkedHashSet<>();
        Set<String> sources = new LinkedHashSet<>();
        for (String record : readManifest(RETIRED_TYPES_MANIFEST)) {
            String[] parts = record.split("\\t", 2);
            if (parts.length != 2 || parts[1].isBlank()) {
                throw new IllegalStateException("Invalid retired manifest record: " + record);
            }
            switch (parts[0]) {
                case "TYPE" -> types.add(parts[1]);
                case "SOURCE" -> sources.add(parts[1]);
                default -> throw new IllegalStateException("Unknown retired manifest record: " + record);
            }
        }
        return new RetiredManifest(Set.copyOf(types), Set.copyOf(sources));
    }

    static RetiredManifest expectedRetiredManifest() {
        Set<String> types = new TreeSet<>();
        types.addAll(reflectStringCollection(U5_GUARD, "RETIRED_TYPES"));
        types.addAll(reflectStringCollection(DEPRECATED_GUARD, "RETIRED_TYPES"));
        types.add(reflectString(EVENT_BUS_GUARD, "EVENT_BUS_FQN"));
        types.add(reflectString(EVENT_BUS_GUARD, "OLD_TRANSPORT_FQN"));
        types.add(reflectString(EVENT_BUS_GUARD, "OLD_MISMATCH_FQN"));
        types.addAll(U7_RETIRED_TYPES);

        Set<String> sources = new TreeSet<>();
        sources.addAll(reflectStringCollection(U5_GUARD, "RETIRED_SOURCE_FILES"));
        sources.addAll(reflectStringCollection(DEPRECATED_GUARD, "RETIRED_SOURCE_FILES"));
        sources.addAll(EVENT_BUS_SOURCE_FILES);
        sources.addAll(U7_RETIRED_SOURCE_FILES);
        return new RetiredManifest(Set.copyOf(types), Set.copyOf(sources));
    }

    static List<String> supportedPublicApi(Path root) throws IOException, InterruptedException {
        Path apiClasses = root.resolve("orion-api/target/classes");
        Path eventCoreClasses = root.resolve("orion-event-core/target/classes");
        if (!Files.isDirectory(apiClasses) || !Files.isDirectory(eventCoreClasses)) {
            throw new IllegalStateException("orion-api and orion-event-core must be compiled before API comparison");
        }

        List<String> classNames = new ArrayList<>();
        classNames.addAll(scopedClassNames(apiClasses, true));
        classNames.addAll(scopedClassNames(eventCoreClasses, false));

        String classPath = apiClasses + System.getProperty("path.separator") + eventCoreClasses;
        List<String> signatures = new ArrayList<>();
        for (String className : classNames.stream().sorted().toList()) {
            signatures.addAll(normalizeJavap(className, invokeJavap(classPath, className)));
        }
        signatures.sort(String::compareTo);
        return List.copyOf(signatures);
    }

    static List<String> normalizeJavap(String className, String output) {
        List<String> semanticLines = output.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .filter(line -> !line.startsWith("Compiled from "))
                .filter(line -> !line.equals("{") && !line.equals("}"))
                .map(line -> line.replaceAll("\\s+", " "))
                .toList();
        if (semanticLines.isEmpty() || !semanticLines.getFirst().startsWith("public ")) {
            return List.of();
        }
        return semanticLines.stream()
                .map(signature -> className + "\t" + signature)
                .toList();
    }

    static Class<?> load(String className) {
        try {
            return Class.forName(className, false, Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    static List<String> findActiveProductionReferences(Path root, Collection<String> retiredTypes)
            throws IOException {
        List<String> violations = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return SKIP_DIRECTORIES.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (!isActiveProductionFile(relative)) {
                    return FileVisitResult.CONTINUE;
                }
                String content = stripProductionComments(relative, Files.readString(file));
                retiredTypes.stream()
                        .filter(type -> exactTypePattern(type).matcher(content).find())
                        .forEach(type -> violations.add(relative + " <- " + type));
                return FileVisitResult.CONTINUE;
            }
        });
        violations.sort(String::compareTo);
        return List.copyOf(violations);
    }

    static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)//.*$", "");
    }

    private static List<String> scopedClassNames(Path classesRoot, boolean apiModule) throws IOException {
        try (var paths = Files.walk(classesRoot)) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".class"))
                    .map(classesRoot::relativize)
                    .map(Path::toString)
                    .map(path -> path.replace('\\', '/'))
                    .map(path -> path.substring(0, path.length() - ".class".length()).replace('/', '.'))
                    .filter(className -> apiModule ? isSupportedApiClass(className) : isSupportedEventCoreClass(className))
                    .sorted()
                    .toList();
        }
    }

    private static boolean isSupportedApiClass(String className) {
        return className.equals("com.orion.api.annotation.Published")
                || className.equals("com.orion.api.annotation.Subscribe")
                || className.startsWith("com.orion.api.event.");
    }

    private static boolean isSupportedEventCoreClass(String className) {
        return EVENT_CORE_API_PACKAGES.stream().anyMatch(className::startsWith);
    }

    private static String invokeJavap(String classPath, String className) throws IOException, InterruptedException {
        Path javap = Path.of(System.getProperty("java.home"), "bin", "javap");
        Process process = new ProcessBuilder(javap.toString(), "-public", "-classpath", classPath, className)
                .redirectErrorStream(true)
                .start();
        String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IllegalStateException("javap failed for " + className + ": " + output);
        }
        return output;
    }

    private static Collection<String> reflectStringCollection(String className, String fieldName) {
        Object value = reflectField(className, fieldName);
        if (!(value instanceof Collection<?> values)) {
            throw new IllegalStateException(className + "#" + fieldName + " is not a Collection");
        }
        return values.stream().map(String.class::cast).toList();
    }

    private static String reflectString(String className, String fieldName) {
        return String.class.cast(reflectField(className, fieldName));
    }

    private static Object reflectField(String className, String fieldName) {
        Class<?> owner = load(className);
        if (owner == null) {
            throw new IllegalStateException("Guard class not found: " + className);
        }
        try {
            Field field = owner.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(null);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot reflect " + className + "#" + fieldName, exception);
        }
    }

    private static boolean isActiveProductionFile(String relative) {
        boolean productionJava = relative.startsWith("orion-")
                && relative.contains("/src/main/java/")
                && relative.endsWith(".java");
        boolean productionResource = relative.startsWith("orion-")
                && relative.contains("/src/main/resources/");
        boolean pom = relative.equals("pom.xml") || relative.endsWith("/pom.xml");
        return productionJava || productionResource || pom;
    }

    private static String stripProductionComments(String relative, String content) {
        if (relative.endsWith(".java")) {
            return stripComments(content);
        }
        return content.replaceAll("(?s)<!--.*?-->", "")
                .replaceAll("(?m)^\\s*#.*$", "")
                .replaceAll("(?m)^\\s*//.*$", "");
    }

    private static Pattern exactTypePattern(String type) {
        return Pattern.compile("(?<![\\w$])" + Pattern.quote(type) + "(?![\\w$])");
    }

    record RetiredManifest(Set<String> types, Set<String> sources) {
    }
}
