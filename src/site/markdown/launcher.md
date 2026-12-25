---
title: App Launching
author: bob mcwhirter
---

# Launcher Introduction

## Purpose

In order to reduce the number of classloading projects,
**Plexus Classworlds** replaces forehead
for application launching.

The main problems to solve in application launching include
locating all of application's JARs, configuring the initial
classloaders, and invoking the `main` entry method.

The [launcher facilities](apidocs/index.html?org/codehaus/plexus/classworlds/launcher/package-summary.html)
of **Classworlds** simplify
the process of locating application jars.  A common idiom is
to have a script which starts the JVM with only the
`plexus-classworlds.jar` in the classpath and a system
property to specify the location of a launcher configuration.
Additionally, typically a property specifying the application installation
location is passed on the command-line.

```

$JAVA_HOME/bin/java \
    -classpath $APP_HOME/boot/plexus-classworlds-<version>.jar \
    -Dclassworlds.conf=$APP_HOME/etc/classworlds.conf \
    -Dapp.home=$APP_HOME \
    org.codehaus.plexus.classworlds.launcher.Launcher \
    $*

```

# Configuration

Lines that start with `#` are comments. In `main is`, `load` and `optionally` lines, and in the file name
and values of a `set` directive, `${propname}` is replaced by the system property of that name.
`${basedir}` falls back to the working directory when the property is not set.

## Entry Point Definition

The entry-point class and realm are specified with the `main is` directive, usually
before the realm definitions.  A file can have only one.

```

main is com.werken.projectz.Server from app

```

## System Properties Definition

A `set` directive can appear anywhere in the file and applies to the lines after it. It does not change
a property that already has a value:

```

set <property> [[using <properties filename>]] [[default <default value>]]

```

A `set` directive needs a `using` clause, a `default` clause or both.

## Realm Definitions

At least one **Classworlds** realm must be defined
within the configuration file.  The syntax for starting a
realm definition is `[realm.name]`.  All lines
following the realm header are considered directives for
that realm.  The realm definition continues either until
another realm is defined or until the end of the file is
reached.

A dot in a realm name links it to a parent: `app.plugin` gets the realm `app` as its parent, if the file
defines `app`. Classes that `app.plugin` neither imports nor finds in its own sources are loaded from `app`.
Only the name before the last dot counts: `a.b.c` gets no parent if the file defines `a` but not `a.b`.

```

[realm.one]
    ...
    ...
[realm.two]
    ...
    ...
[realm.three]
    ...
    ...

```

Within a realm definition, three directives are available:
`load`, `optionally` and `import`.

A wildcard pattern without a directory is matched in the working directory.
The `load` and `optionally`
directives specify a class source to be used for loading
classes in the realm: the only difference is that in case of absent source,
`load` fails but `optionally` does not.
Any loaded source that contain a star (`*`) in the file name is
replaced by the list of files that match the filename prefix and suffix.
The matches are loaded in file name order, uppercase before lowercase.
System properties may be referred to using `${propname}` notation.
The `load` and `optionally` directives are equivalent to the
`addURL(..)` method of `ClassRealm`.

```

[app]
    load ${app.home}/lib/*.jar
    optionally ${app.home}/lib/ext/*.jar
    load ${tools.jar}

```

The `import` directive specifies that certain
packages should be imported and loaded by way of another
realm.  The `import` directive is equivalent
to the `importFrom(..)` method of
`ClassRealm`.  The realm that is imported from must be defined earlier in the file.

```

[app]
    ...
  
[subcomponent]
    import com.werken.projectz.Foo from app
    ...

```

## Entry point methods

**Classworlds** can be used to invoke any existing
application's `main()` method.  Using the standard
entry point does not allow for gaining access to the
`ClassWorld` of the application, but not all
applications will need it at run-time.

For those applications that do require the `ClassWorld`
instance, an alternative entry-point method signature can be
provided.  Simply add a `ClassWorld` parameter to
the standard `main` parameter list.

```

public class MyApp
{
    public static void main( String[] args, ClassWorld world )
    {
        ...     
    }
}

```
