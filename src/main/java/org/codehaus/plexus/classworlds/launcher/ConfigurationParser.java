package org.codehaus.plexus.classworlds.launcher;

/*
 * Copyright 2001-2006 Codehaus Foundation.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

import org.codehaus.plexus.classworlds.realm.DuplicateRealmException;
import org.codehaus.plexus.classworlds.realm.NoSuchRealmException;

/**
 * Event based launcher configuration parser, delegating effective configuration handling to ConfigurationHandler.
 *
 * @author <a href="mailto:bob@eng.werken.com">bob mcwhirter</a>
 * @author Jason van Zyl
 * @author Igor Fedorenko
 * @see ConfigurationHandler
 */
public class ConfigurationParser {
    public static final String MAIN_PREFIX = "main is";

    public static final String SET_PREFIX = "set";

    public static final String IMPORT_PREFIX = "import";

    public static final String LOAD_PREFIX = "load";

    /**
     * Optionally spec prefix.
     */
    public static final String OPTIONALLY_PREFIX = "optionally";

    protected static final String FROM_SEPARATOR = " from ";

    protected static final String USING_SEPARATOR = " using ";

    protected static final String DEFAULT_SEPARATOR = " default ";

    private final ConfigurationHandler handler;

    private final Properties systemProperties;

    /**
     * What to throw if the current line loads something: set while the first realm is still missing.
     */
    private ConfigurationException missingRealm;

    public ConfigurationParser(ConfigurationHandler handler, Properties systemProperties) {
        this.handler = handler;
        this.systemProperties = systemProperties;
    }

