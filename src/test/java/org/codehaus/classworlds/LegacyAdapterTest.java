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
package org.codehaus.classworlds;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

@SuppressWarnings("deprecation")
class LegacyAdapterTest {

    private final org.codehaus.plexus.classworlds.ClassWorld world = new org.codehaus.plexus.classworlds.ClassWorld();

    @Test
    void realmWithoutParentReturnsNull() throws Exception {
        ClassRealmAdapter realm = ClassRealmAdapter.getInstance(world.newRealm("app"));

        assertNull(realm.getParent());
        assertNull(realm.getParentRealm());
    }

    @Test
    void reverseAdapterWithoutParentOrSourceReturnsNull() throws Exception {
        ClassRealmReverseAdapter realm =
                ClassRealmReverseAdapter.getInstance(ClassRealmAdapter.getInstance(world.newRealm("app")));

        assertNull(realm.getParentRealm());
        assertNull(realm.locateSourceRealm("a.A"));
        realm.setParentRealm(null);
    }

    @Test
    void equalRealmsHaveEqualHashCodes() throws Exception {
        org.codehaus.plexus.classworlds.realm.ClassRealm realm = world.newRealm("app");
        Set<ClassRealm> realms = new HashSet<>();
        realms.add(ClassRealmAdapter.getInstance(realm));
        realms.add(ClassRealmAdapter.getInstance(realm));

        assertEquals(1, realms.size());
    }

    @Test
    void reverseWorldAdapterIsCachedWithoutKeepingTheWorld() throws Exception {
        ClassWorld legacy = ClassWorldAdapter.getInstance(world);
        assertSame(ClassWorldReverseAdapter.getInstance(legacy), ClassWorldReverseAdapter.getInstance(legacy));

        WeakReference<ClassWorld> reference = new WeakReference<>(legacy);
        legacy = null;
        for (int i = 0; i < 100 && reference.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }

        assertNull(reference.get());
    }
}
