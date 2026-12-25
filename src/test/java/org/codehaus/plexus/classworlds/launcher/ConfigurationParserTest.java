package org.codehaus.plexus.classworlds.launcher;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.codehaus.plexus.classworlds.AbstractClassWorldsTestCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ConfigurationParserTest extends AbstractClassWorldsTestCase {

    final ConfigurationParser configurator = new ConfigurationParser(null, System.getProperties());

    @Test
    void globLoadsInFileNameOrder(@TempDir Path dir) throws Exception {
        List<String> names = Arrays.asList("B.jar", "a.jar", "c.jar", "d.jar", "maven-a.jar", "maven-z.jar");
        // creation order differs from name order both ways, to catch a listing in either order
        for (String name : Arrays.asList("c.jar", "maven-z.jar", "a.jar", "maven-a.jar", "d.jar", "B.jar")) {
            Files.createFile(dir.resolve(name));
        }
        List<String> loaded = new ArrayList<>();
        ConfigurationHandler handler = new ConfigurationHandler() {
            @Override
            public void setAppMain(String mainClassName, String mainRealmName) {}

            @Override
            public void addRealm(String realmName) {}

            @Override
            public void addImportFrom(String relamName, String importSpec) {}

            @Override
            public void addLoadFile(File file) {
                loaded.add(file.getName());
            }

            @Override
            public void addLoadURL(URL url) {}
        };

        new ConfigurationParser(handler, System.getProperties()).loadGlob(dir + File.separator + "*.jar", false);

        assertEquals(names, loaded);
    }

    @Test
    void filterUnterminated() {
        ConfigurationException e =
                assertThrows(ConfigurationException.class, () -> this.configurator.filter("${cheese"));
        assertTrue(e.getMessage().startsWith("Unterminated"));
    }

    @Test
    void filterSolitary() throws Exception {
        System.setProperty("classworlds.test.prop", "test prop value");

        String result = this.configurator.filter("${classworlds.test.prop}");

        assertEquals("test prop value", result);
    }

    @Test
    void filterAtStart() throws Exception {
        System.setProperty("classworlds.test.prop", "test prop value");

        String result = this.configurator.filter("${classworlds.test.prop}cheese");

        assertEquals("test prop valuecheese", result);
    }

    @Test
    void filterAtEnd() throws Exception {
        System.setProperty("classworlds.test.prop", "test prop value");

        String result = this.configurator.filter("cheese${classworlds.test.prop}");

        assertEquals("cheesetest prop value", result);
    }

    @Test
    void filterMultiple() throws Exception {
        System.setProperty("classworlds.test.prop.one", "test prop value one");

        System.setProperty("classworlds.test.prop.two", "test prop value two");

        String result =
                this.configurator.filter("I like ${classworlds.test.prop.one} and ${classworlds.test.prop.two} a lot");

        assertEquals("I like test prop value one and test prop value two a lot", result);
    }

    @Test
    void filterNonExistent() {
        ConfigurationException e =
                assertThrows(ConfigurationException.class, () -> this.configurator.filter("${gollygeewillikers}"));
        assertTrue(e.getMessage().startsWith("No such property"));
    }

    @Test
    void filterInMiddle() throws Exception {
        System.setProperty("classworlds.test.prop", "test prop value");

        String result = this.configurator.filter("cheese${classworlds.test.prop}toast");

        assertEquals("cheesetest prop valuetoast", result);
    }

    @Test
    void loadGlobMatchesBothPrefixAndSuffix(@TempDir Path tempDir) throws Exception {
        Files.createFile(tempDir.resolve("maven-core.jar"));
        Files.createFile(tempDir.resolve("maven-model.jar"));
        Files.createFile(tempDir.resolve("sisu-plexus.jar"));
        Files.createFile(tempDir.resolve("guice.jar"));

        List<File> loaded = new ArrayList<>();
        ConfigurationHandler handler = new NoopConfigurationHandler() {
            @Override
            public void addLoadFile(File file) {
                loaded.add(file);
            }
        };
        ConfigurationParser parser = new ConfigurationParser(handler, System.getProperties());

        parser.loadGlob(new File(tempDir.toFile(), "maven-*.jar").toString(), false);

        assertEquals(
                2,
                loaded.size(),
                "glob 'maven-*.jar' should match only files starting with 'maven-' AND ending with '.jar'");
        List<String> names = loaded.stream().map(File::getName).sorted().collect(Collectors.toList());
        assertEquals(Arrays.asList("maven-core.jar", "maven-model.jar"), names);
    }

    private abstract static class NoopConfigurationHandler implements ConfigurationHandler {
        @Override
        public void setAppMain(String mainClassName, String mainRealmName) {}

        @Override
        public void addRealm(String realmName) {}

        @Override
        public void addImportFrom(String realmName, String importSpec) {}

        @Override
        public void addLoadFile(File file) {}

        @Override
        public void addLoadURL(URL url) {}
    }

    @Test
    void setWithoutUsingOrDefault() {
        assertConfigurationError("set classworlds.test.unset", "Missing using or default clause");
        assertConfigurationError("set classworlds.test.unset default", "Missing using or default clause");
    }

    @Test
    void globWithoutDirectory() {
        assertConfigurationError("[app]\nload *.jar", "Missing directory in wildcard path (2): load *.jar");
        assertConfigurationError("[app]\noptionally *.jar", "Missing directory in wildcard path (2): optionally *.jar");
    }

    @Test
    void globInDirectoryName(@TempDir Path dir) throws Exception {
        assumeFalse(File.separatorChar == '\\', "Windows does not allow * in a file name");
        Path libs = Files.createDirectory(dir.resolve("li*b"));

        assertConfigurationError("[app]\nload " + libs + "/x.jar", "Missing wildcard in file name (2)");
    }

    @Test
    void globInRegularFile(@TempDir Path dir) throws Exception {
        Path file = Files.createFile(dir.resolve("file"));

        parse("[app]\nload " + file + "/*.jar");
    }

    @Test
    void loadWithSlashBeforeDrive(@TempDir Path dir) throws Exception {
        String path = Files.createFile(dir.resolve("a.jar")).toString().replace('\\', '/');

        // as URL.getPath() returns it on Windows; a missing file would fail
        parse("[app]\nload /" + path);
    }

    @Test
    void loadWithoutPath() {
        assertThrows(FileNotFoundException.class, () -> parse("[app]\nload"));
    }

    @Test
    void globAfterFailedParse(@TempDir Path dir) throws Exception {
        Path jar = Files.createFile(dir.resolve("a.jar"));
        ConfigurationParser parser = new ConfigurationParser(new NoopConfigurationHandler() {}, System.getProperties());
        InputStream config = new ByteArrayInputStream(("load " + jar).getBytes(StandardCharsets.UTF_8));
        assertThrows(ConfigurationException.class, () -> parser.parse(config));

        parser.loadGlob(dir + "/*.jar", false);
    }

    private void assertConfigurationError(String config, String message) {
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> parse(config));
        assertTrue(e.getMessage().startsWith(message), e.getMessage());
    }

    private void parse(String config) throws Exception {
        new ConfigurationParser(new NoopConfigurationHandler() {}, System.getProperties())
                .parse(new ByteArrayInputStream(config.getBytes(StandardCharsets.UTF_8)));
    }
}