    /**
     * Parse launcher configuration file and send events to the handler.
     *
     * @param is the inputstream
     * @throws IOException when IOException occurs
     * @throws ConfigurationException when ConfigurationException occurs
     * @throws DuplicateRealmException when realm already exists
     * @throws NoSuchRealmException when realm doesn't exist
     */
    public void parse(InputStream is)
            throws IOException, ConfigurationException, DuplicateRealmException, NoSuchRealmException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {

            String line;

            int lineNo = 0;

            boolean mainSet = false;

            String curRealm = null;

            while (true) {
                line = reader.readLine();

                if (line == null) {
                    break;
                }

                ++lineNo;
                line = line.trim();

                if (canIgnore(line)) {
                    continue;
                }

                char lineFirstChar = line.charAt(0);
                switch (lineFirstChar) {
                    case 'm': {
                        if (line.startsWith(MAIN_PREFIX)) {
                            if (mainSet) {
                                throw new ConfigurationException("Duplicate main configuration", lineNo, line);
                            }

                            int fromLoc = line.indexOf(FROM_SEPARATOR, MAIN_PREFIX.length());

                            if (fromLoc < 0) {
                                throw new ConfigurationException("Missing from clause", lineNo, line);
                            }

                            String mainClassName = filter(line.substring(MAIN_PREFIX.length(), fromLoc)
                                    .trim());

                            String mainRealmName = filter(line.substring(fromLoc + FROM_SEPARATOR.length())
                                    .trim());

                            this.handler.setAppMain(mainClassName, mainRealmName);

                            mainSet = true;

                            break;
                        }
                        throw new ConfigurationException("Unhandled configuration", lineNo, line);
                    }
                    case 's': {
                        if (line.startsWith(SET_PREFIX)) {
                            String conf = line.substring(SET_PREFIX.length()).trim();

                            int usingLoc = conf.indexOf(USING_SEPARATOR);

                            String property = null;

                            String propertiesFileName = null;

                            if (usingLoc >= 0) {
                                property = conf.substring(0, usingLoc).trim();

                                propertiesFileName = filter(conf.substring(usingLoc + USING_SEPARATOR.length())
                                        .trim());

                                conf = propertiesFileName;
                            }

                            String defaultValue = null;

                            int defaultLoc = conf.indexOf(DEFAULT_SEPARATOR);

                            if (defaultLoc >= 0) {
                                defaultValue = filter(conf.substring(defaultLoc + DEFAULT_SEPARATOR.length())
                                        .trim());

                                if (property == null) {
                                    property = conf.substring(0, defaultLoc).trim();
                                } else {
                                    propertiesFileName =
                                            conf.substring(0, defaultLoc).trim();
                                }
                            }

                            if (property == null) {
                                throw new ConfigurationException("Missing using or default clause", lineNo, line);
                            }

                            String value = systemProperties.getProperty(property);

                            if (value != null) {
                                continue;
                            }

                            if (propertiesFileName != null) {
                                File propertiesFile = new File(propertiesFileName);

                                if (propertiesFile.exists()) {
                                    Properties properties = new Properties();

                                    try (InputStream inputStream =
                                            Files.newInputStream(Paths.get(propertiesFileName))) {
                                        properties.load(inputStream);
                                        value = properties.getProperty(property);
                                    } catch (Exception e) {
                                        // do nothing
                                    }
                                }
                            }

                            if (value == null && defaultValue != null) {
                                value = defaultValue;
                            }

                            if (value != null) {
                                value = filter(value);
                                systemProperties.setProperty(property, value);
                            }

                            break;
                        }
                        throw new ConfigurationException("Unhandled configuration", lineNo, line);
                    }
                    case '[': {
                        int rbrack = line.indexOf("]");

                        if (rbrack < 0) {
                            throw new ConfigurationException("Invalid realm specifier", lineNo, line);
                        }

                        String realmName = line.substring(1, rbrack);

                        handler.addRealm(realmName);

                        curRealm = realmName;

                        break;
                    }
                    case 'i': {
                        if (line.startsWith(IMPORT_PREFIX)) {
                            if (curRealm == null) {
                                throw new ConfigurationException("Unhandled import", lineNo, line);
                            }
                            int fromLoc = line.indexOf(FROM_SEPARATOR, IMPORT_PREFIX.length());

                            if (fromLoc < 0) {
                                throw new ConfigurationException("Missing from clause", lineNo, line);
                            }

                            String importSpec = line.substring(IMPORT_PREFIX.length(), fromLoc)
                                    .trim();

                            String relamName = line.substring(fromLoc + FROM_SEPARATOR.length())
                                    .trim();

                            handler.addImportFrom(relamName, importSpec);

                            break;
                        }
                        throw new ConfigurationException("Unhandled configuration", lineNo, line);
                    }
                    case 'l': {
                        if (line.startsWith(LOAD_PREFIX)) {
                            String constituent =
                                    line.substring(LOAD_PREFIX.length()).trim();

                            constituent = filter(constituent);

                            missingRealm = curRealm == null
                                    ? new ConfigurationException("Unhandled load", lineNo, line)
                                    : null;

                            if (constituent.contains("*")) {
                                checkGlob(constituent, lineNo, line);
                                loadGlob(constituent, false /*not optionally*/);
                            } else {
                                if (exists(constituent)) {
                                    addLoadFile(new File(constituent));
                                } else {
                                    try {
                                        addLoadURL(new URL(constituent));
                                    } catch (MalformedURLException e) {
                                        FileNotFoundException failure = new FileNotFoundException(constituent);
                                        failure.initCause(e);
                                        throw failure;
                                    }
                                }
                            }

                            break;
                        }
                        throw new ConfigurationException("Unhandled configuration", lineNo, line);
                    }
                    case 'o': {
                        if (line.startsWith(OPTIONALLY_PREFIX)) {
                            String constituent =
                                    line.substring(OPTIONALLY_PREFIX.length()).trim();

                            constituent = filter(constituent);

                            missingRealm = curRealm == null
                                    ? new ConfigurationException("Unhandled optionally", lineNo, line)
                                    : null;

                            if (constituent.contains("*")) {
                                checkGlob(constituent, lineNo, line);
                                loadGlob(constituent, true /*optionally*/);
                            } else {
                                if (exists(constituent)) {
                                    addLoadFile(new File(constituent));
                                } else {
                                    try {
                                        addLoadURL(new URL(constituent));
                                    } catch (MalformedURLException e) {
                                        // swallow
                                    }
                                }
                            }

                            break;
                        }
                        throw new ConfigurationException("Unhandled configuration", lineNo, line);
                    }
                    default:
                        throw new ConfigurationException("Unhandled configuration", lineNo, line);
                }
            }
        } finally {
            missingRealm = null;
        }
    }

    /**
     * Load a glob into the specified classloader.
     *
     * @param line       The path configuration line.
     * @param optionally Whether the path is optional or required
     * @throws MalformedURLException If the line does not represent
     *                               a valid path element.
     * @throws FileNotFoundException If the line does not represent
     *                               a valid path element in the filesystem.
     * @throws ConfigurationException If a file matches before the first realm is defined.
     */
    protected void loadGlob(String line, boolean optionally)
            throws MalformedURLException, FileNotFoundException, ConfigurationException {
        // File only splits the pattern: Path does not accept a * on Windows
        File globFile = new File(line);

        String dirName = globFile.getParent();
        if (!exists(dirName)) {
            if (optionally) {
                return;
            }
            throw new FileNotFoundException(dirName);
        }

        Path dir = Paths.get(dirName);
        if (!Files.isDirectory(dir)) {
            return;
        }

        String localName = globFile.getName();

        int starLoc = localName.indexOf("*");

        final String prefix = localName.substring(0, starLoc);

        final String suffix = localName.substring(starLoc + 1);

        List<Path> matches = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, file -> {
            String name = file.getFileName().toString();
            return name.startsWith(prefix) && name.endsWith(suffix);
        })) {
            files.forEach(matches::add);
        } catch (IOException | DirectoryIteratorException e) {
            if (optionally) {
                return;
            }
            FileNotFoundException unreadable = new FileNotFoundException("Cannot list " + dir + ": " + e);
            unreadable.initCause(e);
            throw unreadable;
        }

        // a directory stream has no defined order, and the order decides which of two duplicate classes wins
        matches.sort(Comparator.comparing(file -> file.getFileName().toString()));

        for (Path match : matches) {
            addLoadFile(match.toFile());
        }
    }

    /**
     * @return whether the text is the path of an existing file; a URL, for example, is not a valid path on Windows
     */
    private static boolean exists(String path) {
        try {
            // File normalizes the /C:/dir form of a Windows path, which Path does not accept
            return !path.isEmpty() && Files.exists(new File(path).toPath());
        } catch (InvalidPathException e) {
            return false;
        }
    }

    private static void checkGlob(String glob, int lineNo, String line) throws ConfigurationException {
        File globFile = new File(glob);
        String dir = globFile.getParent();
        if (dir == null) {
            throw new ConfigurationException("Missing directory in wildcard path", lineNo, line);
        }
        if (exists(dir) && !globFile.getName().contains("*")) {
            throw new ConfigurationException("Missing wildcard in file name", lineNo, line);
        }
    }

    private void addLoadFile(File file) throws ConfigurationException {
        checkRealm();
        handler.addLoadFile(file);
    }

    private void addLoadURL(URL url) throws ConfigurationException {
        checkRealm();
        handler.addLoadURL(url);
    }

    private void checkRealm() throws ConfigurationException {
        if (missingRealm != null) {
            throw missingRealm;
        }
    }

    /**
     * Filter a string for system properties.
     *
     * @param text The text to filter.
     * @return The filtered text.
     * @throws ConfigurationException If the property does not
     *                                exist or if there is a syntax error.
     */
    protected String filter(String text) throws ConfigurationException {
        StringBuilder result = new StringBuilder();

        int cur = 0;
        int textLen = text.length();

        int propStart;
        int propStop;

        String propName;
        String propValue;

        while (cur < textLen) {
            propStart = text.indexOf("${", cur);

            if (propStart < 0) {
                break;
            }

            result.append(text, cur, propStart);

            propStop = text.indexOf("}", propStart);

            if (propStop < 0) {
                throw new ConfigurationException("Unterminated property: " + text.substring(propStart));
            }

            propName = text.substring(propStart + 2, propStop);

            propValue = systemProperties.getProperty(propName);

            /* do our best if we are not running from surefire */
            if ("basedir".equals(propName) && (propValue == null || propValue.isEmpty())) {
                propValue = Paths.get("").toAbsolutePath().toString();
            }

            if (propValue == null) {
                throw new ConfigurationException("No such property: " + propName);
            }
            result.append(propValue);

            cur = propStop + 1;
        }

        result.append(text.substring(cur));

        return result.toString();
    }

    /**
     * Determine if a line can be ignored because it is
     * a comment or simply blank.
     *
     * @param line The line to test.
     * @return <code>true</code> if the line is ignorable,
     *         otherwise <code>false</code>.
     */
    private boolean canIgnore(String line) {
        return line.isEmpty() || line.startsWith("#");
    }
}
