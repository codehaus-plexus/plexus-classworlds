/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.codehaus.plexus.classworlds.realm;

import javax.tools.ToolProvider;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.codehaus.plexus.classworlds.ClassWorld;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class FilteredClassRealmParallelLoadingTest {

    @TempDir
    Path temp;

    /**
     * {@code f.Top extends r.X extends f.Mid extends f.Base}, split over two realms that import from each other.
     * One thread defines {@code f.Top} while another is still defining its grandparent through {@code r.X}.
     */
    @Test
    void crossImportingRealmsDoNotDeadlock() throws Exception {
        Path all = compile(
                "f.Top", "package f; public class Top extends r.X {}",
                "r.X", "package r; public class X extends f.Mid {}",
                "f.Mid", "package f; public class Mid extends f.Base {}",
                "f.Base", "package f; public class Base {}");
        Thread[] threads = new Thread[2];
        List<Throwable> failures = new ArrayList<>();

        ClassWorld world = new ClassWorld();
        ClassRealm filtered = world.newRealm("f", null, name -> {
            if (name.equals("f/Mid.class") && Thread.currentThread() == threads[1]) {
                threads[0].start();
                awaitBlockedOrDone(threads[0]);
            }
            return true;
        });
        ClassRealm plain = world.newRealm("r", null);
        filtered.addURL(copy(all, "f").toUri().toURL());
        plain.addURL(copy(all, "r").toUri().toURL());
        filtered.importFrom("r", "r");
        plain.importFrom("f", "f");

        threads[0] = loader(filtered, "f.Top", failures);
        threads[1] = loader(plain, "r.X", failures);
        threads[1].start();
        threads[1].join(10_000);
        threads[0].join(10_000);

        assertFalse(threads[0].isAlive() || threads[1].isAlive(), "class loading deadlocked");
        assertEquals(new ArrayList<Throwable>(), failures);
    }

    private static Thread loader(ClassRealm realm, String name, List<Throwable> failures) {
        Thread thread = new Thread(() -> {
            try {
                realm.loadClass(name);
            } catch (Throwable e) {
                synchronized (failures) {
                    failures.add(e);
                }
            }
        });
        thread.setDaemon(true);
        return thread;
    }

    private static void awaitBlockedOrDone(Thread thread) {
        try {
            while (thread.getState() != Thread.State.BLOCKED && thread.getState() != Thread.State.TERMINATED) {
                Thread.sleep(10);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Path compile(String... namesAndSources) throws IOException {
        Path out = Files.createDirectory(temp.resolve("all"));
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(out.toString());
        for (int i = 0; i < namesAndSources.length; i += 2) {
            Path source = temp.resolve("src").resolve(namesAndSources[i].replace('.', '/') + ".java");
            Files.createDirectories(source.getParent());
            Files.write(source, namesAndSources[i + 1].getBytes(StandardCharsets.UTF_8));
            args.add(source.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(new String[0])));
        return out;
    }

    private Path copy(Path all, String packageName) throws IOException {
        Path root = temp.resolve(packageName);
        Path target = Files.createDirectories(root.resolve(packageName));
        try (DirectoryStream<Path> classes = Files.newDirectoryStream(all.resolve(packageName))) {
            for (Path c : classes) {
                Files.copy(c, target.resolve(c.getFileName()));
            }
        }
        return root;
    }
}
